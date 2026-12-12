package vn.vfl.crm.service.thongbao;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.push.PushLinks;
import vn.vfl.crm.service.push.PushService;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Ghi thông báo / việc nội bộ (SYS-05) vào {@code notifications} (V28).
 *
 * <p>Không có {@code @Transactional}: chạy trong giao dịch của bên gọi (job đã đặt
 * {@code crm.tenant_id}, hoặc lệnh của người dùng). SYS-05 "không tạo trùng cho cùng đối tượng +
 * sự kiện + mốc" do chỉ mục {@code ux_notifications_open_once} thi hành — {@code on conflict do
 * nothing}, nên job chạy lại không sinh thêm.
 *
 * <p>V84: mỗi thông báo MỚI (không tính dòng trùng bị bỏ qua) còn được xếp hàng đẩy lên điện thoại của người
 * nhận, nếu người đó đã bật thông báo trên thiết bị nào ({@link PushService#enqueue}).
 */
@Component
public class ThongBaoGhi {

    @PersistenceContext
    private EntityManager em;

    private final PushService push;

    public ThongBaoGhi(PushService push) {
        this.push = push;
    }

    public record Viec(String eventCode, String entityType, long entityId, Long branchId, String severity,
                       String title, String body, OffsetDateTime dueAt) {}

    /** Gửi một việc cho từng người nhận; trả số dòng mới. */
    public int gui(Long tenantId, Collection<Long> nguoiNhan, Viec v) {
        int n = 0;
        for (Long u : nguoiNhan) {
            if (u == null) continue;
            int moi = em.createNativeQuery("""
                            insert into notifications (tenant_id, event_code, entity_type, entity_id, branch_id,
                                                       recipient_user_id, severity, title, body, due_at)
                            values (:t, :e, :et, :id, :b, :u, :sev, :ti, :bo, :due)
                            on conflict do nothing""")
                    .setParameter("t", tenantId).setParameter("e", v.eventCode()).setParameter("et", v.entityType())
                    .setParameter("id", v.entityId()).setParameter("b", v.branchId()).setParameter("u", u)
                    .setParameter("sev", v.severity() == null ? "warning" : v.severity())
                    .setParameter("ti", v.title().length() > 200 ? v.title().substring(0, 200) : v.title())
                    .setParameter("bo", v.body()).setParameter("due", v.dueAt())
                    .executeUpdate();
            if (moi > 0) {
                push.enqueue(tenantId, u, v.title(), v.body(), PushLinks.forEvent(v.eventCode(), v.entityId()));
            }
            n += moi;
        }
        return n;
    }

    /** Đóng mọi việc còn mở của sự kiện mà đối tượng KHÔNG còn trong {@code conHieuLuc}. */
    public int dongNgoai(Long tenantId, String eventCode, Collection<Long> conHieuLuc) {
        List<Long> ids = new ArrayList<>(conHieuLuc);
        if (ids.isEmpty()) ids.add(-1L);
        return em.createNativeQuery("""
                        update notifications set resolved_at = now()
                         where tenant_id = :t and event_code = :e and resolved_at is null
                           and entity_id <> all(cast(:ids as bigint[]))""")
                .setParameter("t", tenantId).setParameter("e", eventCode)
                .setParameter("ids", ids.toArray(new Long[0]))
                .executeUpdate();
    }

    /** Đóng việc của một đối tượng (vd người dùng vừa xử lý). */
    public int dong(Long tenantId, String eventCode, String entityType, long entityId) {
        return em.createNativeQuery("""
                        update notifications set resolved_at = now()
                         where tenant_id = :t and event_code = :e and entity_type = :et and entity_id = :id
                           and resolved_at is null""")
                .setParameter("t", tenantId).setParameter("e", eventCode).setParameter("et", entityType)
                .setParameter("id", entityId).executeUpdate();
    }

    /**
     * Người duyệt vừa quyết định (duyệt / từ chối / rút): đóng ngay mọi việc "chờ duyệt" ({@code duyet.*})
     * của đối tượng trong giao dịch của lệnh đó — chuông giảm ngay, không chờ lượt SYS-05 (FAIL-04).
     * Job vẫn chạy {@link #dongNgoai} như lưới sửa lệch; đối tượng không còn chờ duyệt thì job không mở lại.
     */
    public int dongViecDuyet(String entityType, Long entityId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (tenantId == null || entityId == null) return 0;
        return em.createNativeQuery("""
                        update notifications set resolved_at = now()
                         where tenant_id = :t and event_code like 'duyet.%' and entity_type = :et and entity_id = :id
                           and resolved_at is null""")
                .setParameter("t", tenantId).setParameter("et", entityType).setParameter("id", entityId)
                .executeUpdate();
    }

    /**
     * Tài khoản đang hoạt động giữ quyền {@code maSrs} (hoặc mã cũ tương đương) tại CLB {@code branchId}.
     * Vai trò không gắn CLB nào là vai trò cấp công ty (cùng luật với {@code PermissionEvaluator}).
     */
    @SuppressWarnings("unchecked")
    public List<Long> nguoiCoQuyen(Long tenantId, String maSrs, Long branchId) {
        List<Object> ds = em.createNativeQuery("""
                        select distinct u.id from users u
                          join tenant_user_roles tur on tur.user_id = u.id and tur.tenant_id = u.tenant_id
                          join app_role_permissions arp on arp.role_id = tur.role_id and arp.tenant_id = u.tenant_id
                          join permissions p on p.id = arp.permission_id
                         where u.tenant_id = :t and u.is_active and p.code = any(cast(:codes as text[]))
                           and (not exists (select 1 from user_branch_roles ub
                                             where ub.tenant_id = u.tenant_id and ub.user_id = u.id and ub.role_id = tur.role_id)
                                or exists (select 1 from user_branch_roles ub
                                            where ub.tenant_id = u.tenant_id and ub.user_id = u.id
                                              and ub.role_id = tur.role_id and ub.branch_id = cast(:b as bigint)))""")
                .setParameter("t", tenantId)
                .setParameter("codes", MaQuyenSrs.maTuongDuong(maSrs).toArray(new String[0]))
                .setParameter("b", branchId)
                .getResultList();
        return ds.stream().map(x -> ((Number) x).longValue()).toList();
    }

    /**
     * Cảnh báo Quản lý CLB (người giữ {@code PAYMENT_VOID_APPROVE} tại CLB) — trừ người vừa thao tác. Đóng cảnh
     * báo cũ cùng loại của đối tượng trước khi gửi, để MỖI lần xảy ra (huỷ phiếu, in lại lần 3…) là một thông
     * báo mới thay vì bị {@code ux_notifications_open_once} nuốt (SRS v2.2, sau demo 24/10).
     */
    public int baoQuanLyClb(Long tenantId, Long branchId, Long tru, String suKien, String loaiDoiTuong, long doiTuong,
                            String tieuDe, String noiDung) {
        java.util.Set<Long> nhan = new java.util.LinkedHashSet<>(nguoiCoQuyen(tenantId, "PAYMENT_VOID_APPROVE", branchId));
        if (tru != null) nhan.remove(tru);
        if (nhan.isEmpty()) return 0;
        dong(tenantId, suKien, loaiDoiTuong, doiTuong);
        return gui(tenantId, nhan, new Viec(suKien, loaiDoiTuong, doiTuong, branchId, "warning", tieuDe, noiDung, null));
    }

    /** Tài khoản của một nhân viên (null nếu nhân viên chưa có tài khoản). */
    @SuppressWarnings("unchecked")
    public List<Long> taiKhoanCuaNhanVien(Long tenantId, Long employeeId) {
        if (employeeId == null) return List.of();
        List<Object> ds = em.createNativeQuery(
                        "select id from users where tenant_id = :t and employee_id = :e and is_active")
                .setParameter("t", tenantId).setParameter("e", employeeId).getResultList();
        return ds.stream().map(x -> ((Number) x).longValue()).toList();
    }
}
