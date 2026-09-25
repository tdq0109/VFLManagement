package vn.vfl.crm.service.sales.pricing;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sales.ContractPricingDtos.LineBreakdownResponse;
import vn.vfl.crm.dto.sales.ContractPricingDtos.LineRequest;
import vn.vfl.crm.dto.sales.ContractPricingDtos.PreviewRequest;
import vn.vfl.crm.dto.sales.ContractPricingDtos.PreviewResponse;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.catalog.ProductReadinessService;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;
import vn.vfl.crm.service.sales.pricing.ContractPricing.LineBreakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Program;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Lối vào cho {@code POST /api/v1/contracts/preview}.
 *
 * <h2>Trách nhiệm</h2>
 *
 * Giải quyết tham chiếu danh mục trong phạm vi tenant, kiểm quyền tại đúng CLB, gọi
 * {@link ContractPricingCalculator} và dịch kết quả sang hợp đồng dây. Không có một phép tính
 * tiền nào ở đây — chỉ một nơi biết tính, và đó là calculator.
 *
 * <h2>Preview không phải một cam kết</h2>
 *
 * Kết quả trả về mang {@code quoteDigest}. Lệnh xác nhận gửi lại giá trị đó và BE
 * <strong>tính lại từ đầu</strong> rồi so sánh. Không có đường nào để một con số tiền đi từ
 * preview sang bản ghi mà không qua lượt tính thứ hai.
 */
@Service
public class ContractPricingService {

    /**
     * Quyền tối thiểu để xem giá một hợp đồng: người lập được hợp đồng thì xem được giá.
     *
     * <p>Mã chính là {@code CONTRACT_CREATE} (V14); {@code ORDER_CREATE} và {@code SALES_WRITE}
     * là mã CŨ còn được chấp nhận trong giai đoạn chuyển đổi. Xem
     * {@link vn.vfl.crm.service.sales.contract.QuyenHopDong}.
     */
    private static final java.util.List<String> PERM_PREVIEW = java.util.List.of(
            "CONTRACT_CREATE", "CONTRACT_VIEW", "ORDER_CREATE", "SALES_WRITE");

    private static final String CURRENCY = "VND";

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final PromotionEligibilityService eligibility;
    private final ProductReadinessService productReadiness;

    public ContractPricingService(PermissionEvaluator permissionEvaluator,
                                  PromotionEligibilityService eligibility,
                                  ProductReadinessService productReadiness) {
        this.permissionEvaluator = permissionEvaluator;
        this.eligibility = eligibility;
        this.productReadiness = productReadiness;
    }

    @Transactional(readOnly = true)
    public PreviewResponse preview(PreviewRequest req) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Long branchId = parseId(req.branchId(), "branchId", "CLB không hợp lệ.");

        /* Quyền kiểm TẠI CLB được yêu cầu, không phải "có quyền ở đâu đó trong tenant".
           Có quyền ở CLB A không cho xem giá của CLB B. */
        boolean duocXem = vn.vfl.crm.service.sales.contract.QuyenHopDong.co(
                permissionEvaluator, principal, PERM_PREVIEW, branchId);
        if (!duocXem) {
            throw new ProblemException(403, "Không có quyền lập hợp đồng tại CLB này.");
        }

        /* CLB phải thuộc tenant của principal. Kiểm bằng truy vấn có tenant, không đọc rồi so:
           đọc trước để lộ sự tồn tại của bản ghi tenant khác. */
        Long tonTai = em.createQuery(
                        "select count(b) from Branch b where b.id = :id and b.tenant.id = :t", Long.class)
                .setParameter("id", branchId)
                .setParameter("t", tenantId)
                .getSingleResult();
        if (tonTai == 0) {
            throw ProblemException.notFound("Không tìm thấy CLB.");
        }

        ContractType contractType = ContractType.from(req.contractType());
        DiscountSource source = nguonGiam(req.discountSource());

        List<ContractPricing.Line> lines = new ArrayList<>();
        List<ProductVersion> versions = new ArrayList<>();
        ProblemException.Errors errors = new ProblemException.Errors();

        // Đọc một lần cho cả đơn: mức độ không thể đổi giữa hai dòng của cùng một lần báo giá.
        boolean dangChan = productReadiness.dangChan(tenantId);
        List<String> ghiChuSanPham = new ArrayList<>();

        List<LineRequest> yeuCau = req.lines();
        for (int i = 0; i < yeuCau.size(); i++) {
            LineRequest l = yeuCau.get(i);
            String o = "lines[" + i + "]";
            Long pvId = parseIdOrNull(l.productVersionId());
            if (pvId == null) {
                errors.add(o, "productVersionId không hợp lệ.");
                continue;
            }
            ProductVersion v = em.createQuery(
                            "select v from ProductVersion v join fetch v.product p "
                                    + "where v.id = :id and v.tenant.id = :t", ProductVersion.class)
                    .setParameter("id", pvId)
                    .setParameter("t", tenantId)
                    .getResultStream().findFirst().orElse(null);
            if (v == null) {
                errors.add(o, "Không tìm thấy phiên bản sản phẩm.");
                continue;
            }

            /* Hiệu lực phải kiểm Ở ĐÂY nữa, không chỉ ở lệnh tạo.

               Preview trả 200 cho một phiên bản đã hết hạn trong khi lệnh tạo từ chối nó
               (kiểm thử 24/09): người dùng thấy bảng giá đẹp đẽ rồi bấm Lưu và không hiểu vì
               sao hỏng. Preview có nhiệm vụ trả lời "bán cái này thì ra bao nhiêu"; với một
               phiên bản không bán được thì câu trả lời đúng là từ chối, không phải một con số.

               `valid_to` là mốc LOẠI TRỪ — cùng cách hiểu với `ProductVersionService` và
               `OrderService.phienBanBanDuoc`. */
            OffsetDateTime bayGio = OffsetDateTime.now();
            if (v.getValidFrom() != null && bayGio.isBefore(v.getValidFrom())) {
                errors.add(o, "Phiên bản giá chưa tới ngày hiệu lực.");
                continue;
            }
            if (v.getValidTo() != null && !bayGio.isBefore(v.getValidTo())) {
                errors.add(o, "Phiên bản giá đã hết hiệu lực. Chọn phiên bản đang áp dụng.");
                continue;
            }

            BigDecimal niemYet = v.getListPriceGross() == null ? BigDecimal.ZERO : v.getListPriceGross();
            /* Một mức giá (từ 26/09/2026): đơn giá dòng luôn là giá niêm yết, đơn giá client
               gửi lên bị bỏ qua. Giảm giá chỉ đi qua nguồn giảm cấp hợp đồng. */
            BigDecimal donGia = niemYet;

            /* ════════════════════════════════════════════════════════════
               Sản phẩm đã đủ điều kiện bán chưa
               ════════════════════════════════════════════════════════════

               Thời hạn, chính sách quota, tỷ lệ kích hoạt, CLB sử dụng và quyền lợi đều đã
               được kiểm ở đâu đó — nhưng ở CUỐI luồng, sau khi khách đã ký và đã trả tiền. Ở
               đó, từ chối nghĩa là hệ thống đang cầm tiền mà không giao được gói.

               Preview là chỗ sớm nhất một dòng hàng lộ diện, nên bộ kiểm chạy ở đây và ở
               `OrderService.createOrder` — cùng một hàm, để báo giá và lệnh ghi không nói hai
               điều khác nhau.

               Mức độ do tenant quyết định (xem ProductReadinessService): chưa bật thì vi phạm
               đi vào `notes`, bật rồi thì thành lỗi 422 của chính dòng đó. */
            for (var vp : productReadiness.kiem(tenantId, v, branchId, bayGio)) {
                if (dangChan) {
                    errors.add(o, vp.chiTiet());
                } else {
                    ghiChuSanPham.add("lines[" + i + "] " + ProductReadinessService.motDong(vp));
                }
            }

            versions.add(v);
            lines.add(new ContractPricing.Line(
                    v.getProduct().getId(), v.getId(), l.quantity(),
                    niemYet, donGia, null,
                    v.getTaxRate() == null ? BigDecimal.ZERO : v.getTaxRate()));
        }
        errors.throwIfAny("Dòng hợp đồng chưa hợp lệ.");

        Program program = source == DiscountSource.PROGRAM
                ? eligibility.doc(tenantId, req.promotionId(), branchId, contractType, OffsetDateTime.now())
                : null;

        /* promotionId và manualAmount truyền vào Ở DẠNG THÔ, đúng như client gửi.

           Lọc chúng theo `source` trước khi vào calculator sẽ vô hiệu hoá chính luật D09:
           một payload mang `discountSource: "manual"` KÈM `promotionId` phải bị TỪ CHỐI, chứ
           không phải được lặng lẽ bỏ qua phần chương trình. Calculator.kiemNguon() là nơi bắt
           chuyện đó, và nó chỉ bắt được nếu dữ liệu tới nơi nguyên vẹn.

           Đây là lỗi runtime đã bắt được ở ca kiểm thử CA-06: gửi cả hai nguồn trả về 200 với
           khoản giảm nhập tay, thay vì 400. */
        ContractPricing.Request pricingReq = new ContractPricing.Request(
                branchId,
                contractType,
                lines,
                source,
                parseIdOrNull(req.promotionId()),
                tien(req.manualAmount(), "manualAmount", null),
                req.manualReason(),
                permissionEvaluator.hasPermission(principal, "CONTRACT_DISCOUNT_MANUAL", branchId),
                false);

        Breakdown bd = ContractPricingCalculator.tinh(pricingReq, program);
        return dich(bd, versions, ghiChuSanPham);
    }

    // ════════════════════════════════════════════════════════════════════
    // Dịch sang hợp đồng dây: ID là chuỗi, tiền là chuỗi thập phân
    // ════════════════════════════════════════════════════════════════════

    private PreviewResponse dich(Breakdown bd, List<ProductVersion> versions,
                                 List<String> ghiChuSanPham) {
        List<LineBreakdownResponse> lines = new ArrayList<>(bd.lines().size());
        for (LineBreakdown l : bd.lines()) {
            ProductVersion v = versions.get(l.lineNo() - 1);
            lines.add(new LineBreakdownResponse(
                    l.lineNo(),
                    str(l.productVersionId()),
                    v.getProduct().getName(),
                    l.quantity(),
                    money(l.listPriceGross()),
                    money(l.unitPriceGross()),
                    money(l.lineBase()),
                    money(l.lineDiscount()),
                    money(l.allocatedDiscount()),
                    money(l.grossAmount()),
                    l.taxRate().toPlainString(),
                    money(l.taxAmount()),
                    money(l.netAmount())));
        }

        BigDecimal conLai = bd.capAmount().subtract(bd.discountAmount());
        if (conLai.signum() < 0) conLai = BigDecimal.ZERO.setScale(2);

        /* `notes` của calculator nói về khoản giảm; ghi chú sản phẩm nói về danh mục. Hai loại
           đi chung một trường vì FE chỉ có một chỗ hiển thị, và cả hai đều là "vì sao kết quả
           này trông như vậy". Vi phạm danh mục đứng SAU để phần giải thích giá đọc liền mạch. */
        List<String> notes = new ArrayList<>(bd.notes());
        notes.addAll(ghiChuSanPham);

        return new PreviewResponse(
                CURRENCY,
                money(bd.baseAmount()),
                money(bd.eligibleBase()),
                bd.source().name().toLowerCase(),
                str(bd.promotionId()),
                bd.promotionCode(),
                bd.promotionName(),
                bd.promotionKind(),
                bd.promotionValue() == null ? null : bd.promotionValue().toPlainString(),
                bd.manualReason(),
                money(bd.lineDiscount()),
                money(bd.sourceDiscount()),
                money(bd.discountAmount()),
                money(bd.capAmount()),
                money(conLai),
                bd.effectiveRate().toPlainString(),
                ContractPricingCalculator.CAP_RATE.toPlainString(),
                money(bd.totalGross()),
                money(bd.totalTax()),
                money(bd.totalNet()),
                lines,
                bd.fingerprint(),
                notes.isEmpty() ? null : List.copyOf(notes));
    }

    private static String money(BigDecimal v) {
        return v == null ? null : v.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    private static String str(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    private static DiscountSource nguonGiam(String raw) {
        if (raw == null || raw.isBlank()) return DiscountSource.NONE;
        return switch (raw.trim().toLowerCase()) {
            case "program" -> DiscountSource.PROGRAM;
            case "manual" -> DiscountSource.MANUAL;
            case "none" -> DiscountSource.NONE;
            /* Một giá trị lạ KHÔNG được lặng lẽ thành "không giảm": nếu client định gửi
               "manual" mà gõ sai, im lặng bỏ qua sẽ tạo ra một hợp đồng không giảm giá trông
               như thành công. */
            default -> throw ProblemException.field(422, "Nguồn giảm giá không hợp lệ.",
                    "discountSource", "Chỉ nhận none, program hoặc manual.");
        };
    }

    private static BigDecimal tien(String raw, String field, ProblemException.Errors errors) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return new BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            if (errors != null) {
                errors.add(field, "Số tiền không hợp lệ.");
                return null;
            }
            throw ProblemException.field(422, "Số tiền không hợp lệ.", field,
                    "Gửi số tiền dạng chuỗi thập phân, ví dụ 6000000.00");
        }
    }

    private static Long parseId(String raw, String field, String message) {
        Long v = parseIdOrNull(raw);
        if (v == null) throw ProblemException.field(422, message, field, message);
        return v;
    }

    private static Long parseIdOrNull(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
