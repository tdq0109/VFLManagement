package vn.vfl.crm.service.sales;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Đơn phí dịch vụ sinh từ một thay đổi gói — ORD-06, BR-53, MEM-05, MEM-07, MEM-09.
 *
 * <p>SRS: "Điểm kích hoạt: yêu cầu tạm khoá hoặc chuyển nhượng được duyệt … Thay đổi gói chỉ có
 * hiệu lực khi đơn phí đã thu đủ." Lớp này làm đúng hai việc đó:
 * <ul>
 *   <li><b>Lập</b> đơn phí khi yêu cầu được duyệt: tạm khoá (sản phẩm phí loại {@code freeze}),
 *       chuyển nhượng (loại {@code transfer}, số tiền là phí đã nhập trên yêu cầu — P05), gia hạn
 *       có phí (loại {@code extension}, đơn giá theo ngày × số ngày).</li>
 *   <li><b>Kiểm</b> trước khi áp dụng: còn đơn phí chưa thu đủ thì {@code FEE_NOT_PAID}.</li>
 * </ul>
 *
 * <p>Sản phẩm phí chọn theo {@code products.service_fee_kind} (cấu hình trên màn Sản phẩm). Công
 * ty chưa khai sản phẩm phí tạm khoá thì tạm khoá không thu phí (như trước đợt E) — có ghi nhật
 * ký để thấy. Chuyển nhượng / gia hạn có phí mà thiếu sản phẩm thì CHẶN lúc duyệt: không có đơn
 * thì không có đường thu, mà áp dụng không thu là cho không khách.
 *
 * <p>Người trả phí là chủ gói (người trả tiền của đơn gốc); CLB là CLB bán gói.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PhiYeuCauService {

    public static final String LOAI_TAM_KHOA = "freeze";
    public static final String LOAI_CHUYEN_NHUONG = "transfer";
    public static final String LOAI_GIA_HAN = "extension";

    @PersistenceContext
    private EntityManager em;

    private final DonKhongHopDongService don;

    /** Phiên bản đang bán của sản phẩm phí loại {@code loai} tại CLB, nếu công ty đã khai. */
    @Transactional(readOnly = true)
    public Optional<ProductVersion> sanPhamPhi(Long tenantId, String loai, Long branchId) {
        List<Long> ids = em.createQuery("select p.id from Product p where p.tenant.id = :t "
                        + "and p.serviceFeeKind = :k and p.isActive = true", Long.class)
                .setParameter("t", tenantId).setParameter("k", loai).getResultList();
        if (ids.isEmpty()) return Optional.empty();
        return Optional.of(don.phienBanDangBan(ids.get(0), branchId, "service_fee", "sanPhamPhi"));
    }

    /** MEM-05: duyệt tạm khoá → đơn phí tạm khoá. Không khai sản phẩm phí thì không lập (null). */
    @Transactional
    public Order lapChoBaoLuu(Long tenantId, MembershipFreeze freeze, Membership goi) {
        Long daCo = em.createQuery("select count(o) from Order o where o.tenant.id = :t "
                        + "and o.membershipFreezeId = :f and o.status <> 'cancelled'", Long.class)
                .setParameter("t", tenantId).setParameter("f", freeze.getId()).getSingleResult();
        if (daCo > 0) return null;
        Order goc = donGoc(goi);
        Optional<ProductVersion> pv = sanPhamPhi(tenantId, LOAI_TAM_KHOA, goc.getBranch().getId());
        if (pv.isEmpty()) {
            log.info("Tạm khoá {} của gói {}: công ty chưa khai sản phẩm phí tạm khoá — không thu phí",
                    freeze.getId(), goi.getMembershipNo());
            return null;
        }
        return don.taoDon(goc.getBranch().getId(), goc.getCustomer().getId(), null,
                DonKhongHopDongService.KIND_SERVICE_FEE, null, freeze.getId(),
                "Phí tạm khoá gói " + goi.getMembershipNo(),
                List.of(new DonKhongHopDongService.Dong(pv.get(), 1)));
    }

    /**
     * MEM-07 / MEM-09: duyệt yêu cầu có phí → đơn phí gắn yêu cầu (mỗi yêu cầu một đơn).
     *
     * @param soLuong số đơn vị (gia hạn: số ngày)
     * @param donGia  đơn giá ghi đè (chuyển nhượng: phí đã nhập); null = giá niêm yết
     */
    @Transactional
    public Order lapChoYeuCau(Long tenantId, MembershipChangeRequest yc, String loai, int soLuong, BigDecimal donGia) {
        Long daCo = em.createQuery("select count(o) from Order o where o.tenant.id = :t "
                        + "and o.changeRequestId = :y and o.status <> 'cancelled'", Long.class)
                .setParameter("t", tenantId).setParameter("y", yc.getId()).getSingleResult();
        if (daCo > 0) return null;
        Membership goi = yc.getMembership();
        Order goc = donGoc(goi);
        ProductVersion pv = sanPhamPhi(tenantId, loai, goc.getBranch().getId())
                .orElseThrow(() -> new ProblemException(409, "Chưa khai sản phẩm Phí dịch vụ dùng cho "
                        + tenLoai(loai) + " (màn Sản phẩm) — không lập được đơn phí.", null, "FEE_PRODUCT_MISSING"));
        return don.taoDon(goc.getBranch().getId(), goc.getCustomer().getId(), null,
                DonKhongHopDongService.KIND_SERVICE_FEE, yc.getId(),
                tenLoai(loai) + " gói " + goi.getMembershipNo(),
                List.of(new DonKhongHopDongService.Dong(pv, Math.max(1, soLuong), donGia)));
    }

    /** Tạm khoá đã thu đủ phí chưa — không có đơn phí (miễn phí / khoá theo) là đã đủ. */
    @Transactional(readOnly = true)
    public boolean daThuDuBaoLuu(Long tenantId, Long freezeId) {
        return daThuDu(em.createQuery("select o.id from Order o where o.tenant.id = :t "
                        + "and o.membershipFreezeId = :f and o.status <> 'cancelled'", Long.class)
                .setParameter("t", tenantId).setParameter("f", freezeId).getResultList());
    }

    /** BR-53 / AC-043: còn đơn phí chưa thu đủ thì thay đổi chưa áp dụng được. */
    @Transactional(readOnly = true)
    public void kiemDaThuYeuCau(Long tenantId, Long changeRequestId) {
        List<Long> dons = em.createQuery("select o.id from Order o where o.tenant.id = :t "
                        + "and o.changeRequestId = :y and o.status <> 'cancelled'", Long.class)
                .setParameter("t", tenantId).setParameter("y", changeRequestId).getResultList();
        if (!daThuDu(dons)) {
            Long id = dons.get(0);
            throw new ProblemException(409, "Đơn phí chưa thu đủ (còn "
                    + don.tongPhaiThu(id).subtract(don.daThu(id)).stripTrailingZeros().toPlainString()
                    + "đ) — thu xong mới áp dụng được.", null, "FEE_NOT_PAID");
        }
    }

    /** Đơn phí (chưa huỷ) gắn với một yêu cầu — để màn yêu cầu hiện số còn phải thu. */
    @Transactional(readOnly = true)
    public Optional<Order> donPhiCuaYeuCau(Long tenantId, Long changeRequestId) {
        return em.createQuery("select o from Order o where o.tenant.id = :t and o.changeRequestId = :y "
                        + "and o.status <> 'cancelled'", Order.class)
                .setParameter("t", tenantId).setParameter("y", changeRequestId)
                .getResultStream().findFirst();
    }

    @Transactional(readOnly = true)
    public Optional<Order> donPhiCuaBaoLuu(Long tenantId, Long freezeId) {
        return em.createQuery("select o from Order o where o.tenant.id = :t and o.membershipFreezeId = :f "
                        + "and o.status <> 'cancelled'", Order.class)
                .setParameter("t", tenantId).setParameter("f", freezeId)
                .getResultStream().findFirst();
    }

    /** Lần tạm khoá mà đơn phí {@code orderId} thu cho (null nếu không phải đơn phí tạm khoá). */
    @Transactional(readOnly = true)
    public Long baoLuuCuaDon(Long tenantId, Long orderId) {
        return em.createQuery("select o.membershipFreezeId from Order o where o.tenant.id = :t and o.id = :o",
                        Long.class)
                .setParameter("t", tenantId).setParameter("o", orderId)
                .getResultStream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    /** Yêu cầu thay đổi gói mà đơn phí {@code orderId} thu cho (null nếu không có). */
    @Transactional(readOnly = true)
    public Long yeuCauCuaDon(Long tenantId, Long orderId) {
        return em.createQuery("select o.changeRequestId from Order o where o.tenant.id = :t and o.id = :o",
                        Long.class)
                .setParameter("t", tenantId).setParameter("o", orderId)
                .getResultStream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    public BigDecimal tongPhaiThu(Long orderId) {
        return don.tongPhaiThu(orderId);
    }

    public BigDecimal daThu(Long orderId) {
        return don.daThu(orderId);
    }

    private boolean daThuDu(List<Long> donIds) {
        for (Long id : donIds) {
            if (don.daThu(id).compareTo(don.tongPhaiThu(id)) < 0) return false;
        }
        return true;
    }

    private static Order donGoc(Membership goi) {
        if (goi.getOrderItem() == null || goi.getOrderItem().getOrder() == null) {
            throw ProblemException.conflict("Gói " + goi.getMembershipNo() + " không gắn đơn bán — không xác định được người trả phí.");
        }
        return goi.getOrderItem().getOrder();
    }

    static String tenLoai(String loai) {
        return switch (loai) {
            case LOAI_TAM_KHOA -> "Phí tạm khoá";
            case LOAI_CHUYEN_NHUONG -> "Phí chuyển nhượng";
            case LOAI_GIA_HAN -> "Phí gia hạn";
            default -> "Phí dịch vụ";
        };
    }
}
