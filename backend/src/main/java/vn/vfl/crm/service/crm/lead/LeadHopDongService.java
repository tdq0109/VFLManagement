package vn.vfl.crm.service.crm.lead;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.lead.LeadViews;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.catalog.sanpham.SanPhamFlow;
import vn.vfl.crm.service.sales.pricing.ContractPricing;
import vn.vfl.crm.service.sales.pricing.ContractPricingCalculator;
import vn.vfl.crm.service.sales.pricing.PromotionEligibilityService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vn.vfl.crm.service.crm.lead.LeadFlow.dangMo;
import static vn.vfl.crm.service.crm.lead.LeadFlow.now;
import static vn.vfl.crm.service.crm.lead.LeadFlow.str;
import static vn.vfl.crm.service.crm.lead.LeadFlow.trimToNull;

/**
 * Lập hợp đồng và thu tiền NGAY TRONG luồng lead (bước "Chốt đăng ký").
 *
 * Vì sao không dùng màn Hợp đồng: màn đó chọn người mua từ danh sách HỘI VIÊN,
 * mà khách của một lead new_sale chưa phải hội viên — hội viên chỉ được tạo SAU
 * khi chốt (đổ MBS). Nên chỗ duy nhất lập được hợp đồng cho khách chưa là hội
 * viên là chính màn Lead.
 *
 * Ghi vào đúng các bảng mà {@link LeadQueryService#hopDongChoChot(String)} và
 * {@link LeadCommandService#chotDangKy} đang đọc, không thêm bảng/cột mới:
 * <ul>
 *   <li>{@code orders} — xương sống của hợp đồng, gắn luôn customer + lead;</li>
 *   <li>{@code order_items} — mỗi dòng chụp lại giá niêm yết và VAT;</li>
 *   <li>{@code contracts} — số hợp đồng HD-xxxxx, để mã hiện trên màn là số hợp
 *       đồng chứ không phải số đơn hàng;</li>
 *   <li>{@code payments} — phiếu thu; {@code chotDangKy} đòi ít nhất một phiếu
 *       {@code inbound}/{@code confirmed} thì lead mới chuyển won.</li>
 * </ul>
 *
 * GIÁ Ở ĐÂY LÀ GROSS — ĐÃ GỒM VAT, như tên cột {@code *_price_gross} và ràng buộc
 * {@code ck_order_items_6 (gross_amount = net_amount + tax_amount)} quy định. Bản trước của
 * lớp này ghi ngược lại trong chú thích VÀ trong code ({@code net = gross + tax}), nên không
 * dòng nào ghi được xuống DB. Thuế được TÁCH RA khỏi gross, không cộng thêm.
 *
 * <p>Toàn bộ phép tính tiền giao cho {@link ContractPricingCalculator} — cùng bộ tính mà màn
 * Hợp đồng dùng. Không có engine thứ hai.
 *
 * <p>MỘT MỨC GIÁ (từ 26/09/2026): đơn giá dòng luôn là giá niêm yết của bản giá đang hiệu
 * lực — {@code donGia} client gửi lên bị bỏ qua, không còn giá sàn hay duyệt bán dưới sàn.
 * Giảm giá chỉ đi qua nguồn giảm cấp hợp đồng (khuyến mãi / giảm tay có quyền).
 */
@Service
public class LeadHopDongService {

    private static final String READ = LeadQueryService.READ;
    private static final String WRITE = LeadCommandService.WRITE;

    /** Kênh bán. `ck_orders_1 CHECK (channel IN ('contract','pos'))` — "in_store" mà nhánh
        tdq0109 dùng không nằm trong đó, nên mọi lần lập hợp đồng từ Lead đều bị DB từ chối.
        Hợp đồng từ Lead là kênh 'contract'. */
    private static final String KENH = "contract";

    /** FE dùng tên tiếng Việt, DB dùng ck_payments_method. */
    private static final Map<String, String> PHUONG_THUC = Map.of(
            "tien-mat", "cash",
            "chuyen-khoan", "bank_transfer",
            "the", "card");

    private static final Pattern SO_CUOI = Pattern.compile("(\\d+)$");

    private static final String SO_DON_HANG = "select o.orderNo from Order o where o.tenant.id = :t";
    private static final String SO_HOP_DONG = "select k.contractNo from Contract k where k.tenant.id = :t";
    private static final String SO_PHIEU_THU = "select p.receiptNo from Payment p where p.tenant.id = :t";

    @PersistenceContext
    private EntityManager em;

    private final LeadActorResolver actors;
    private final LeadQueryService query;
    private final LeadEventLog events;

    private final PromotionEligibilityService eligibility;
    private final vn.vfl.crm.service.finance.PhanBoThanhToan phanBoThanhToan;
    private final vn.vfl.crm.service.pos.GanCaThuNgan ganCa;
    /** Hotfix 03/12: field-injected like the hooks below, so the constructor stays unchanged. */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;

    /* ── ĐIỂM MÓC ĐỢT C (giám sát đặt sẵn) — tiêm bằng trường để không đổi constructor ──
       Sự kiện "khoản thu đã xác nhận" cho biên nhận PAY-08 (c_tien). */
    /** Tích hợp đợt C: "còn thu được" theo PAY-12 (v_cong_no_don), một nguồn với màn công nợ. */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.tien.CongNoService congNoService;
    @org.springframework.beans.factory.annotation.Autowired
    private ParqGate parqGate;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien suKienTien;
    /** PAY-22 (SRS v2.2): mỗi lần khách trả = một phiếu thu BN-. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.PhieuThuGhi phieuThuGhi;

    /* ── Đợt C (c_donhang): khoản giảm cộng dồn ghi xuống contract_discounts (PAY-02) và duyệt giảm
       tay vượt hạn mức (ORD-01). Tiêm bằng trường như các móc trên để không đổi constructor. ── */
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.sales.contract.ContractDiscountService contractDiscountService;
    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService duyetGiamTay;

    public LeadHopDongService(LeadActorResolver actors, LeadQueryService query, LeadEventLog events,
                              PromotionEligibilityService eligibility,
                              vn.vfl.crm.service.finance.PhanBoThanhToan phanBoThanhToan,
                              vn.vfl.crm.service.pos.GanCaThuNgan ganCa) {
        this.ganCa = ganCa;
        this.actors = actors;
        this.query = query;
        this.events = events;
        this.eligibility = eligibility;
        this.phanBoThanhToan = phanBoThanhToan;
    }

    /**
     * Nguồn giảm giá mà màn Lead gửi lên. Thiếu/không nhận ra = không giảm.
     *
     * <p>Mặc định về NONE chứ không về MANUAL: một giá trị lạ không được biến thành quyền nhập
     * tay số tiền giảm.
     */
    private static ContractPricing.DiscountSource nguonGiam(LeadCommands.LapHopDong in) {
        String raw = in == null ? null : trimToNull(in.nguonGiam());
        if (raw == null) return ContractPricing.DiscountSource.NONE;
        return switch (raw.toLowerCase()) {
            case "program", "chuong-trinh" -> ContractPricing.DiscountSource.PROGRAM;
            case "manual", "nhap-tay" -> ContractPricing.DiscountSource.MANUAL;
            default -> ContractPricing.DiscountSource.NONE;
        };
    }

    /** Lý do giảm ghi xuống dòng: snapshot chương trình hoặc lý do người nhập đã viết. */
    private static String lyDoDong(ContractPricing.Breakdown gia, ContractPricing.LineBreakdown lb) {
        if (lb.lineDiscount().signum() == 0 && lb.allocatedDiscount().signum() == 0) return null;
        String maKm = gia.khuyenMai().size() > 1
                ? String.join(" + ", gia.khuyenMai().stream().map(k -> k.program().code()).toList())
                : gia.promotionCode();
        if (gia.promotionId() != null && gia.manualReason() != null) {
            // Đợt C: KM + giảm tay cộng dồn — ghi cả hai để dòng đơn tự giải thích được số giảm.
            return "Chương trình " + maKm + " + giảm tay: " + gia.manualReason();
        }
        if (gia.khuyenMai().size() > 1) return "Chương trình " + maKm;
        return switch (gia.source()) {
            case PROGRAM -> "Chương trình " + gia.promotionCode() + " — " + gia.promotionName();
            case MANUAL -> gia.manualReason();
            case NONE -> "Bán dưới giá niêm yết.";
        };
    }

    /** Hợp đồng vừa ghi + lead đã cập nhật, để màn vừa chọn được hợp đồng mới vừa
        vẽ lại dòng thời gian mà không phải gọi thêm lượt nào. */
    public record KetQua(LeadViews.HopDongRutGon hopDong, LeadViews.LeadChiTiet lead) {}

    /* ════════════════════════ Sản phẩm bán được ════════════════════════ */

    /**
     * Danh mục để chọn khi lập hợp đồng: sản phẩm đang bán + bản giá đang hiệu lực.
     *
     * Cố ý là endpoint của nhóm Lead chứ không dùng lại {@code /san-pham}: màn Lead
     * phải chốt được kể cả khi nhóm Sản phẩm còn chạy dữ liệu mẫu (xem
     * {@code CRM-VFL/src/lib/manHinh.ts}).
     */
    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<LeadViews.SanPhamBan> sanPhamBanDuoc() {
        Long tenantId = TenantContext.getCurrentTenantId();
        OffsetDateTime luc = now();
        List<Object[]> rows = em.createQuery(
                        "select p, v from Product p, ProductVersion v "
                                + "where v.product.id = p.id and p.tenant.id = :t and p.isActive = true "
                                /* Phí dịch vụ và vé trải nghiệm không bán qua hợp đồng (BR-51, V36). */
                                + "and p.productType not in ('service_fee', 'trial_pass') "
                                + "and v.validFrom <= :luc and (v.validTo is null or v.validTo > :luc) "
                                + "order by p.name, v.versionNo", Object[].class)
                .setParameter("t", tenantId)
                .setParameter("luc", luc)
                .getResultList();

        /* Cùng một sản phẩm có thể có nhiều bản còn hiệu lực (đổi giá trong ngày);
           bản version_no lớn nhất là bản đang bán. LinkedHashMap giữ thứ tự tên. */
        Map<Long, Object[]> moiNhat = new LinkedHashMap<>();
        for (Object[] r : rows) {
            Product p = (Product) r[0];
            Object[] cu = moiNhat.get(p.getId());
            if (cu == null || ((ProductVersion) cu[1]).getVersionNo() <= ((ProductVersion) r[1]).getVersionNo()) {
                moiNhat.put(p.getId(), r);
            }
        }

        List<LeadViews.SanPhamBan> out = new ArrayList<>(moiNhat.size());
        for (Object[] r : moiNhat.values()) {
            Product p = (Product) r[0];
            ProductVersion v = (ProductVersion) r[1];
            out.add(new LeadViews.SanPhamBan(
                    str(p.getId()),
                    str(v.getId()),
                    p.getCode(),
                    p.getName(),
                    SanPhamFlow.loaiCuaProductType(p.getProductType()),
                    vnd(v.getListPriceGross()),
                    v.getTaxRate() == null ? 0d : v.getTaxRate().doubleValue(),
                    v.getDurationMonths() == null ? 0 : v.getDurationMonths(),
                    v.getDurationDays() == null ? 0 : v.getDurationDays()));
        }
        return out;
    }

    /* ════════════════════════ Lập hợp đồng ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public KetQua lapHopDong(String leadId, LeadCommands.LapHopDong in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, leadId);
        if (!dangMo(lead.getStage())) {
            throw ProblemException.conflict("Lead đã đóng, không lập hợp đồng được nữa.");
        }
        parqGate.requireValid(actor.tenantId(), lead.getCustomer().getId());

        List<LeadCommands.DongHopDong> dong = in == null || in.dong() == null ? List.of() : in.dong();
        if (dong.isEmpty()) {
            throw ProblemException.field(400, "Hợp đồng chưa có sản phẩm.", "dong", "Chọn ít nhất một sản phẩm.");
        }
        Branch branch = clbChot(actor, lead, in == null ? null : in.locationId());
        /* Hotfix 03/12: a contract needs party B's full personal details (emergency contact optional). */
        hoSoKhach.kiemDuThongTinHopDong(lead.getCustomer());
        /* DISCOUNT_MANUAL (SRS) hoặc mã cũ — Sale theo bộ quyền SRS chỉ giữ mã mới. */
        boolean duocGiamTay = TenantContext.hasPermission(
                vn.vfl.crm.security.authorization.MaQuyenSrs.DISCOUNT_MANUAL)
                || TenantContext.hasPermission("CONTRACT_DISCOUNT_MANUAL");
        /* Khách đã là hội viên thì đây là hợp đồng gia hạn, không phải bán mới. */
        boolean giaHan = laHoiVien(actor.tenantId(), lead);

        Order order = Order.builder()
                .tenant(actor.tenant())
                .orderNo(soMoi(SO_DON_HANG, actor.tenantId(), "ORD-%05d"))
                .branch(branch)
                .customer(lead.getCustomer())
                /* Gắn lead ngay: hợp đồng này lập RA TỪ lead, không phải đơn rời. */
                .lead(lead)
                .channel(KENH)
                /* Đợt C: đơn ra đời ở Nháp; chỉ chốt (confirmed) sau khi biết giảm tay có phải chờ
                   duyệt không (ORD-01) — xem cuối hàm. */
                .status("draft")
                .currency("VND")
                .createdBy(actor.user())
                .notes(trimToNull(in == null ? null : in.ghiChu()))
                .build();
        em.persist(order);

        /* ─────────────── Tính tiền: một bộ tính duy nhất ───────────────

           Mọi con số dưới đây đến từ ContractPricingCalculator: base theo giá niêm yết, trần
           30% trên tổng khoản giảm, phân bổ xuống dòng, tách thuế khỏi gross. Lớp này chỉ
           dịch input của màn Lead sang Request và ghi kết quả xuống DB. */
        ProblemException.Errors errors = new ProblemException.Errors();
        List<ContractPricing.Line> pricingLines = new ArrayList<>();
        List<ProductVersion> versions = new ArrayList<>();
        int lineNo = 0;
        for (LeadCommands.DongHopDong d : dong) {
            lineNo++;
            String oDong = "dong[" + (lineNo - 1) + "]";
            ProductVersion v = phienBanDangBan(actor.tenantId(), d.sanPhamId());
            if (v == null) {
                errors.add(oDong, "Sản phẩm không còn bán.");
                continue;
            }
            int soLuong = d.soLuong() == null ? 1 : d.soLuong();
            BigDecimal niemYet = v.getListPriceGross() == null ? BigDecimal.ZERO : v.getListPriceGross();
            /* Một mức giá: đơn giá LUÔN là giá niêm yết, bỏ qua d.donGia() client gửi;
               không truyền giá sàn cho bộ tính. */
            versions.add(v);
            pricingLines.add(new ContractPricing.Line(
                    v.getProduct().getId(), v.getId(), soLuong,
                    niemYet, niemYet, null,
                    v.getTaxRate() == null ? BigDecimal.ZERO : v.getTaxRate()));
        }
        errors.throwIfAny("Hợp đồng chưa hợp lệ.");

        ContractPricing.DiscountSource nguon = nguonGiam(in);
        /* Đợt C (PAY-02): chương trình đi được cùng giảm tay — đọc khi có khuyenMaiId và nguồn khác none. */
        List<String> idKm = in == null ? List.of()
                : PromotionEligibilityService.gopId(in.khuyenMaiId(), in.khuyenMaiIds());
        boolean coChuongTrinh = !idKm.isEmpty() && nguon != ContractPricing.DiscountSource.NONE;
        List<ContractPricing.Program> programs = coChuongTrinh
                ? eligibility.docNhieu(actor.tenantId(), idKm, branch.getId(),
                        giaHan ? ContractPricing.ContractType.RENEW : ContractPricing.ContractType.NEW,
                        now())
                : List.of();
        List<Long> soIdKm = programs.stream().map(ContractPricing.Program::id).toList();

        ContractPricing.Request pricingReq = new ContractPricing.Request(
                branch.getId(),
                giaHan ? ContractPricing.ContractType.RENEW : ContractPricing.ContractType.NEW,
                pricingLines,
                nguon,
                soIdKm.isEmpty() ? null : soIdKm.get(0),
                in != null && in.soTienGiam() != null
                        ? BigDecimal.valueOf(in.soTienGiam()).setScale(2, RoundingMode.UNNECESSARY) : null,
                in == null ? null : in.lyDoGiam(),
                duocGiamTay,
                false,
                soIdKm);

        // duyetGiamTay is optional (field injection): without it keep the old fixed 30% cap.
        var limits = duyetGiamTay == null ? null : duyetGiamTay.limits(actor.tenantId());
        ContractPricing.KetQuaCongDon ketQua = limits == null
                ? ContractPricingCalculator.tinhCongDon(pricingReq, programs, null)
                : ContractPricingCalculator.tinhCongDon(pricingReq, programs, null,
                        limits.tuApToiDa(), limits.tranTong());
        ContractPricing.Breakdown gia = ketQua.tong();

        /* Preview cũ thì không xác nhận bằng số cũ: tính lại rồi so dấu vân tay. */
        String fpGui = in == null ? null : trimToNull(in.quoteDigest());
        if (fpGui != null && !fpGui.equals(gia.fingerprint())) {
            throw new ProblemException(409,
                    "Giá đã thay đổi so với lần xem trước. Xem lại bảng giá rồi xác nhận.");
        }

        for (ContractPricing.LineBreakdown lb : gia.lines()) {
            ProductVersion v = versions.get(lb.lineNo() - 1);
            em.persist(OrderItem.builder()
                    .tenant(actor.tenant())
                    .order(order)
                    .lineNo(lb.lineNo())
                    .productVersion(v)
                    .saleType(giaHan ? "renew" : "new")
                    .descriptionSnapshot(catNgan(v.getProduct().getName(), 255))
                    .quantity(lb.quantity())
                    /* unit_price_gross là giá NIÊM YẾT (chưa VAT), khoản giảm nằm trọn ở discount_amount.
                       Đặt cả discount_rate lẫn discount_amount cho cùng một khoản giảm là
                       tính hai lần và vi phạm ck_order_items_7. */
                    .unitPriceGross(lb.lineBase().divide(
                            BigDecimal.valueOf(lb.quantity()), 2, RoundingMode.HALF_UP))
                    .discountRate(BigDecimal.ZERO.setScale(6))
                    .discountAmount(lb.lineDiscount().add(lb.allocatedDiscount()))
                    .discountReason(lyDoDong(gia, lb))
                    .taxRate(lb.taxRate())
                    .grossAmount(lb.grossAmount())
                    .taxAmount(lb.taxAmount())
                    .netAmount(lb.netAmount())
                    .priceIncludesTax(false) // QĐ1: đơn giá / giảm chưa VAT, thuế cộng thêm
                    .isGift(false)
                    .bonusSessions(0).bonusDays(0).bonusMonths(0)
                    .build());
        }
        long tong = vnd(gia.totalGross());

        Contract contract = Contract.builder()
                .tenant(actor.tenant())
                .contractNo(soMoi(SO_HOP_DONG, actor.tenantId(), "HD-%05d"))
                .order(order)
                /* ck_contracts_1 cho phép new|renew|upgrade|extension — "renewal" thì không. */
                .contractType(giaHan ? "renew" : "new")
                .status("draft")
                .workflowStatus(vn.vfl.crm.service.sales.contract.ContractWorkflow.DRAFT)
                .createdBy(actor.userId())
                .build();
        em.persist(contract);
        em.flush();

        /* ── Đợt C: khoản giảm cấp hợp đồng được GHI (trước đây luồng Lead không ghi
           contract_discounts — chứng từ in không thấy nguồn giảm), mỗi nguồn một dòng. ── */
        for (ContractPricing.Breakdown b : ketQua.theoNguon()) {
            if (b.sourceDiscount() == null || b.sourceDiscount().signum() == 0) continue;
            boolean laKm = b.source() == ContractPricing.DiscountSource.PROGRAM;
            contractDiscountService.chot(order, b, null,
                    laKm && b.promotionId() != null
                            ? em.find(vn.vfl.crm.entity.product.Promotion.class, b.promotionId()) : null,
                    actor.userId());
        }
        em.flush();

        /* ORD-01: giảm tay vượt hạn mức của người lập → hợp đồng ở lại Báo giá (đơn Nháp) chờ duyệt,
           không nhảy thẳng Chờ thu tiền; thu tiền kèm theo bị từ chối (cả lệnh lùi lại) để không có
           đồng nào vào sổ cho một giá chưa được duyệt. */
        var tinhTrang = duyetGiamTay.sauKhiLuuBaoGia(order, contract.getId(), actor.userId());
        boolean choDuyet = tinhTrang == vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService.TinhTrang.CHO_DUYET
                || tinhTrang == vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService.TinhTrang.TU_CHOI;
        LeadCommands.ThuTien thu = in == null ? null : in.thuTien();
        boolean coThu = thu != null && thu.soTien() != null && thu.soTien() > 0;
        if (choDuyet && coThu) {
            throw new ProblemException(409,
                    "Giảm tay vượt hạn mức cần duyệt — lập hợp đồng (Báo giá) không kèm thu tiền, chờ duyệt "
                            + "rồi chốt bán và thu ở màn Hợp đồng.", null, "PENDING_DISCOUNT_APPROVAL");
        }
        if (!choDuyet) {
            order.setStatus("confirmed");
            order.setSoldAt(now());
            /* ck_contracts_2 cho phép draft|signed|terminated|void — "active" thì không.
               Tiến trình vận hành (FL07): hợp đồng từ Lead đã ký tại quầy, còn lại là thu đủ và
               xác nhận. Để `draft` thì màn Hợp đồng hiện "Báo giá" cho một hợp đồng đã ký, đã thu
               tiền. Xác nhận thanh toán (ContractPaymentConfirmationService) đi tiếp từ đây: thu đủ →
               cấp gói → completed. */
            contract.setStatus("signed");
            contract.setWorkflowStatus(vn.vfl.crm.service.sales.contract.ContractWorkflow.AWAITING_PAYMENT);
            contract.setConfirmedAt(now());
            contract.setSignedAt(now());
            contract.setSignedByCustomer(lead.getCustomer());
            contract.setSignedByEmployee(actor.employee());
        }

        events.write(actor, lead, "hop-dong", "lead.sk.lapHopDong",
                Map.<String, Object>of("ma", contract.getContractNo(), "tien", tienChu(tong),
                        "clb", branch.getName()), null);

        if (coThu) {
            ghiPhieuThu(actor, lead, order, thu, tong);
        }
        lead.setUpdatedAt(now());
        return xong(actor, lead, order.getId());
    }

    /* ════════════════════════ Thu tiền bổ sung ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public KetQua thuTien(String leadId, String hopDongId, LeadCommands.ThuTien in) {
        LeadActorResolver.Actor actor = actors.current();
        Lead lead = khoaLead(actor, leadId);
        Order order = em.createQuery("select o from Order o join fetch o.branch left join fetch o.customer "
                        + "where o.id = :id and o.tenant.id = :t", Order.class)
                .setParameter("id", LeadFlow.parseId(hopDongId, "hợp đồng"))
                .setParameter("t", actor.tenantId())
                .getResultStream().findFirst().orElse(null);
        if (order == null || order.getCustomer() == null
                || !order.getCustomer().getId().equals(lead.getCustomer().getId())) {
            throw ProblemException.notFound("Không tìm thấy hợp đồng của khách này.");
        }
        if ("cancelled".equals(order.getStatus())) {
            throw ProblemException.conflict("Hợp đồng đã huỷ, không thu tiền được.");
        }
        // ORD-01: giảm tay vượt hạn mức chưa duyệt thì không thu (409 PENDING_DISCOUNT_APPROVAL).
        duyetGiamTay.kiemTruocChotBan(order);
        if ("draft".equals(order.getStatus())) {
            throw new ProblemException(409,
                    "Hợp đồng còn ở Báo giá — chốt bán ở màn Hợp đồng trước khi thu tiền.", null, "INVALID_TRANSITION");
        }
        if (in == null || in.soTien() == null || in.soTien() <= 0) {
            throw ProblemException.field(400, "Số tiền chưa hợp lệ.", "soTien", "Nhập số tiền lớn hơn 0.");
        }
        ghiPhieuThu(actor, lead, order, in, tongHopDong(order.getId()));
        lead.setUpdatedAt(now());
        return xong(actor, lead, order.getId());
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    /**
     * Ghi một phiếu thu cho hợp đồng lập từ Lead.
     *
     * <h3>Tạo phiếu ≠ xác minh đã nhận tiền (INT-01.11)</h3>
     *
     * Bản trên nhánh tdq0109 ghi thẳng {@code status = "confirmed"},
     * {@code confirmedBy = actor} chỉ với quyền ghi Lead: người bán tự xác nhận mình đã thu
     * được tiền, và mốc Won của lead phụ thuộc vào chính lời tự xác nhận đó.
     *
     * <p>Ở đây phiếu luôn ra đời ở trạng thái {@code pending}. Nó chỉ thành {@code confirmed}
     * khi người thao tác có grant {@code PAYMENT_CONFIRM} (hoặc {@code FINANCE_WRITE}) — một
     * quyền mà {@code LEAD_CREATE} không kéo theo. Không có quyền đó thì phiếu nằm chờ kế toán
     * đối soát qua {@code POST /api/v1/payments/{id}/confirm}.
     *
     * <h3>Khoá chống lặp do client sinh (INT-01.12)</h3>
     *
     * {@code UUID.randomUUID()} ở server nghĩa là mỗi lần gọi lại là một phiếu mới. Khoá đến
     * từ client, ổn định qua retry, và được ghép thêm phạm vi
     * {@code lead-thu:{orderId}:{key}} để hai thao tác khác nhau không đụng khoá của nhau.
     * Trùng khoá với cùng nội dung → trả lại phiếu cũ; trùng khoá khác nội dung → 409.
     */
    private void ghiPhieuThu(LeadActorResolver.Actor actor, Lead lead, Order order,
                             LeadCommands.ThuTien in, long tongHopDong) {
        String phuongThuc = PHUONG_THUC.get(trimToNull(in.phuongThuc()));
        if (phuongThuc == null) {
            throw ProblemException.field(400, "Chưa chọn hình thức thanh toán.",
                    "phuongThuc", "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }
        String clientKey = trimToNull(in.idempotencyKey());
        if (clientKey == null) {
            throw ProblemException.field(422, "Thiếu khoá chống lặp.", "idempotencyKey",
                    "Gửi idempotencyKey ổn định cho mỗi lần thu; server không tự sinh.");
        }
        String key = catNgan("lead-thu:" + order.getId() + ":" + clientKey, 150);

        /* Đã có phiếu với khoá này? Cùng nội dung thì đây là một lần retry, không phải một
           lần thu thứ hai — trả về im lặng. Khác nội dung thì hai thao tác đang tranh nhau
           một khoá, và đoán bừa cái nào đúng là cách tạo ra tiền không có thật. */
        Payment daCo = em.createQuery(
                        "select p from Payment p where p.tenant.id = :t and p.idempotencyKey = :k",
                        Payment.class)
                .setParameter("t", actor.tenantId())
                .setParameter("k", key)
                .getResultStream().findFirst().orElse(null);
        if (daCo != null) {
            BigDecimal soTien = BigDecimal.valueOf(in.soTien()).setScale(2, RoundingMode.UNNECESSARY);
            boolean khop = daCo.getOrder() != null
                    && daCo.getOrder().getId().equals(order.getId())
                    && daCo.getAmount().compareTo(soTien) == 0
                    && phuongThuc.equals(daCo.getMethod());
            if (!khop) {
                throw new ProblemException(409,
                        "Khoá chống lặp đã dùng cho một phiếu thu khác nội dung.");
            }
            return;
        }

        /* Tích hợp đợt C: đơn đã chốt → số của v_cong_no_don (trừ cả phiếu đang chờ xác minh, hoàn huỷ
           gói không làm tăng nợ — PAY-12). Flush trước vì đơn / dòng / phiếu có thể vừa được ghi trong
           chính transaction này (lập hợp đồng kèm thu tiền). Đơn chưa chốt giữ cách tính cũ. */
        long con;
        if ("confirmed".equals(order.getStatus())) {
            em.flush();
            con = vnd(congNoService.conThuDuoc(actor.tenantId(), order.getId()));
        } else {
            long daThu = daThu(order.getId());
            con = Math.max(0, tongHopDong - daThu);
        }
        BigDecimal soTien = BigDecimal.valueOf(in.soTien()).setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal conPhaiThu = BigDecimal.valueOf(con).setScale(2, RoundingMode.UNNECESSARY);
        if (soTien.compareTo(conPhaiThu) > 0) {
            throw ProblemException.field(400, "Số tiền vượt dư nợ hợp đồng.", "soTien",
                    "Hợp đồng chỉ còn phải thu " + conPhaiThu.toBigInteger() + "đ (AMOUNT_EXCEEDS_OUTSTANDING).");
        }

        boolean duocXacMinh = TenantContext.hasPermission("PAYMENT_CONFIRM")
                || TenantContext.hasPermission("FINANCE_WRITE");

        OffsetDateTime luc = now();
        String loai = phieuThuGhi == null ? null : vn.vfl.crm.service.tien.PhieuThuGhi.loaiDong(
                phieuThuGhi.daThuCuaDon(actor.tenantId(), order.getId(), null),
                conPhaiThu, soTien);
        Payment p = Payment.builder()
                .tenant(actor.tenant())
                .receiptNo(soMoi(SO_PHIEU_THU, actor.tenantId(), "PT-%05d"))
                .order(order)
                .direction("receipt")
                .method(phuongThuc)
                .status(duocXacMinh ? "confirmed" : "pending")
                .amount(soTien)
                .posFee(BigDecimal.ZERO)
                .paidAt(luc)
                .confirmedAt(duocXacMinh ? luc : null)
                .receivedBy(actor.user())
                .confirmedBy(duocXacMinh ? actor.user() : null)
                .idempotencyKey(key)
                .notes(trimToNull(in.ghiChu()))
                .build();
        em.persist(p);
        /* Phiếu do luồng Lead ghi cũng phải được chia xuống dòng đơn: phần kích hoạt gói đọc
           payment_allocations, không đọc payments. Xem PhanBoThanhToan. */
        em.flush();
        /* PAY-15: tiền mặt phải vào két — CLB chưa mở ca thì không thu tiền mặt. */
        ganCa.ganPhieuMoi(actor.tenantId(), order.getBranch().getId(), p.getId(), phuongThuc, "receipt");
        phanBoThanhToan.phanBo(p, order);
        if (phieuThuGhi != null) {
            var kh = order.getCustomer();
            long ph = phieuThuGhi.tao(new vn.vfl.crm.service.tien.PhieuThuGhi.DauPhieu(
                    actor.tenantId(), order.getBranch().getId(), kh == null ? null : kh.getId(),
                    kh == null ? lead.getCustomer().getFullName() : kh.getFullName(),
                    kh == null ? null : kh.getPhone(), phuongThuc, null, p.getAmount(), loai,
                    trimToNull(in.ghiChu()), actor.user().getId(), "ph:" + key));
            phieuThuGhi.gan(actor.tenantId(), ph, java.util.List.of(p.getId()));
        }
        // PAY-08: phát sự kiện biên nhận khi phiếu ghi thẳng confirmed.
        if (duocXacMinh) {
            vn.vfl.crm.service.tien.SuKienTien.phat(suKienTien,
                    new vn.vfl.crm.service.tien.KhoanThuDaXacNhan(actor.tenantId(), p.getId(), order.getId()));
        }
        events.write(actor, lead, "hop-dong",
                duocXacMinh ? "lead.sk.thuTien" : "lead.sk.thuTienChoXacMinh",
                Map.<String, Object>of("phieu", p.getReceiptNo(), "tien", tienChu(in.soTien())), null);
    }

    /** Tổng hợp đồng = tổng thành tiền các dòng (đã trừ giảm giá, CHƯA VAT) —
        đúng công thức {@code LeadQueryService.hopDongViews} đang dùng. */
    private long tongHopDong(Long orderId) {
        /* Không dùng coalesce() trong HQL: kiểu trả về của literal 0 do Hibernate
           tự suy, đọc ra Integer là ClassCastException lúc chạy. Để null về Java. */
        BigDecimal v = em.createQuery("select sum(i.grossAmount) from OrderItem i where i.order.id = :o",
                        BigDecimal.class)
                .setParameter("o", orderId)
                .getSingleResult();
        return vnd(v);
    }

    private long daThu(Long orderId) {
        BigDecimal v = em.createQuery("select sum(case when p.direction = 'receipt' "
                        + "then p.amount else -p.amount end) from Payment p "
                        + "where p.order.id = :o and p.status = 'confirmed'", BigDecimal.class)
                .setParameter("o", orderId)
                .getSingleResult();
        return vnd(v);
    }

    private ProductVersion phienBanDangBan(Long tenantId, String sanPhamId) {
        Long pid = LeadFlow.parseIdOrNull(sanPhamId);
        if (pid == null) return null;
        return em.createQuery("select v from ProductVersion v join fetch v.product p "
                        + "where p.id = :p and p.tenant.id = :t and p.isActive = true "
                        + "and p.productType not in ('service_fee', 'trial_pass') "
                        + "and v.validFrom <= :luc and (v.validTo is null or v.validTo > :luc) "
                        + "order by v.versionNo desc", ProductVersion.class)
                .setParameter("p", pid)
                .setParameter("t", tenantId)
                .setParameter("luc", now())
                .setMaxResults(1)
                .getResultStream().findFirst().orElse(null);
    }

    private boolean laHoiVien(Long tenantId, Lead lead) {
        return em.createQuery("select count(m) from Member m where m.tenant.id = :t and m.customer.id = :c",
                        Long.class)
                .setParameter("t", tenantId)
                .setParameter("c", lead.getCustomer().getId())
                .getSingleResult() > 0;
    }

    /**
     * Số chứng từ kế tiếp của tenant (ORD-00001, HD-00001, PT-00001).
     *
     * <h3>MAX+1 phải nằm sau một advisory lock</h3>
     *
     * Bản cũ chỉ đọc số lớn nhất rồi cộng một, và giải thích rằng unique index sẽ chặn nếu
     * hai người lập cùng lúc. Nó chặn thật — bằng cách ném 409 vào mặt người bán thứ hai
     * giữa lúc đang chốt hợp đồng, và không có lần thử lại nào. Ở giờ cao điểm đó không phải
     * trường hợp hiếm.
     *
     * <p>{@code pg_advisory_xact_lock} tuần tự hoá việc cấp số theo (tenant, loại chứng từ)
     * trong phạm vi transaction hiện tại — tự nhả khi commit hoặc rollback, không cần dọn.
     * Hai request đồng thời xếp hàng và nhận hai số khác nhau thay vì một số trùng. Unique
     * index vẫn còn, nhưng giờ là lưới an toàn chứ không phải cơ chế chính.
     *
     * <p>Tài liệu thiết kế của dự án nói cùng điều này: "Mã hợp đồng/phụ lục/đơn/phiếu thu
     * dùng sequence hoặc counter có khóa theo tenant, không MAX+1 không khóa"
     * (docs/hop-dong-hoi-vien/04-thiet-ke-ky-thuat.md, TK05).
     */
    private String soMoi(String jpql, Long tenantId, String mau) {
        /* Khoá theo (tenant, loại chứng từ). `mau` là hằng số của từng loại ("ORD-%05d"…),
           nên hashCode của nó là một khoá ổn định trong cùng một bản build. Hai khoá va nhau
           chỉ làm hai loại chứng từ xếp hàng chung — chậm hơn một nhịp, không sai số. */
        em.createNativeQuery("SELECT pg_advisory_xact_lock(CAST(:a AS int), CAST(:b AS int))")
                .setParameter("a", tenantId.intValue())
                .setParameter("b", mau.hashCode())
                .getSingleResult();

        List<String> cu = em.createQuery(jpql, String.class)
                .setParameter("t", tenantId)
                .getResultList();
        long max = 0;
        for (String s : cu) {
            Matcher m = SO_CUOI.matcher(s == null ? "" : s);
            if (m.find()) {
                try {
                    max = Math.max(max, Long.parseLong(m.group(1)));
                } catch (NumberFormatException ignored) {
                    // bỏ qua số không theo mẫu
                }
            }
        }
        return String.format(mau, max + 1);
    }

    /**
     * CLB của hợp đồng — cũng là CLB lead sẽ thuộc về sau khi chốt.
     * Thứ tự giống {@code LeadCommandService.clbThaoTac}: người dùng chọn → CLB của
     * lead → CLB của lượt gần nhất → CLB duy nhất người dùng phụ trách.
     */
    private Branch clbChot(LeadActorResolver.Actor actor, Lead lead, String locationId) {
        if (trimToNull(locationId) != null) {
            Long bid = LeadFlow.parseIdOrNull(locationId);
            Branch b = bid == null ? null : em.find(Branch.class, bid);
            if (b == null || !b.getTenant().getId().equals(actor.tenantId()) || !actor.canSee(b.getId())) {
                throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "Chọn CLB.");
            }
            return b;
        }
        if (lead.getBranch() != null) return lead.getBranch();
        Long ganNhat = query.clbGanNhat(lead.getId());
        if (ganNhat != null) return em.find(Branch.class, ganNhat);
        if (!actor.allLocations() && actor.branchIds().size() == 1) {
            return em.find(Branch.class, actor.branchIds().iterator().next());
        }
        throw ProblemException.field(400, "Chọn CLB ký hợp đồng.", "locationId", "Chọn CLB.");
    }

    private Lead khoaLead(LeadActorResolver.Actor actor, String id) {
        Lead lead = query.loadLead(actor, id);
        em.lock(lead, LockModeType.PESSIMISTIC_WRITE);
        return lead;
    }

    /** Đọc lại từ DB sau khi ghi (giống {@code LeadCommandService.xong}). */
    private KetQua xong(LeadActorResolver.Actor actor, Lead lead, Long orderId) {
        Long leadId = lead.getId();
        em.flush();
        em.clear();
        Order order = em.find(Order.class, orderId);
        LeadViews.HopDongRutGon view = query.hopDongViews(List.of(order), Map.of()).get(orderId);
        return new KetQua(view, query.chiTiet(actor, leadId));
    }

    /** Tiền để ghép vào câu trên dòng thời gian. Định dạng ở đây chứ không ở màn:
        moTaThamSo chỉ là thay chuỗi, gửi số trần lên thì hiện "8000000". */
    private static String tienChu(long v) {
        return String.format("%,d", v).replace(',', '.') + " ₫";
    }

    private static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static String catNgan(String s, int max) {
        return s == null ? "" : (s.length() <= max ? s : s.substring(0, max));
    }
}
