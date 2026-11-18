package vn.vfl.crm.service.sales;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sales.DonPhiDichVuDtos;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.repository.OrderRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * ORD-06 — Đơn phí dịch vụ.
 *
 * <p>Đơn chỉ gồm sản phẩm loại Phí dịch vụ (phí tạm khóa, phí chuyển nhượng, phí làm lại thẻ…),
 * đi qua thu tiền như đơn thường, không sinh gói, không cần hợp đồng (BR-51, BR-53).
 *
 * <p>Gắn yêu cầu thay đổi gói là TÙY CHỌN ở bản này: luồng tạm khóa / chuyển nhượng hiện chưa
 * tự sinh đơn phí (việc của MEM-05 / MEM-07). Khi có gắn thì giữ đúng luật SRS: yêu cầu phải Đã
 * duyệt ({@code REQUEST_NOT_APPROVED}), mỗi yêu cầu một đơn phí ({@code ux_orders_change_request}).
 */
@Service
@RequiredArgsConstructor
public class DonPhiDichVuService {

    static final String WRITE = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') "
            + "or hasAuthority('ORDER_CREATE') or hasAuthority('SALES_WRITE')";
    static final String READ = WRITE + " or hasAuthority('PAYMENT_COLLECT') or hasAuthority('PAYMENT_CONFIRM')";

    private static final Set<String> YEU_CAU_DA_DUYET = Set.of("approved", "applied");

    @PersistenceContext
    private EntityManager em;

    private final DonKhongHopDongService don;
    private final OrderRepository orderRepository;
    private final CustomerRepository customerRepository;
    private final MembershipChangeRequestRepository changeRequestRepository;

    @Transactional
    @PreAuthorize(WRITE)
    public DonPhiDichVuDtos.DonPhi tao(DonPhiDichVuDtos.TaoDon in) {
        if (in == null) throw ProblemException.badRequest("Dữ liệu chưa hợp lệ.");
        Long tenantId = TenantContext.getCurrentTenantId();
        Long customerId = id(in.khachHangId(), "khachHangId", "Chọn khách hàng.");
        Long branchId = id(in.locationId(), "locationId", "Chọn CLB.");

        Customer kh = customerRepository.findByTenantIdAndId(tenantId, customerId)
                .filter(c -> c.getArchivedAt() == null)
                .orElseThrow(() -> ProblemException.field(400, "Khách hàng không tồn tại.", "khachHangId",
                        "Khách hàng không tồn tại hoặc đã lưu trữ."));
        Long clb = em.createQuery("select b.id from Branch b where b.id = :id and b.tenant.id = :t", Long.class)
                .setParameter("id", branchId).setParameter("t", tenantId)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.field(400, "CLB không tồn tại.", "locationId", "CLB không tồn tại."));

        Long yeuCauId = null;
        if (in.yeuCauId() != null && !in.yeuCauId().isBlank()) {
            yeuCauId = id(in.yeuCauId(), "yeuCauId", "Yêu cầu không hợp lệ.");
            MembershipChangeRequest yc = changeRequestRepository.findByTenantIdAndId(tenantId, yeuCauId)
                    .orElseThrow(() -> ProblemException.notFound("Không tìm thấy yêu cầu thay đổi gói."));
            if (!YEU_CAU_DA_DUYET.contains(yc.getStatus())) {
                throw new ProblemException(409, "Yêu cầu chưa được duyệt — chưa lập đơn phí được.",
                        null, "REQUEST_NOT_APPROVED");
            }
            Long daCo = em.createQuery("select count(o) from Order o where o.tenant.id = :t "
                            + "and o.changeRequestId = :y and o.status <> 'cancelled'", Long.class)
                    .setParameter("t", tenantId).setParameter("y", yeuCauId).getSingleResult();
            if (daCo > 0) {
                throw new ProblemException(409, "Yêu cầu này đã có đơn phí.", null, "FEE_ORDER_EXISTS");
            }
        }

        if (in.dong() == null || in.dong().isEmpty()) {
            throw ProblemException.field(400, "Chọn ít nhất một khoản phí.", "dong", "Chọn ít nhất một khoản phí.");
        }
        List<DonKhongHopDongService.Dong> dong = new ArrayList<>();
        for (int i = 0; i < in.dong().size(); i++) {
            DonPhiDichVuDtos.DongInput d = in.dong().get(i);
            String field = "dong[" + i + "].sanPhamId";
            Long productId = id(d == null ? null : d.sanPhamId(), field, "Chọn khoản phí.");
            int sl = d.soLuong() == null ? 1 : d.soLuong();
            if (sl <= 0) throw ProblemException.field(400, "Số lượng phải lớn hơn 0.", "dong[" + i + "].soLuong", "Phải lớn hơn 0.");
            dong.add(new DonKhongHopDongService.Dong(
                    don.phienBanDangBan(productId, clb, "service_fee", field), sl));
        }

        Order o;
        try {
            o = don.taoDon(clb, kh.getId(), null, DonKhongHopDongService.KIND_SERVICE_FEE, yeuCauId,
                    trim(in.ghiChu()), dong);
        } catch (DataIntegrityViolationException e) {
            // Hai người bấm cùng lúc cho cùng một yêu cầu: ux_orders_change_request chặn người sau.
            throw new ProblemException(409, "Yêu cầu này đã có đơn phí.", null, "FEE_ORDER_EXISTS");
        }
        return chiTiet(o.getId());
    }

    @Transactional
    @PreAuthorize(READ)
    public DonPhiDichVuDtos.KetQuaThu thuTien(String id, DonPhiDichVuDtos.ThuTien in, String idempotencyKey) {
        Order o = donPhi(id);
        DonKhongHopDongService.KetQuaThu kq = don.thuTien(o.getId(),
                in == null ? null : in.phuongThuc(), in == null ? null : in.soTien(),
                in == null ? null : trim(in.maThamChieu()), in == null ? null : trim(in.ghiChu()),
                idempotencyKey);
        return new DonPhiDichVuDtos.KetQuaThu(chiTiet(o.getId()), kq.receiptNo(), vnd(kq.soTien()),
                kq.idempotentReplay());
    }

    @Transactional
    @PreAuthorize(WRITE)
    public DonPhiDichVuDtos.DonPhi huy(String id, DonPhiDichVuDtos.Huy in) {
        Order o = donPhi(id);
        String lyDo = in == null ? null : trim(in.lyDo());
        if (lyDo == null) throw ProblemException.field(400, "Nhập lý do hủy.", "lyDo", "Nhập lý do hủy.");
        if ("cancelled".equals(o.getStatus())) return chiTiet(o.getId());
        don.huyDonChuaThu(o, lyDo);
        em.flush();
        return chiTiet(o.getId());
    }

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public DonPhiDichVuDtos.DonPhi chiTiet(String id) {
        return chiTiet(donPhi(id).getId());
    }

    /** Đơn phí mới nhất trước; lọc theo khách hoặc CLB nếu có. Tối đa 200 dòng. */
    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    /** Một trang đơn phí, mới nhất trước (id giảm dần). */
    public Paged<DonPhiDichVuDtos.DonPhi> danhSach(String khachHangId, String locationId, Integer page, Integer pageSize) {
        Long tenantId = TenantContext.getCurrentTenantId();
        int trang = Paged.trang(page);
        int co = Paged.co(pageSize);
        StringBuilder dk = new StringBuilder(" from Order o where o.tenant.id = :t and o.orderKind = 'service_fee'");
        Long kh = khachHangId == null || khachHangId.isBlank() ? null : id(khachHangId, "khachHangId", "Khách hàng không hợp lệ.");
        Long clb = locationId == null || locationId.isBlank() ? null : id(locationId, "locationId", "CLB không hợp lệ.");
        if (kh != null) dk.append(" and o.customer.id = :kh");
        if (clb != null) dk.append(" and o.branch.id = :clb");
        var dem = em.createQuery("select count(o)" + dk, Long.class).setParameter("t", tenantId);
        var q = em.createQuery("select o.id" + dk + " order by o.id desc", Long.class).setParameter("t", tenantId)
                .setFirstResult(Paged.boQua(trang, co)).setMaxResults(co);
        if (kh != null) { q.setParameter("kh", kh); dem.setParameter("kh", kh); }
        if (clb != null) { q.setParameter("clb", clb); dem.setParameter("clb", clb); }
        List<DonPhiDichVuDtos.DonPhi> ra = new ArrayList<>();
        for (Long oid : q.getResultList()) ra.add(chiTiet(oid));
        return Paged.of(ra, trang, co, dem.getSingleResult());
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    private Order donPhi(String id) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long oid = id(id, "id", "Không tìm thấy đơn.");
        Order o = orderRepository.findByTenantIdAndId(tenantId, oid)
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy đơn phí."));
        if (!DonKhongHopDongService.KIND_SERVICE_FEE.equals(o.getOrderKind())) {
            throw ProblemException.notFound("Không tìm thấy đơn phí.");
        }
        return o;
    }

    private DonPhiDichVuDtos.DonPhi chiTiet(Long orderId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Object[] r = (Object[]) em.createNativeQuery(
                        "select o.id, o.order_no, o.status, c.id, c.full_name, c.phone, b.id, b.name, "
                        + "o.change_request_id, mcr.request_type, o.notes, "
                        + "to_char(o.created_at at time zone 'Asia/Ho_Chi_Minh','YYYY-MM-DD HH24:MI') "
                        + "from orders o join customers c on c.id = o.customer_id join branches b on b.id = o.branch_id "
                        + "left join membership_change_requests mcr on mcr.id = o.change_request_id "
                        + "where o.tenant_id = :t and o.id = :o")
                .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();

        Query qd = em.createNativeQuery(
                        "select p.id, p.name, i.quantity, i.unit_price_gross, i.gross_amount from order_items i "
                        + "join product_versions v on v.id = i.product_version_id join products p on p.id = v.product_id "
                        + "where i.tenant_id = :t and i.order_id = :o order by i.line_no")
                .setParameter("t", tenantId).setParameter("o", orderId);
        List<DonPhiDichVuDtos.Dong> dong = new ArrayList<>();
        for (Object row : qd.getResultList()) {
            Object[] d = (Object[]) row;
            dong.add(new DonPhiDichVuDtos.Dong(String.valueOf(d[0]), (String) d[1], ((Number) d[2]).intValue(),
                    vnd((BigDecimal) d[3]), vnd((BigDecimal) d[4])));
        }
        Query qp = em.createNativeQuery(
                        "select p.receipt_no, p.amount, p.method, "
                        + "to_char(p.paid_at at time zone 'Asia/Ho_Chi_Minh','YYYY-MM-DD HH24:MI') "
                        + "from payments p where p.tenant_id = :t and p.order_id = :o and p.direction = 'receipt' "
                        + "and p.status = 'confirmed' order by p.id")
                .setParameter("t", tenantId).setParameter("o", orderId);
        List<DonPhiDichVuDtos.PhieuThu> phieu = new ArrayList<>();
        for (Object row : qp.getResultList()) {
            Object[] p = (Object[]) row;
            phieu.add(new DonPhiDichVuDtos.PhieuThu((String) p[0], vnd((BigDecimal) p[1]), (String) p[2], (String) p[3]));
        }

        long tong = vnd(don.tongPhaiThu(orderId));
        long da = vnd(don.daThu(orderId));
        long con = Math.max(0, tong - da);
        String trangThai = "cancelled".equals(r[2]) ? "da-huy" : "da-chot";
        String thanhToan = da <= 0 ? "chua-thu" : con > 0 ? "thu-mot-phan" : "da-thu-du";
        return new DonPhiDichVuDtos.DonPhi(String.valueOf(r[0]), (String) r[1], trangThai, thanhToan,
                String.valueOf(r[3]), (String) r[4], (String) r[5], String.valueOf(r[6]), (String) r[7],
                r[8] == null ? null : String.valueOf(r[8]), (String) r[9], (String) r[10], (String) r[11],
                dong, tong, da, con, phieu);
    }

    private static Long id(String v, String field, String msg) {
        if (v == null || v.isBlank()) throw ProblemException.field(400, msg, field, msg);
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            throw ProblemException.field(400, msg, field, msg);
        }
    }

    private static String trim(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }
}
