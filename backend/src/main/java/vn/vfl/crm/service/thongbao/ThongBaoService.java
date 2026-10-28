package vn.vfl.crm.service.thongbao;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Chuông thông báo của người đang đăng nhập (SYS-05). Chỉ đọc hộp của CHÍNH MÌNH — không cần mã
 * quyền riêng; ai nhận việc gì do job sinh việc quyết định theo quyền SRS.
 */
@Service
public class ThongBaoService {

    @PersistenceContext
    private EntityManager em;

    public record ThongBao(String id, String suKien, String doiTuong, String doiTuongId, String locationId,
                           String mucDo, String tieuDe, String noiDung, String hanXuLy, String taoLuc,
                           boolean daDoc, boolean daXuLy) {}

    public record HopThu(long chuaDoc, long dangMo, List<ThongBao> items) {}

    @Transactional(readOnly = true)
    public HopThu hopThu(boolean caDaXuLy, int gioiHan) {
        Long t = TenantContext.getCurrentTenantId();
        Long u = TenantContext.getCurrentUserId();
        Object[] dem = (Object[]) em.createNativeQuery("""
                        select count(*) filter (where read_at is null and resolved_at is null),
                               count(*) filter (where resolved_at is null)
                          from notifications where tenant_id = :t and recipient_user_id = :u""")
                .setParameter("t", t).setParameter("u", u).getSingleResult();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select id, event_code, entity_type, entity_id, branch_id, severity, title, body,
                               to_char(due_at at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI'),
                               to_char(created_at at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD HH24:MI'),
                               read_at is not null, resolved_at is not null
                          from notifications
                         where tenant_id = :t and recipient_user_id = :u
                           and (:ca or resolved_at is null)
                         order by resolved_at is not null, read_at is not null,
                                  case severity when 'critical' then 0 when 'warning' then 1 else 2 end, created_at desc
                         limit :n""")
                .setParameter("t", t).setParameter("u", u).setParameter("ca", caDaXuLy)
                .setParameter("n", Math.max(1, Math.min(gioiHan, 200))).getResultList();
        List<ThongBao> items = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            items.add(new ThongBao(String.valueOf(r[0]), (String) r[1], (String) r[2], String.valueOf(r[3]),
                    r[4] == null ? null : String.valueOf(r[4]), (String) r[5], (String) r[6], (String) r[7],
                    (String) r[8], (String) r[9], Boolean.TRUE.equals(r[10]), Boolean.TRUE.equals(r[11])));
        }
        return new HopThu(((Number) dem[0]).longValue(), ((Number) dem[1]).longValue(), items);
    }

    @Transactional
    public void daDoc(Long id) {
        em.createNativeQuery("""
                        update notifications set read_at = coalesce(read_at, now())
                         where tenant_id = :t and recipient_user_id = :u and id = :id""")
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("u", TenantContext.getCurrentUserId()).setParameter("id", id).executeUpdate();
    }

    @Transactional
    public int docHet() {
        return em.createNativeQuery("""
                        update notifications set read_at = now()
                         where tenant_id = :t and recipient_user_id = :u and read_at is null""")
                .setParameter("t", TenantContext.getCurrentTenantId())
                .setParameter("u", TenantContext.getCurrentUserId()).executeUpdate();
    }
}
