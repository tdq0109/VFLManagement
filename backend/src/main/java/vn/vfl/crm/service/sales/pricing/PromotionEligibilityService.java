package vn.vfl.crm.service.sales.pricing;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.product.Promotion;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Program;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Một chương trình khuyến mãi có áp được cho hợp đồng này, tại CLB này, hôm nay không.
 *
 * <h2>Kiểm ở đây, tính ở {@link ContractPricingCalculator}</h2>
 *
 * Tách đôi có lý do: điều kiện áp dụng cần DB, tenant và đồng hồ; phép tính tiền thì không cần
 * gì cả. Nhờ vậy toàn bộ luật về trần 30%, phân bổ và làm tròn kiểm được bằng unit test thuần,
 * không cần dựng Spring context — và luật tiền là thứ đáng được kiểm dày nhất.
 *
 * <h2>Kiểm lại ở mỗi lần chốt, không tin preview</h2>
 *
 * Hàm này được gọi CẢ ở preview lẫn ở lệnh xác nhận. Một chương trình có thể hết hạn, bị ngừng
 * áp dụng hoặc bị đổi giá trị giữa hai thời điểm đó; lấy lại kết quả preview là lấy lại một
 * sự thật đã cũ.
 */
@Service
public class PromotionEligibilityService {

    @PersistenceContext
    private EntityManager em;

    /**
     * Gộp id chương trình từ hai trường của payload (31/10 — nhiều khuyến mãi): danh sách mới
     * ({@code promotionIds}) và trường một id cũ ({@code promotionId}). Danh sách có phần tử thì
     * dùng danh sách; không thì dùng id lẻ. Bỏ rỗng, bỏ trùng, giữ thứ tự chọn.
     */
    public static List<String> gopId(String motId, java.util.Collection<String> nhieuId) {
        java.util.LinkedHashSet<String> ds = new java.util.LinkedHashSet<>();
        if (nhieuId != null) {
            for (String id : nhieuId) {
                if (id != null && !id.isBlank()) ds.add(id.trim());
            }
        }
        if (ds.isEmpty() && motId != null && !motId.isBlank()) ds.add(motId.trim());
        return List.copyOf(ds);
    }

    /** Đọc và kiểm điều kiện TỪNG chương trình bằng {@link #doc}, cùng thứ tự với {@code ids}. */
    @Transactional(readOnly = true)
    public List<Program> docNhieu(Long tenantId, List<String> ids, Long branchId,
                                  ContractType contractType, OffsetDateTime luc) {
        List<Program> out = new java.util.ArrayList<>(ids.size());
        for (String id : ids) {
            out.add(doc(tenantId, id, branchId, contractType, luc));
        }
        return List.copyOf(out);
    }

    /** id dạng số của {@link #gopId}; id không phải số → 422 như {@link #doc}. */
    public static List<Long> soId(List<String> ids) {
        List<Long> out = new java.util.ArrayList<>(ids.size());
        for (String id : ids) {
            try {
                out.add(Long.parseLong(id.trim()));
            } catch (RuntimeException e) {
                throw ProblemException.field(422, "Chương trình khuyến mãi không hợp lệ.",
                        "khuyenMaiId", "Chọn một chương trình.");
            }
        }
        return List.copyOf(out);
    }

    /**
     * Đọc chương trình và kiểm mọi điều kiện áp dụng.
     *
     * @param tenantId     tenant của người đang thao tác, lấy từ principal — KHÔNG từ payload
     * @param promotionId  id chương trình dạng chuỗi thập phân
     * @param branchId     CLB bán
     * @param contractType loại hợp đồng, để lọc theo D10
     * @param luc          thời điểm đánh giá; truyền vào để test kiểm được biên ngày
     * @throws ProblemException 404 nếu không thấy trong tenant, 409 kèm lý do cụ thể nếu không
     *                          đủ điều kiện. Lý do phải nói ra được — "không áp dụng được" mà
     *                          không nói vì sao thì người bán không biết phải làm gì
     */
    @Transactional(readOnly = true)
    public Program doc(Long tenantId, String promotionId, Long branchId,
                       ContractType contractType, OffsetDateTime luc) {
        Long id;
        try {
            id = Long.parseLong(String.valueOf(promotionId).trim());
        } catch (RuntimeException e) {
            throw ProblemException.field(422, "Chương trình khuyến mãi không hợp lệ.",
                    "khuyenMaiId", "Chọn một chương trình.");
        }

        /* Lọc theo tenant NGAY TRONG truy vấn. Đọc rồi mới so tenant vẫn đúng kết quả nhưng
           để lộ sự tồn tại của bản ghi tenant khác qua thời gian phản hồi và qua log. */
        Promotion p = em.createQuery(
                        "select p from Promotion p where p.id = :id and p.tenant.id = :t",
                        Promotion.class)
                .setParameter("id", id)
                .setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy chương trình khuyến mãi."));

        if (!Boolean.TRUE.equals(p.getIsActive())) {
            throw new ProblemException(409,
                    "Chương trình " + p.getCode() + " đang không áp dụng.");
        }

        /* Khoảng hiệu lực là NGÀY và bao gồm cả ngày cuối: [starts_on, ends_on]. Đây là quy
           ước riêng của khuyến mãi, KHÁC quy ước nửa mở [from, until) dùng cho hiệu lực gói và
           kỳ bảo lưu. Ngày lấy theo múi giờ CLB, không theo múi giờ của máy chủ — một chương
           trình kết thúc "hôm nay" phải kết thúc theo giờ nơi bán. */
        LocalDate homNay = luc.atZoneSameInstant(muiGio(branchId)).toLocalDate();
        if (p.getStartsOn() != null && homNay.isBefore(p.getStartsOn())) {
            throw new ProblemException(409,
                    "Chương trình " + p.getCode() + " bắt đầu từ " + p.getStartsOn() + ".");
        }
        if (p.getEndsOn() != null && homNay.isAfter(p.getEndsOn())) {
            throw new ProblemException(409,
                    "Chương trình " + p.getCode() + " đã kết thúc ngày " + p.getEndsOn() + ".");
        }

        if (!apChoLoaiHopDong(id, contractType)) {
            throw new ProblemException(409,
                    "Chương trình " + p.getCode() + " không áp cho loại hợp đồng này.");
        }
        if (!apChoCLB(id, tenantId, branchId)) {
            throw new ProblemException(409,
                    "Chương trình " + p.getCode() + " không áp dụng tại CLB này.");
        }

        List<Long> productIds = em.createQuery(
                        "select pp.product.id from PromotionProduct pp "
                                + "where pp.promotion.id = :id and pp.tenant.id = :t", Long.class)
                .setParameter("id", id)
                .setParameter("t", tenantId)
                .getResultList();

        return new Program(p.getId(), p.getCode(), p.getName(),
                p.getDiscountKind(), p.getDiscountValue(), productIds,
                p.getGiftMonths() == null ? 0 : p.getGiftMonths(),
                p.getGiftSessions() == null ? 0 : p.getGiftSessions(),
                p.getGiftItem(),
                p.getGiftDays() == null ? 0 : p.getGiftDays());
    }

    /**
     * 31/10 — các chương trình ÁP ĐƯỢC cho một hợp đồng đang soạn: cùng điều kiện như {@link #doc} (đang áp
     * dụng, trong hạn theo giờ CLB, đúng loại hợp đồng, đúng CLB) cộng với phạm vi sản phẩm: chương trình
     * không giới hạn sản phẩm, hoặc giới hạn mà có ÍT NHẤT một sản phẩm của hợp đồng nằm trong đó (giảm
     * chỉ tính trên các dòng thuộc phạm vi — {@link ContractPricingCalculator}).
     *
     * <p>Màn lập hợp đồng dùng để chỉ hiện chương trình áp được sau khi chọn sản phẩm; không có thì ẩn.
     * Lệnh preview / lưu vẫn kiểm lại bằng {@link #doc} — danh sách này không phải giấy phép.
     *
     * @return id chương trình, theo id tăng dần
     */
    @Transactional(readOnly = true)
    public List<Long> dsApDung(Long tenantId, Long branchId, ContractType contractType,
                               java.util.Collection<Long> productIds, OffsetDateTime luc) {
        if (productIds == null || productIds.isEmpty()) return List.of();
        LocalDate homNay = luc.atZoneSameInstant(muiGio(branchId)).toLocalDate();
        List<Promotion> ds = em.createQuery(
                        "select p from Promotion p where p.tenant.id = :t and p.isActive = true order by p.id",
                        Promotion.class)
                .setParameter("t", tenantId)
                .getResultList();
        List<Long> out = new java.util.ArrayList<>();
        for (Promotion p : ds) {
            if (p.getStartsOn() != null && homNay.isBefore(p.getStartsOn())) continue;
            if (p.getEndsOn() != null && homNay.isAfter(p.getEndsOn())) continue;
            boolean dungLoai = switch (contractType) {
                case NEW -> Boolean.TRUE.equals(p.getAppliesNew());
                case RENEW -> Boolean.TRUE.equals(p.getAppliesRenew());
                case EXTENSION -> Boolean.TRUE.equals(p.getAppliesExtension());
            };
            if (!dungLoai || !apChoCLB(p.getId(), tenantId, branchId)) continue;
            List<Long> phamVi = em.createQuery(
                            "select pp.product.id from PromotionProduct pp "
                                    + "where pp.promotion.id = :id and pp.tenant.id = :t", Long.class)
                    .setParameter("id", p.getId())
                    .setParameter("t", tenantId)
                    .getResultList();
            if (phamVi.isEmpty() || phamVi.stream().anyMatch(productIds::contains)) out.add(p.getId());
        }
        return out;
    }

    /** D10: phạm vi loại hợp đồng khai báo tường minh, gia hạn KHÔNG mặc định được áp. */
    private boolean apChoLoaiHopDong(Long promotionId, ContractType type) {
        String cot = switch (type) {
            case NEW -> "appliesNew";
            case RENEW -> "appliesRenew";
            case EXTENSION -> "appliesExtension";
        };
        Boolean ap = em.createQuery(
                        "select p." + cot + " from Promotion p where p.id = :id", Boolean.class)
                .setParameter("id", promotionId)
                .getSingleResult();
        return Boolean.TRUE.equals(ap);
    }

    /**
     * Phạm vi CLB. KHÔNG có dòng nào trong {@code promotion_branches} = áp cho mọi CLB.
     *
     * <p>Quy ước này được ghi cả ở {@code COMMENT ON TABLE} lẫn ở đây, vì đọc "bảng rỗng"
     * thành "không CLB nào" sẽ làm mọi chương trình im lặng ngừng hoạt động.
     */
    private boolean apChoCLB(Long promotionId, Long tenantId, Long branchId) {
        Long soDong = em.createQuery(
                        "select count(b) from PromotionBranch b "
                                + "where b.promotion.id = :id and b.tenant.id = :t", Long.class)
                .setParameter("id", promotionId)
                .setParameter("t", tenantId)
                .getSingleResult();
        if (soDong == 0) return true;
        if (branchId == null) return false;
        Long khop = em.createQuery(
                        "select count(b) from PromotionBranch b "
                                + "where b.promotion.id = :id and b.tenant.id = :t and b.branch.id = :br",
                        Long.class)
                .setParameter("id", promotionId)
                .setParameter("t", tenantId)
                .setParameter("br", branchId)
                .getSingleResult();
        return khop > 0;
    }

    /** Múi giờ của CLB; thiếu cấu hình thì dùng múi giờ Việt Nam thay vì múi giờ máy chủ. */
    private ZoneId muiGio(Long branchId) {
        if (branchId == null) return ZoneId.of("Asia/Ho_Chi_Minh");
        String tz = em.createQuery(
                        "select b.timezone from Branch b where b.id = :id", String.class)
                .setParameter("id", branchId)
                .getResultStream().findFirst().orElse(null);
        if (tz == null || tz.isBlank()) return ZoneId.of("Asia/Ho_Chi_Minh");
        try {
            return ZoneId.of(tz);
        } catch (RuntimeException e) {
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }
}
