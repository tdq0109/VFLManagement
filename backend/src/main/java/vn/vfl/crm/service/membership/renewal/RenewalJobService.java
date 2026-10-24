package vn.vfl.crm.service.membership.renewal;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * JOB-04 — phát hiện gói sắp hết hạn và tạo Lead tái tục (REN-01, REN-02, REN-03, PTP-12; QĐ11).
 *
 * <h2>Mốc</h2>
 * <ul>
 *   <li>Gói thời hạn Đang hiệu lực / Tạm khoá còn ≤ 30 ngày: mốc {@code 30} — tạo Lead loại
 *       "tái tục" gắn khách (chủ gói) và gói nguồn, giao cho Sale đã bán gói (REN-03). Sale đã
 *       nghỉ hoặc không còn ở CLB thì Lead ở Mới để Quản lý CLB giao.</li>
 *   <li>Còn ≤ 15 và ≤ 7 ngày: mốc {@code 15}, {@code 7} — việc nhắc trên Lead tái tục đang mở
 *       (AC-068: không tạo Lead mới).</li>
 *   <li>Gói PT còn ≤ 3 buổi: mốc {@code pt3} — Lead tái tục cho gói PT (PTP-12).</li>
 * </ul>
 * Bỏ qua gói đã có gói nối tiếp (REN-01 "gói chưa có gói nối tiếp đã chốt đơn"). Mỗi (gói, mốc) chỉ
 * xử lý một lần — {@code renewal_milestones} khoá duy nhất; mỗi gói một Lead tái tục đang mở
 * ({@code uq_open_renewal}).
 *
 * <p>Chạy trên luồng scheduler không có người đăng nhập: lớp này nằm trong danh sách loại trừ của
 * {@code TenantContextAspect} và tự đặt {@code crm.tenant_id}. Lịch sử giai đoạn và việc nhắc cần
 * một người ghi: dùng tài khoản đã lập đơn gốc (người bán), lý do ghi rõ "[tự động] JOB-04".
 */
@Service
@Slf4j
public class RenewalJobService {

    static final String LY_DO = "[tự động] JOB-04 tái tục";

    @PersistenceContext
    private EntityManager em;

    public record KetQua(int leadMoi, int viecNhac) {}

    /**
     * Kết quả mở Lead tái tục cho một gói.
     *
     * @param leadId  Lead dùng để nhắc (vừa tạo, Lead tái tục đang mở, hoặc Lead mở cùng nhu cầu); null = không có
     * @param taoMoi  true chỉ khi vừa INSERT Lead mới
     * @param viecTao số việc nhắc vừa tạo trong lần mở này
     */
    record MoLead(Long leadId, boolean taoMoi, int viecTao) {}

    @Transactional
    public KetQua quet(Long tenantId) {
        em.createNativeQuery("select set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
        int leadMoi = 0;
        int viec = 0;

        @SuppressWarnings("unchecked")
        List<Object[]> goi = em.createNativeQuery("""
                select m.id, m.membership_no, o.customer_id, o.branch_id, o.created_by, oi.id,
                       p.product_type,
                       (m.valid_until at time zone b.timezone)::date - (now() at time zone b.timezone)::date as con_ngay,
                       (select coalesce(sum(eb.units_balance), 0) from v_entitlement_balance eb
                         where eb.membership_id = m.id and eb.usage_kind = 'pt' and not eb.is_unlimited) as con_buoi,
                       p.name
                  from memberships m
                  join order_items oi on oi.id = m.order_item_id
                  join orders o on o.id = oi.order_id
                  join product_versions v on v.id = oi.product_version_id
                  join products p on p.id = v.product_id
                  join branches b on b.id = o.branch_id
                 where m.tenant_id = :t
                   and m.status in ('active', 'frozen')
                   and p.product_type in ('membership', 'pt_package')
                   and not exists (select 1 from memberships n
                                    where n.tenant_id = m.tenant_id and n.previous_membership_id = m.id
                                      and n.status <> 'cancelled')
                """).setParameter("t", tenantId).getResultList();

        for (Object[] r : goi) {
            long membershipId = ((Number) r[0]).longValue();
            String loai = (String) r[6];
            Integer conNgay = r[7] == null ? null : ((Number) r[7]).intValue();
            int conBuoi = r[8] == null ? 0 : ((Number) r[8]).intValue();
            if ("pt_package".equals(loai)) {
                if (conBuoi > 0 && conBuoi <= 3 && !daXuLy(tenantId, membershipId, "pt3")) {
                    MoLead mo = moLead(tenantId, r, "Gói PT " + r[1] + " còn " + conBuoi + " buổi");
                    if (mo.leadId() != null) {
                        ghiMoc(tenantId, membershipId, "pt3", mo.leadId(), null, "Còn " + conBuoi + " buổi");
                        if (mo.taoMoi()) leadMoi++;
                        viec += mo.viecTao();
                    }
                }
                continue;
            }
            if (conNgay == null) continue;
            if (conNgay <= 30 && !daXuLy(tenantId, membershipId, "30")) {
                MoLead mo = moLead(tenantId, r, "Gói " + r[1] + " (" + r[9] + ") còn " + conNgay + " ngày");
                if (mo.leadId() != null) {
                    ghiMoc(tenantId, membershipId, "30", mo.leadId(), null, "Còn " + conNgay + " ngày");
                    if (mo.taoMoi()) leadMoi++;
                    viec += mo.viecTao();
                }
            }
            for (String moc : new String[] {"15", "7"}) {
                if (conNgay <= Integer.parseInt(moc) && !daXuLy(tenantId, membershipId, moc)) {
                    Long lead = leadMo(tenantId, membershipId);
                    if (lead == null) {
                        MoLead mo = moLead(tenantId, r, "Gói " + r[1] + " còn " + conNgay + " ngày");
                        if (mo.leadId() == null) continue;
                        lead = mo.leadId();
                        if (mo.taoMoi()) leadMoi++;
                        viec += mo.viecTao();
                    }
                    Long task = taoViec(tenantId, lead, ((Number) r[4]).longValue(),
                            "Gói " + r[1] + " còn " + conNgay + " ngày — gọi khách tái tục",
                            "Mốc " + moc + " ngày (REN-02). " + LY_DO + ".");
                    ghiMoc(tenantId, membershipId, moc, lead, task, "Còn " + conNgay + " ngày");
                    viec++;
                }
            }
        }
        if (leadMoi + viec > 0) log.info("JOB-04 tenant {}: {} lead tái tục, {} việc nhắc", tenantId, leadMoi, viec);
        return new KetQua(leadMoi, viec);
    }

    /**
     * Lead tái tục đang mở của gói; chưa có thì tạo (REN-02) và giao (REN-03). Bộ đếm của
     * {@link #quet} đọc {@link MoLead#taoMoi()} / {@link MoLead#viecTao()}, không suy từ leadId.
     */
    private MoLead moLead(Long tenantId, Object[] r, String ghiChu) {
        long membershipId = ((Number) r[0]).longValue();
        Long co = leadMo(tenantId, membershipId);
        if (co != null) return new MoLead(co, false, 0);
        long customerId = ((Number) r[2]).longValue();
        long branchId = ((Number) r[3]).longValue();
        long nguoiGhi = ((Number) r[4]).longValue();
        long orderItemId = ((Number) r[5]).longValue();
        Long dichVu = dau(em.createNativeQuery("""
                        select min(e.service_type_id) from membership_entitlements e
                         where e.tenant_id = :t and e.membership_id = :m""")
                .setParameter("t", tenantId).setParameter("m", membershipId)
                .getResultList());

        /* Khách đang có Lead mở cùng CLB + cùng nhu cầu (ux_leads_open_per_need): không tạo Lead thứ
           hai — nhắc trên Lead đó. */
        Long trung = dau(em.createNativeQuery("""
                        select l.id from leads l where l.tenant_id = :t and l.customer_id = :c
                           and l.branch_id = :b and coalesce(l.interested_service_id, 0) = coalesce(cast(:s as bigint), 0)
                           and l.stage not in ('won', 'lost') limit 1""")
                .setParameter("t", tenantId).setParameter("c", customerId).setParameter("b", branchId)
                .setParameter("s", dichVu)
                .getResultList());
        if (trung != null) {
            taoViec(tenantId, trung, nguoiGhi, ghiChu + " — gọi khách tái tục", LY_DO + " (khách đang có Lead mở cùng nhu cầu).");
            return new MoLead(trung, false, 1);
        }

        Long sale = saleCuaGoi(tenantId, membershipId, orderItemId, branchId);
        String stage = sale == null ? "new" : "assigned";
        Long leadId = ((Number) em.createNativeQuery("""
                        insert into leads (tenant_id, customer_id, branch_id, assigned_sale_id, stage,
                                           opportunity_type, source_membership_id, interested_service_id,
                                           need_note, next_follow_up_at, created_at, updated_at)
                        values (:t, :c, :b, :sale, :st, 'renewal', :m, :s, :note, now() + interval '1 day',
                                now(), now())
                        returning id""")
                .setParameter("t", tenantId).setParameter("c", customerId).setParameter("b", branchId)
                .setParameter("sale", sale).setParameter("st", stage).setParameter("m", membershipId)
                .setParameter("s", dichVu).setParameter("note", ghiChu)
                .getSingleResult()).longValue();
        em.createNativeQuery("""
                        insert into lead_stage_history (tenant_id, lead_id, from_stage, to_stage, changed_by,
                                                        changed_at, reason, idempotency_key, is_migration_snapshot)
                        values (:t, :l, null, :st, :u, now(), :r, :k, false)""")
                .setParameter("t", tenantId).setParameter("l", leadId).setParameter("st", stage)
                .setParameter("u", nguoiGhi).setParameter("r", LY_DO)
                .setParameter("k", "job04-lead-" + leadId).executeUpdate();
        if (sale != null) {
            em.createNativeQuery("""
                            insert into lead_owner_history (tenant_id, lead_id, employee_id, valid_from, assigned_by, reason,
                                                            is_migration_snapshot, created_at)
                            values (:t, :l, :e, now(), :u, :r, false, now())""")
                    .setParameter("t", tenantId).setParameter("l", leadId).setParameter("e", sale)
                    .setParameter("u", nguoiGhi).setParameter("r", LY_DO + " — Sale đã bán gói nguồn (REN-03)")
                    .executeUpdate();
        }
        return new MoLead(leadId, true, 0);
    }

    /**
     * REN-03: Sale đã bán gói nguồn — sale chăm sóc đang gán cho gói, rồi Sale ghi doanh số dòng đơn,
     * rồi Sale của Lead gốc. Còn làm và còn ở CLB mới giao; không thì null (Lead ở Mới).
     */
    private Long saleCuaGoi(Long tenantId, long membershipId, long orderItemId, long branchId) {
        @SuppressWarnings("unchecked")
        List<Object> ung = em.createNativeQuery("""
                select x.employee_id from (
                    select a.employee_id, 1 as uu_tien from membership_staff_assignments a
                     where a.tenant_id = :t and a.membership_id = :m and a.assignment_role = 'care_sale'
                       and a.valid_from <= now() and (a.valid_until is null or a.valid_until > now())
                    union all
                    select s.employee_id, 2 from sales_attributions s
                     where s.tenant_id = :t and s.order_item_id = :oi and s.credit_group = 'SALE'
                    union all
                    select l.assigned_sale_id, 3 from order_items oi join orders o on o.id = oi.order_id
                      join leads l on l.id = o.lead_id
                     where oi.tenant_id = :t and oi.id = :oi and l.assigned_sale_id is not null
                ) x join employees e on e.id = x.employee_id
                 where e.employment_status = 'active' and (e.end_date is null or e.end_date >= current_date)
                   and (e.home_branch_id = :b or exists (
                        select 1 from users u join user_branch_roles ub on ub.user_id = u.id
                         where u.employee_id = e.id and ub.branch_id = :b))
                 order by x.uu_tien limit 1""")
                .setParameter("t", tenantId).setParameter("m", membershipId).setParameter("oi", orderItemId)
                .setParameter("b", branchId).getResultList();
        return ung.isEmpty() ? null : ((Number) ung.get(0)).longValue();
    }

    private Long leadMo(Long tenantId, long membershipId) {
        return dau(em.createNativeQuery("""
                        select id from leads where tenant_id = :t and source_membership_id = :m
                           and opportunity_type = 'renewal' and stage not in ('won', 'lost') limit 1""")
                .setParameter("t", tenantId).setParameter("m", membershipId)
                .getResultList());
    }

    private Long taoViec(Long tenantId, long leadId, long nguoiGhi, String tieuDe, String ghiChu) {
        return ((Number) em.createNativeQuery("""
                        insert into lead_tasks (tenant_id, lead_id, title, note, due_at, assigned_employee_id,
                                                status, created_by)
                        select :t, l.id, :ti, :no, now() + interval '1 day', l.assigned_sale_id, 'open', :u
                          from leads l where l.id = :l
                        returning id""")
                .setParameter("t", tenantId).setParameter("l", leadId)
                .setParameter("ti", tieuDe.length() > 200 ? tieuDe.substring(0, 200) : tieuDe)
                .setParameter("no", ghiChu).setParameter("u", nguoiGhi)
                .getSingleResult()).longValue();
    }

    private static Long dau(List<?> ds) {
        return ds.isEmpty() ? null : so(ds.get(0));
    }

    private static Long so(Object x) {
        // getResultList() của native query là List thô — ép về Long ở một chỗ.
        return x == null ? null : ((Number) x).longValue();
    }

    private boolean daXuLy(Long tenantId, long membershipId, String moc) {
        return !em.createNativeQuery("""
                        select 1 from renewal_milestones where tenant_id = :t and membership_id = :m and milestone = :k""")
                .setParameter("t", tenantId).setParameter("m", membershipId).setParameter("k", moc)
                .getResultList().isEmpty();
    }

    private void ghiMoc(Long tenantId, long membershipId, String moc, Long leadId, Long taskId, String note) {
        em.createNativeQuery("""
                        insert into renewal_milestones (tenant_id, membership_id, milestone, lead_id, lead_task_id, note)
                        values (:t, :m, :k, :l, :task, :n) on conflict do nothing""")
                .setParameter("t", tenantId).setParameter("m", membershipId).setParameter("k", moc)
                .setParameter("l", leadId).setParameter("task", taskId).setParameter("n", note)
                .executeUpdate();
    }
}
