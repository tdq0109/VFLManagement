package vn.vfl.crm.service.thongbao;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Việc theo lịch của đợt F không thuộc phân hệ riêng nào.
 *
 * <ul>
 *   <li><b>JOB-09 / PTB-12</b> (mỗi 15 phút): lịch PT Chờ xác nhận quá hạn xác nhận (tham số CLB
 *       {@code pt_booking_policies.confirm_timeout_minutes}, mặc định 12 giờ) hoặc tới giờ tập →
 *       Đã huỷ, lý do "quá hạn xác nhận", KHÔNG trừ buổi (trả chỗ giữ), báo người đặt.</li>
 *   <li><b>JOB-18 / SYS-15</b> (01:00): đối soát hồ sơ hội viên với gói. Lệch trạng thái thì sửa
 *       và ghi nhật ký nguồn "đồng bộ" (AC-103). Lệch không tự sửa được — hồ sơ khách đã ngừng dùng
 *       mà hồ sơ hội viên còn hoạt động — thì tạo việc cho Quản lý CLB ({@code MEMBER_SYNC_CONFLICT}).</li>
 * </ul>
 *
 * <p>Loại trừ khỏi {@code TenantContextAspect}, tự đặt {@code crm.tenant_id}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DotFJobService {

    @PersistenceContext
    private EntityManager em;

    private final ThongBaoGhi ghi;
    private final vn.vfl.crm.service.lichpt.LichPtTuDong lichPtTuDong;

    private void datTenant(Long t) {
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(t)).getSingleResult();
    }

    /** PTB-12. Trả số lịch đã huỷ. */
    @Transactional
    public int huyLichPtQuaHan(Long t) {
        datTenant(t);
        @SuppressWarnings("unchecked")
        List<Object[]> ds = em.createNativeQuery("""
                select b.id, b.session_id, b.created_by, s.branch_id, c.full_name,
                       to_char(s.starts_at at time zone br.timezone, 'DD/MM HH24:MI')
                  from bookings b
                  join sessions s on s.id = b.session_id
                  join branches br on br.id = s.branch_id
                  join customers c on c.id = b.customer_id
                  left join lateral (
                      select p.confirm_timeout_minutes from pt_booking_policies p
                       where p.tenant_id = b.tenant_id and (p.branch_id = s.branch_id or p.branch_id is null)
                       order by p.branch_id nulls last limit 1) pol on true
                 where b.tenant_id = :t and b.status = 'pending' and s.session_kind = 'pt'
                   and (b.booked_at < now() - make_interval(mins => coalesce(pol.confirm_timeout_minutes, 720))
                        or s.starts_at <= now())
                 for update of b skip locked""").setParameter("t", t).getResultList();
        for (Object[] r : ds) {
            long booking = ((Number) r[0]).longValue();
            long session = ((Number) r[1]).longValue();
            long nguoiDat = ((Number) r[2]).longValue();
            String lyDo = "Quá hạn xác nhận (PTB-12) — hệ thống tự huỷ, không trừ buổi";
            em.createNativeQuery("""
                            update bookings set status = 'cancelled', reserved_units = 0, cancelled_at = now(),
                                   cancel_reason = :ly, updated_at = now()
                             where tenant_id = :t and id = :b and status = 'pending'""")
                    .setParameter("ly", lyDo).setParameter("t", t).setParameter("b", booking).executeUpdate();
            em.createNativeQuery("""
                            update sessions set status = 'cancelled', cancellation_reason = :ly, updated_at = now()
                             where tenant_id = :t and id = :s""")
                    .setParameter("ly", lyDo).setParameter("t", t).setParameter("s", session).executeUpdate();
            em.createNativeQuery("""
                            insert into booking_events (tenant_id, booking_id, from_status, to_status, actor_user_id,
                                                        reason, event_type)
                            values (:t, :b, 'pending', 'cancelled', :u, :ly, 'status')""")
                    .setParameter("t", t).setParameter("b", booking).setParameter("u", nguoiDat)
                    .setParameter("ly", "[tự động] " + lyDo).executeUpdate();
            ghi.gui(t, List.of(nguoiDat), new ThongBaoGhi.Viec("lich_pt.tu_huy", "booking", booking,
                    r[3] == null ? null : ((Number) r[3]).longValue(), "warning",
                    "Lịch PT " + r[4] + " " + r[5] + " đã tự huỷ", "Chưa được xác nhận kịp — báo lại khách.", null));
        }
        if (!ds.isEmpty()) log.info("PTB-12 tenant {}: tự huỷ {} lịch PT chờ xác nhận quá hạn", t, ds.size());
        return ds.size();
    }

    /** Sổ lỗi #8: lịch PT đã xác nhận, hết ngày mà khách chưa check-in → tự huỷ, không trừ buổi. */
    @Transactional
    public int cancelUnattendedPastDay(Long t) {
        datTenant(t);
        return lichPtTuDong.huyQuaNgay(t);
    }

    /** PTP-08: lưới quét — gói PT còn 0 buổi → Hết buổi; có lại buổi và còn hạn → Đang hiệu lực. */
    @Transactional
    public int dongBoHetBuoi(Long t) {
        datTenant(t);
        return lichPtTuDong.capNhatHetBuoi(t, null);
    }

    /** JOB-18. Trả {sửa, xung đột}. */
    @Transactional
    public int[] doiSoatHoiVien(Long t) {
        datTenant(t);
        @SuppressWarnings("unchecked")
        List<Object[]> lech = em.createNativeQuery("""
                select mb.id, mb.status, crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id)
                  from members mb
                 where mb.tenant_id = :t and mb.status in ('active', 'frozen', 'expired')
                   and exists (select 1 from membership_participants pa
                                where pa.tenant_id = mb.tenant_id and pa.customer_id = mb.customer_id)
                   and mb.status is distinct from crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id)
                 for update of mb skip locked""").setParameter("t", t).getResultList();
        for (Object[] r : lech) {
            long id = ((Number) r[0]).longValue();
            em.createNativeQuery("update members set status = :s, updated_at = now() where tenant_id = :t and id = :id")
                    .setParameter("s", r[2]).setParameter("t", t).setParameter("id", id).executeUpdate();
            em.createNativeQuery("""
                            insert into audit_logs (tenant_id, entity_type, entity_id, action, before_data, after_data, reason)
                            values (:t, 'Member', :id, 'SYNC_STATUS',
                                    jsonb_build_object('status', cast(:cu as text)),
                                    jsonb_build_object('status', cast(:moi as text), 'nguon', 'dong-bo'),
                                    'JOB-18 đối soát hồ sơ hội viên theo gói (SYS-15)')""")
                    .setParameter("t", t).setParameter("id", id).setParameter("cu", r[1]).setParameter("moi", r[2])
                    .executeUpdate();
        }

        @SuppressWarnings("unchecked")
        List<Object[]> xungDot = em.createNativeQuery("""
                select mb.id, mb.member_code, mb.home_branch_id, c.full_name
                  from members mb join customers c on c.id = mb.customer_id
                 where mb.tenant_id = :t and c.archived_at is not null and mb.status in ('active', 'frozen')""")
                .setParameter("t", t).getResultList();
        List<Long> ids = new java.util.ArrayList<>();
        for (Object[] r : xungDot) {
            long id = ((Number) r[0]).longValue();
            Long b = r[2] == null ? null : ((Number) r[2]).longValue();
            ids.add(id);
            ghi.gui(t, ghi.nguoiCoQuyen(t, "CLUB_MANAGE", b), new ThongBaoGhi.Viec("hoi_vien.lech", "member", id, b,
                    "warning", "Hội viên " + r[1] + " (" + r[3] + "): hồ sơ khách đã ngừng dùng",
                    "MEMBER_SYNC_CONFLICT — xem lại hồ sơ hội viên (SYS-15).", null));
        }
        ghi.dongNgoai(t, "hoi_vien.lech", ids);
        if (!lech.isEmpty() || !xungDot.isEmpty()) {
            log.info("JOB-18 tenant {}: sửa {} hồ sơ hội viên lệch, {} xung đột cần Quản lý CLB", t, lech.size(), xungDot.size());
        }
        return new int[] {lech.size(), xungDot.size()};
    }
}
