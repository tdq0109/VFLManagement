package vn.vfl.crm.service.lichpt;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Việc tự động của Lịch PT / gói PT — không có người bấm.
 *
 * <ul>
 *   <li><b>MEM-11 / PTP-07</b> {@link #huyLichTuongLai}: gói hết hạn (hoặc huỷ) → huỷ lịch tương lai
 *       dùng gói, KHÔNG trừ buổi; buổi PT không còn ai thì huỷ luôn để HLV được trả giờ.</li>
 *   <li><b>PTB-08 / AC-061</b> {@link #danhVangQuaHan}: lịch đã xác nhận, quá giờ bắt đầu + ân hạn
 *       (luật CLB, mặc định 15 phút) mà khách chưa vào → Khách không đến; gói có
 *       {@code deduct_no_show_snapshot} thì trừ buổi (cùng luật nút "Vắng" của LichPtService).</li>
 *   <li><b>PTP-08 / AC-066</b> {@link #capNhatHetBuoi}: gói PT còn 0 buổi và không còn lịch giữ buổi
 *       → Hết buổi ({@code exhausted}); có đảo trừ / cộng buổi và còn hạn → trở lại Đang hiệu lực.</li>
 * </ul>
 *
 * <p>Không có {@code @Transactional}: chạy trong giao dịch của bên gọi, bên gọi đã đặt
 * {@code crm.tenant_id} (job) hoặc có người đăng nhập (LichPtService). Người ghi của sự kiện / bút toán
 * là người đã đặt lịch ({@code bookings.created_by}); lý do ghi "[tự động]".
 */
@Component
@Slf4j
public class LichPtTuDong {

    static final String LY_DO_HET_HAN = "[tự động] Gói đã hết hạn (MEM-11) — huỷ lịch, không trừ buổi";
    static final String LY_DO_VANG = "[tự động] Quá ân hạn, khách chưa vào (PTB-08)";

    @PersistenceContext
    private EntityManager em;

    /** Huỷ lịch tương lai (chưa diễn ra) của các gói. Trả số lịch đã huỷ. */
    public int huyLichTuongLai(Long tenantId, Collection<Long> membershipIds, String lyDo) {
        if (membershipIds == null || membershipIds.isEmpty()) return 0;
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select b.id, b.status, b.session_id, s.session_kind, b.created_by
                          from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                          join membership_entitlements e on e.tenant_id = b.tenant_id and e.id = b.entitlement_id
                         where b.tenant_id = :t and e.membership_id in (:m)
                           and b.status in ('pending', 'waitlisted', 'confirmed')
                           and s.starts_at > now()
                         order by b.id
                           for update of b skip locked
                        """)
                .setParameter("t", tenantId).setParameter("m", List.copyOf(membershipIds)).getResultList();
        for (Object[] r : rows) {
            long booking = ((Number) r[0]).longValue();
            em.createNativeQuery("""
                            update bookings set status = 'cancelled', reserved_units = 0, cancelled_at = now(),
                                   cancel_reason = :ly, updated_at = now()
                             where tenant_id = :t and id = :b
                            """)
                    .setParameter("ly", lyDo).setParameter("t", tenantId).setParameter("b", booking).executeUpdate();
            suKien(tenantId, booking, (String) r[1], "cancelled", ((Number) r[4]).longValue(), lyDo);
            if ("pt".equals(r[3])) huyBuoiTrong(tenantId, ((Number) r[2]).longValue(), lyDo);
        }
        if (!rows.isEmpty()) log.info("MEM-11 tenant {}: huỷ {} lịch tương lai của gói hết hạn", tenantId, rows.size());
        return rows.size();
    }

    /** PTB-08: đánh Vắng lịch PT quá ân hạn. Trả số lịch đã đánh. */
    public int danhVangQuaHan(Long tenantId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select b.id, b.session_id, b.created_by, b.entitlement_id, b.consumption_cycle,
                               coalesce(e.units_per_use, 1), coalesce(e.is_unlimited, false),
                               coalesce(m.deduct_no_show_snapshot, false), m.id,
                               exists (select 1 from usage_ledger u
                                        where u.booking_id = b.id and u.entry_type = 'consume'
                                          and u.booking_cycle = b.consumption_cycle
                                          and not exists (select 1 from usage_ledger x where x.reverses_entry_id = u.id))
                          from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                          left join membership_entitlements e on e.tenant_id = b.tenant_id and e.id = b.entitlement_id
                          left join memberships m on m.tenant_id = b.tenant_id and m.id = e.membership_id
                          left join lateral (
                              select p.grace_minutes from pt_booking_policies p
                               where p.tenant_id = b.tenant_id and (p.branch_id = s.branch_id or p.branch_id is null)
                               order by p.branch_id nulls last limit 1) pol on true
                         where b.tenant_id = :t and s.session_kind = 'pt' and b.status = 'confirmed'
                           and not b.is_trial
                           and s.status <> 'cancelled'
                           and s.starts_at + make_interval(mins => coalesce(pol.grace_minutes, 15)) < now()
                         order by b.id
                           for update of b skip locked
                        """)
                .setParameter("t", tenantId).getResultList();
        List<Long> goiDaTru = new ArrayList<>();
        for (Object[] r : rows) {
            long booking = ((Number) r[0]).longValue();
            long nguoi = ((Number) r[2]).longValue();
            boolean coGoi = r[3] != null;
            boolean tru = coGoi && !Boolean.TRUE.equals(r[6]) && Boolean.TRUE.equals(r[7]) && !Boolean.TRUE.equals(r[9]);
            if (tru) {
                int luot = ((Number) r[4]).intValue();
                em.createNativeQuery("""
                                insert into usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, booking_id,
                                                          booking_cycle, created_by, reason, idempotency_key)
                                values (:t, :e, 'consume', :d, :b, :luot, :u, :ly, :key)
                                on conflict do nothing
                                """)
                        .setParameter("t", tenantId).setParameter("e", ((Number) r[3]).longValue())
                        .setParameter("d", -((Number) r[5]).intValue()).setParameter("b", booking)
                        .setParameter("luot", luot).setParameter("u", nguoi).setParameter("ly", LY_DO_VANG)
                        .setParameter("key", "pt:consume:" + booking + ":" + luot)
                        .executeUpdate();
                goiDaTru.add(((Number) r[8]).longValue());
            }
            em.createNativeQuery("""
                            update bookings set status = 'no_show', reserved_units = 0, updated_at = now()
                             where tenant_id = :t and id = :b and status = 'confirmed'
                            """)
                    .setParameter("t", tenantId).setParameter("b", booking).executeUpdate();
            em.createNativeQuery("""
                            update sessions set status = 'completed', operation_outcome = 'no_show', updated_at = now()
                             where tenant_id = :t and id = :s and status <> 'cancelled'
                            """)
                    .setParameter("t", tenantId).setParameter("s", ((Number) r[1]).longValue()).executeUpdate();
            suKien(tenantId, booking, "confirmed", "no_show", nguoi,
                    LY_DO_VANG + (tru ? " — đã trừ buổi" : " — không trừ buổi"));
        }
        for (Long m : goiDaTru) capNhatHetBuoi(tenantId, m);
        if (!rows.isEmpty()) log.info("PTB-08 tenant {}: tự đánh Vắng {} lịch PT", tenantId, rows.size());
        return rows.size();
    }

    /**
     * PTP-08: đồng bộ trạng thái Hết buổi của gói PT.
     *
     * @param membershipId một gói (gọi ngay sau khi trừ buổi); null = mọi gói PT của tenant (job)
     * @return số gói đổi trạng thái
     */
    public int capNhatHetBuoi(Long tenantId, Long membershipId) {
        /* Gói PT "hết buổi": mọi quyền lợi PT có giới hạn đều còn ≤ 0 (v_entitlement_balance đã trừ phần
           đang giữ cho lịch chưa diễn ra) — còn lịch giữ buổi thì chưa hết. */
        String dk = """
                p.product_type = 'pt_package'
                and exists (select 1 from membership_entitlements e
                             where e.tenant_id = m.tenant_id and e.membership_id = m.id
                               and e.usage_kind = 'pt' and not coalesce(e.is_unlimited, false))
                and not exists (select 1 from v_entitlement_balance eb
                                 where eb.membership_id = m.id and eb.usage_kind = 'pt' and not eb.is_unlimited
                                   and eb.units_balance > 0)
                and not exists (select 1 from bookings b
                                  join membership_entitlements e2 on e2.tenant_id = b.tenant_id and e2.id = b.entitlement_id
                                 where b.tenant_id = m.tenant_id and e2.membership_id = m.id
                                   and b.status in ('pending', 'waitlisted', 'confirmed', 'checked_in'))
                """;
        String phamVi = membershipId == null ? "" : " and m.id = :mid";
        var het = em.createNativeQuery("""
                        update memberships m set status = 'exhausted', updated_at = now()
                          from order_items oi
                          join product_versions v on v.id = oi.product_version_id
                          join products p on p.id = v.product_id
                         where m.tenant_id = :t and m.order_item_id = oi.id and m.status = 'active'
                           and """ + " " + dk + phamVi)
                .setParameter("t", tenantId);
        var lai = em.createNativeQuery("""
                        update memberships m set status = 'active', updated_at = now()
                          from order_items oi
                          join product_versions v on v.id = oi.product_version_id
                          join products p on p.id = v.product_id
                         where m.tenant_id = :t and m.order_item_id = oi.id and m.status = 'exhausted'
                           and p.product_type = 'pt_package'
                           and (m.valid_until is null or m.valid_until > now())
                           and exists (select 1 from v_entitlement_balance eb
                                        where eb.membership_id = m.id and eb.usage_kind = 'pt'
                                          and (eb.is_unlimited or eb.units_balance > 0))""" + phamVi)
                .setParameter("t", tenantId);
        if (membershipId != null) {
            het.setParameter("mid", membershipId);
            lai.setParameter("mid", membershipId);
        }
        int n = het.executeUpdate() + lai.executeUpdate();
        if (n > 0) log.info("PTP-08 tenant {}: {} gói PT đổi trạng thái Hết buổi / Đang hiệu lực", tenantId, n);
        return n;
    }

    private void suKien(Long tenantId, long booking, String tu, String den, long nguoi, String lyDo) {
        em.createNativeQuery("""
                        insert into booking_events (tenant_id, booking_id, from_status, to_status, actor_user_id,
                                                    reason, event_type)
                        values (:t, :b, :tu, :den, :u, :ly, 'status')
                        """)
                .setParameter("t", tenantId).setParameter("b", booking).setParameter("tu", tu).setParameter("den", den)
                .setParameter("u", nguoi).setParameter("ly", lyDo).executeUpdate();
    }

    private void huyBuoiTrong(Long tenantId, long session, String lyDo) {
        em.createNativeQuery("""
                        update sessions set status = 'cancelled', cancellation_reason = :ly, updated_at = now()
                         where tenant_id = :t and id = :s and status = 'scheduled'
                           and not exists (select 1 from bookings o
                                            where o.tenant_id = sessions.tenant_id and o.session_id = sessions.id
                                              and o.status <> 'cancelled')
                        """)
                .setParameter("ly", lyDo).setParameter("t", tenantId).setParameter("s", session).executeUpdate();
    }
}
