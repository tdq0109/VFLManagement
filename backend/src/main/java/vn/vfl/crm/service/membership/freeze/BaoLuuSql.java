package vn.vfl.crm.service.membership.freeze;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Các câu đọc bảng của nhóm khác mà luật bảo lưu cần (MEM-05/06, PTP-10) — gom một chỗ, chỉ ĐỌC
 * (trừ {@link #datTenant}). Tách khỏi {@code MembershipFreezeService} để service kiểm thử được bằng
 * mock, và để không thêm phương thức vào repository không thuộc nhóm gói (lịch, thanh toán).
 */
@Component
public class BaoLuuSql {

    @PersistenceContext
    private EntityManager em;

    /** Job không có người đăng nhập: tự đặt tenant cho RLS trong transaction hiện tại. */
    public void datTenant(Long tenantId) {
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId))
                .getSingleResult();
    }

    /**
     * Nợ quá hạn (MEM-05 "không có nợ quá hạn", AC-042): tổng các kỳ đã tới hạn của đơn lớn hơn số
     * đã thu thuần ({@code v_cong_no_don.thu_thuan} — đã trừ hoàn thu nhầm). Đơn không chia kỳ thì
     * không bao giờ "quá hạn" ở đây; nợ của đơn trả một lần là chuyện kích hoạt, không phải bảo lưu.
     */
    public boolean coNoQuaHan(Long tenantId, Long orderId, OffsetDateTime luc) {
        Object r = em.createNativeQuery("""
                        select coalesce((select sum(i.amount_due) from payment_installments i
                                          where i.tenant_id = :t and i.order_id = :o and i.due_at < :luc), 0)
                             > coalesce((select v.thu_thuan from v_cong_no_don v
                                          where v.tenant_id = :t and v.order_id = :o), 0)
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).setParameter("luc", luc)
                .getSingleResult();
        return Boolean.TRUE.equals(r);
    }

    /**
     * Lịch PT / lớp còn sống của gói rơi vào khoảng {@code [tu, den)} — AC-041: phải huỷ hoặc dời
     * (không trừ buổi) trước khi khoá.
     */
    public long demLichTrongKhoang(Long tenantId, Long membershipId, OffsetDateTime tu, OffsetDateTime den) {
        Object r = em.createNativeQuery("""
                        select count(*) from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                          join membership_entitlements e on e.tenant_id = b.tenant_id and e.id = b.entitlement_id
                         where b.tenant_id = :t and e.membership_id = :m
                           and b.status in ('pending', 'waitlisted', 'confirmed')
                           and s.status <> 'cancelled'
                           and s.starts_at >= :tu and s.starts_at < :den
                        """)
                .setParameter("t", tenantId).setParameter("m", membershipId)
                .setParameter("tu", tu).setParameter("den", den)
                .getSingleResult();
        return ((Number) r).longValue();
    }

    /**
     * Gói PT đang hiệu lực của CÙNG người sử dụng (PTP-10: khoá theo gói hội viên, lùi hạn cùng số
     * ngày thực khoá). "Cùng người" = có chung một khách trong {@code membership_participants}.
     */
    public List<Long> goiPtCungNguoi(Long tenantId, Long membershipId) {
        List<?> rows = em.createNativeQuery("""
                        select distinct m2.id from memberships m2
                          join membership_participants p2 on p2.tenant_id = m2.tenant_id and p2.membership_id = m2.id
                          join order_items oi on oi.tenant_id = m2.tenant_id and oi.id = m2.order_item_id
                          join product_versions pv on pv.tenant_id = oi.tenant_id and pv.id = oi.product_version_id
                          join products pr on pr.tenant_id = pv.tenant_id and pr.id = pv.product_id
                         where m2.tenant_id = :t and m2.id <> :m and m2.status = 'active'
                           and pr.product_type = 'pt_package'
                           and p2.customer_id in (select p.customer_id from membership_participants p
                                                   where p.tenant_id = :t and p.membership_id = :m
                                                     and p.customer_id is not null)
                         order by m2.id
                        """)
                .setParameter("t", tenantId).setParameter("m", membershipId)
                .getResultList();
        return ids(rows);
    }

    /** Bảo lưu đã duyệt tới ngày bắt đầu mà gói còn {@code active} (chưa khoá). */
    public List<Long> baoLuuToiNgayBatDau(Long tenantId, OffsetDateTime luc) {
        List<?> rows = em.createNativeQuery("""
                        select f.id from membership_freezes f
                          join memberships m on m.tenant_id = f.tenant_id and m.id = f.membership_id
                         where f.tenant_id = :t and f.status = 'approved'
                           and f.starts_at <= :luc and f.ends_at > :luc
                           and m.status = 'active'
                           and f.reason not like '[theo:#%'
                           and not exists (select 1 from membership_changes c
                                            where c.tenant_id = f.tenant_id and c.freeze_id = f.id)
                         order by f.id
                        """)
                .setParameter("t", tenantId).setParameter("luc", luc)
                .getResultList();
        return ids(rows);
    }

    /** Bảo lưu đã hết khoảng khoá mà gói vẫn {@code frozen} và chưa được mở lại. */
    public List<Long> baoLuuToiNgayMoLai(Long tenantId, OffsetDateTime luc) {
        List<?> rows = em.createNativeQuery("""
                        select f.id from membership_freezes f
                          join memberships m on m.tenant_id = f.tenant_id and m.id = f.membership_id
                         where f.tenant_id = :t and f.status = 'approved'
                           and f.ends_at <= :luc
                           and m.status = 'frozen'
                           and f.reason not like '[theo:#%'
                           and not exists (select 1 from membership_changes c
                                            where c.tenant_id = f.tenant_id and c.freeze_id = f.id)
                         order by f.id
                        """)
                .setParameter("t", tenantId).setParameter("luc", luc)
                .getResultList();
        return ids(rows);
    }

    /** Bảo lưu "theo" (gói PT khoá theo) của một bảo lưu gốc. */
    public List<Long> baoLuuTheo(Long tenantId, Long baoLuuGocId) {
        List<?> rows = em.createNativeQuery("""
                        select f.id from membership_freezes f
                         where f.tenant_id = :t and f.status = 'approved'
                           and f.reason like :dau
                         order by f.id
                        """)
                .setParameter("t", tenantId).setParameter("dau", dauTheo(baoLuuGocId) + "%")
                .getResultList();
        return ids(rows);
    }

    /** Dấu đầu lý do của bảo lưu "theo" — đọc được bằng mắt và bằng LIKE. */
    public static String dauTheo(Long baoLuuGocId) {
        return "[theo:#" + baoLuuGocId + "]";
    }

    private static List<Long> ids(List<?> rows) {
        List<Long> ra = new ArrayList<>();
        for (Object o : rows) {
            ra.add(((Number) o).longValue());
        }
        return ra;
    }
}
