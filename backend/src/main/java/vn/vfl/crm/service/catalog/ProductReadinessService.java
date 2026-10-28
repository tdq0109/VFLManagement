package vn.vfl.crm.service.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.PlanBenefitRepository;
import vn.vfl.crm.repository.PlanBranchAccessRepository;
import vn.vfl.crm.repository.TenantRepository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Một phiên bản sản phẩm có ĐỦ ĐIỀU KIỆN để bán hay chưa.
 *
 * <h2>Vì sao phải kiểm lúc BÁN, không phải lúc kích hoạt</h2>
 *
 * Mọi điều kiện ở đây đều đã được kiểm ở đâu đó — nhưng ở <em>cuối</em> luồng: thời hạn và
 * chính sách quota bị chặn tại {@code MembershipGrantService}, tỷ lệ thanh toán và thời hạn bị
 * chặn tại {@code MembershipEligibilityService}. Cả hai chỗ ấy chỉ chạy <strong>sau khi khách
 * đã ký và đã trả tiền</strong>. Khi chúng từ chối, hệ thống đã cầm tiền của khách và không
 * giao được gói — vướng mắc chuyển thành việc phải hoàn tiền hoặc sửa danh mục dưới áp lực.
 *
 * <p>Một sản phẩm thiếu {@code plan_benefits} thì còn tệ hơn: không chỗ nào từ chối cả. Gói
 * được cấp, được kích hoạt, và chạy với KHÔNG một quyền lợi nào — khách trả tiền cho một thứ
 * không cho vào cửa được. Đó là trạng thái thật của MEM-000001…006 tại thời điểm 24/09.
 *
 * <p>Nên bộ kiểm này chạy ở hai chỗ sớm nhất mà danh mục gặp một đơn hàng: {@code preview} và
 * {@code createOrder}. Cùng một hàm, cùng một danh sách vi phạm, để màn báo giá và lệnh ghi
 * không bao giờ nói hai điều khác nhau.
 *
 * <h2>Chạy thử trước khi chặn</h2>
 *
 * Bật chặn ngay sẽ dừng bán toàn bộ danh mục hiện có, vì chưa phiên bản nào khai
 * {@code plan_benefits}. Vì thế mức độ do tenant quyết định:
 *
 * <pre>{@code
 * { "membership": { "productReadiness": { "enforced": true } } }
 * }</pre>
 *
 * <p>Vắng mặt = {@code false} = <em>chạy thử</em>: vi phạm đi vào {@code notes} của preview và
 * vào log, không chặn lệnh nào. Đây là mặc định CÓ CHỦ Ý và là ngoại lệ duy nhất của nguyên
 * tắc "thiếu cấu hình thì từ chối" trong mã này — vì thứ bị chặn ở đây là việc BÁN HÀNG, và
 * một bộ kiểm mới bật lên giữa chừng không được phép làm đứng quầy trước khi ai đó kịp nhìn
 * danh sách nó sẽ chặn. Chạy {@code tools/product_readiness_report.sql} để xem danh sách đó.
 *
 * <p>Lưu ý cái mặc định này KHÔNG nới điều kiện nào: nó không cho phép kích hoạt một gói không
 * có quyền lợi ({@code ConditionCode.BENEFITS_READY} vẫn chặn ở cuối luồng). Nó chỉ chọn xem
 * vi phạm được báo ở đầu luồng dưới dạng cảnh báo hay dưới dạng từ chối.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductReadinessService {

    /** Loại sản phẩm sinh ra gói hội viên — khớp {@code MembershipGrantService}. */
    private static final Set<String> LOAI_SINH_GOI =
            Set.of("membership", "pt_package", "class_pack", "day_pass", "pool_ticket");

    /** Chính sách quota hợp lệ của gói nhiều người (D13). */
    private static final Set<String> QUOTA_POLICIES = Set.of("shared", "per_person");

    private final PlanBenefitRepository planBenefitRepository;
    private final PlanBranchAccessRepository planBranchAccessRepository;
    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    /**
     * Một điều kiện chưa đạt.
     *
     * @param code    mã ổn định để FE và các lệnh khác rẽ nhánh — không bao giờ rẽ theo văn bản
     * @param chiTiet câu tiếng Việt nói rõ phải sửa gì, ở đâu
     */
    public record ViPham(String code, String chiTiet) {}

    // ── Mã vi phạm ──────────────────────────────────────────────────
    public static final String PRICE_VERSION_NOT_YET_VALID = "PRICE_VERSION_NOT_YET_VALID";
    public static final String PRICE_VERSION_EXPIRED = "PRICE_VERSION_EXPIRED";
    public static final String DURATION_MISSING = "DURATION_MISSING";
    public static final String FAMILY_QUOTA_POLICY_MISSING = "FAMILY_QUOTA_POLICY_MISSING";
    public static final String ACTIVATION_RATIO_INVALID = "ACTIVATION_RATIO_INVALID";
    public static final String BRANCH_ACCESS_MISSING = "BRANCH_ACCESS_MISSING";
    public static final String BRANCH_NOT_COVERED = "BRANCH_NOT_COVERED";
    public static final String BENEFITS_MISSING = "BENEFITS_MISSING";

    /**
     * Kiểm một phiên bản sản phẩm sắp được bán tại một CLB.
     *
     * <p>Trả về danh sách RỖNG khi đủ điều kiện. Không ném ngoại lệ: người gọi quyết định biến
     * vi phạm thành lỗi 422 hay thành ghi chú, theo {@link #dangChan(Long)}.
     *
     * @param branchId CLB bán hàng; {@code null} thì bỏ phép kiểm phạm vi CLB
     * @param tai      thời điểm xét hiệu lực; {@code null} = bây giờ
     */
    @Transactional(readOnly = true)
    public List<ViPham> kiem(Long tenantId, ProductVersion pv, Long branchId, OffsetDateTime tai) {
        List<ViPham> viPham = new ArrayList<>();
        if (pv == null) return viPham;

        OffsetDateTime bayGio = tai != null ? tai : OffsetDateTime.now();

        /* Hiệu lực. `valid_to` là mốc LOẠI TRỪ — cùng cách hiểu với ProductVersionService,
           OrderService.phienBanBanDuoc và ContractPricingService. Bốn chỗ đọc cùng một cột thì
           phải hiểu giống nhau, nếu không màn sẽ báo "còn hiệu lực" cho thứ lệnh ghi từ chối. */
        if (pv.getValidFrom() != null && bayGio.isBefore(pv.getValidFrom())) {
            viPham.add(new ViPham(PRICE_VERSION_NOT_YET_VALID,
                    "Phiên bản giá chưa tới ngày hiệu lực (" + pv.getValidFrom() + ")."));
        }
        if (pv.getValidTo() != null && !bayGio.isBefore(pv.getValidTo())) {
            viPham.add(new ViPham(PRICE_VERSION_EXPIRED,
                    "Phiên bản giá đã hết hiệu lực từ " + pv.getValidTo()
                            + ". Chọn phiên bản đang áp dụng."));
        }

        /* Tỷ lệ thanh toán kích hoạt được CHỤP xuống gói lúc bán
           (`activation_payment_ratio_snapshot`) và quyết định khi nào gói sống. Một giá trị
           ngoài [0,1] chụp xuống rồi thì không sửa được nữa mà không đổi điều kiện của một hợp
           đồng đã ký. */
        BigDecimal tyLe = pv.getActivationPaymentRatio();
        if (tyLe == null || tyLe.signum() < 0 || tyLe.compareTo(BigDecimal.ONE) > 0) {
            viPham.add(new ViPham(ACTIVATION_RATIO_INVALID,
                    "Tỷ lệ thanh toán để kích hoạt không hợp lệ ("
                            + (tyLe == null ? "chưa đặt" : tyLe.toPlainString())
                            + "). Phải nằm trong khoảng 0 đến 1."));
        }

        Product sanPham = pv.getProduct();
        boolean sinhGoi = sanPham != null && LOAI_SINH_GOI.contains(sanPham.getProductType());
        if (!sinhGoi) {
            // Hàng bán lẻ không sinh gói: thời hạn, quyền lợi và CLB sử dụng không có nghĩa.
            return viPham;
        }

        /* Thời hạn. Khoảng hiệu lực là nửa mở [validFrom, validUntil), nên 0 tháng + 0 ngày cho
           ra một gói hết hạn đúng lúc nó mở. `order_items.bonus_months/bonus_days` có thể bù,
           nhưng đó là khuyến mãi của MỘT dòng đơn — không phải thứ danh mục được dựa vào. */
        int thang = pv.getDurationMonths() != null ? pv.getDurationMonths() : 0;
        int ngay = pv.getDurationDays() != null ? pv.getDurationDays() : 0;
        if (thang + ngay <= 0) {
            viPham.add(new ViPham(DURATION_MISSING,
                    "Thời hạn gói chưa xác định (0 tháng, 0 ngày) nên không tính được hạn dùng."));
        }

        /* Gói nhiều người phải nói rõ quỹ lượt dùng chung hay riêng (D13). Không suy từ tên sản
           phẩm, cũng không suy từ maxParticipants > 1: hai gói cùng 4 người có thể một bên dùng
           chung quỹ, một bên mỗi người một quỹ — đoán sai là cấp sai quyền lợi. */
        Integer soNguoi = pv.getMaxParticipants();
        if (soNguoi != null && soNguoi > 1
                && (pv.getQuotaPolicy() == null || !QUOTA_POLICIES.contains(pv.getQuotaPolicy()))) {
            viPham.add(new ViPham(FAMILY_QUOTA_POLICY_MISSING,
                    "Gói nhiều người (tối đa " + soNguoi + " người) chưa đặt chính sách quota. "
                            + "Đặt quotaPolicy = 'shared' hoặc 'per_person' trước khi bán (D13)."));
        }

        /* Quyền lợi. Không có `plan_benefits` thì MembershipGrantService chụp xuống 0
           entitlement và cấp ra một gói không cho phép làm gì — và trước 24/09 không chỗ nào
           trong luồng cấp hay kích hoạt từ chối chuyện đó. */
        if (planBenefitRepository.countByTenantIdAndProductVersionId(tenantId, pv.getId()) == 0) {
            viPham.add(new ViPham(BENEFITS_MISSING,
                    "Phiên bản sản phẩm chưa khai quyền lợi nào (plan_benefits). Gói cấp ra sẽ "
                            + "không có quyền sử dụng dịch vụ nào."));
        }

        /* CLB sử dụng. MembershipGrantService lùi về CLB bán khi danh sách rỗng, để gói không
           bao giờ vô dụng — nhưng cái lùi ấy là một phỏng đoán, không phải điều ai đó khai.
           Với gói liên CLB thì nó cấp sai phạm vi mà không báo gì. */
        List<Long> clbCuaGoi = planBranchAccessRepository.branchIds(tenantId, pv.getId());
        if (clbCuaGoi.isEmpty()) {
            viPham.add(new ViPham(BRANCH_ACCESS_MISSING,
                    "Phiên bản sản phẩm chưa khai CLB được sử dụng (plan_branch_access). "
                            + "Gói sẽ mặc định chỉ dùng được tại CLB bán."));
        } else if (branchId != null && !clbCuaGoi.contains(branchId)) {
            viPham.add(new ViPham(BRANCH_NOT_COVERED,
                    "Gói không cho sử dụng tại CLB đang bán. Khách mua tại đây sẽ không vào "
                            + "được chính CLB này."));
        }

        return viPham;
    }

    /**
     * Tenant này đã bật chặn chưa.
     *
     * <p>Vắng cấu hình = chưa bật = chạy thử. Xem javadoc của lớp: đây là ngoại lệ có chủ ý,
     * và nó chỉ đổi cách BÁO vi phạm chứ không nới điều kiện kích hoạt.
     */
    @Transactional(readOnly = true)
    public boolean dangChan(Long tenantId) {
        Optional<Tenant> tenant = tenantRepository.findById(tenantId);
        if (tenant.isEmpty()) return false;
        String settings = tenant.get().getSettings();
        if (settings == null || settings.isBlank()) return false;
        try {
            JsonNode node = objectMapper.readTree(settings)
                    .path("membership").path("productReadiness");
            return node.path("enforced").asBoolean(false);
        } catch (Exception e) {
            /* Settings đọc không được thì KHÔNG bật chặn: bật nhầm sẽ dừng bán hàng vì một lỗi
               cú pháp JSON. Vi phạm vẫn được ghi log như chế độ chạy thử. */
            log.warn("Tenant {} có settings không đọc được; bộ kiểm sản phẩm chạy ở chế độ thử",
                    tenantId);
            return false;
        }
    }

    /** Gộp một vi phạm thành một dòng cho {@code notes} của preview và cho log. */
    public static String motDong(ViPham v) {
        return v.code() + ": " + v.chiTiet();
    }
}
