package vn.vfl.crm.service.membership.renewal;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;

import java.util.ArrayList;
import java.util.List;

/**
 * RPT-07 — Gói sắp hết hạn: gói thời hạn còn ≤ 30 ngày và gói PT còn ≤ 3 buổi, kèm Lead tái tục
 * và Sale phụ trách (QĐ11). Bỏ gói đã có gói nối tiếp (đã tái tục).
 */
@Service
public class GoiSapHetHanService {

    static final String READ = "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('REPORT_SALES') "
            + "or hasAuthority('LEAD_VIEW') or hasAuthority('LEAD_WORK') or hasAuthority('MEMBER_VIEW')";

    @PersistenceContext
    private EntityManager em;

    public record Dong(
            String membershipId,
            String maGoi,
            String khachHangId,
            String khachHangTen,
            String khachHangSdt,
            String sanPham,
            /* mbs | pt */
            String loai,
            String trangThai,
            /* yyyy-MM-dd giờ VN */
            String hetHan,
            Integer conNgay,
            Integer conBuoi,
            String locationId,
            String locationTen,
            String leadId,
            String leadStage,
            String saleTen) {}

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<Dong> danhSach(Long locationId) {
        return danhSach(locationId, false);
    }

    /**
     * @param cuaToi 01/11 — chỉ gói của khách mà NGƯỜI ĐANG ĐĂNG NHẬP phụ trách, ở MỌI CLB (Sale bán ở mọi
     *               CLB): Lead tái tục giao cho mình, Sale chăm sóc gói, Sale ghi doanh số dòng đơn, hoặc
     *               Sale của Lead gốc — cùng thứ tự ứng viên với RenewalJobService.saleCuaGoi. Tài khoản không
     *               gắn nhân viên thì rỗng.
     */
    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<Dong> danhSach(Long locationId, boolean cuaToi) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long toi = null;
        if (cuaToi) {
            toi = em.createQuery("select u.employee.id from User u where u.id = :u and u.tenant.id = :t", Long.class)
                    .setParameter("u", TenantContext.getCurrentUserId()).setParameter("t", tenantId)
                    .getResultStream().findFirst().orElse(null);
            if (toi == null) return List.of();
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                select * from (
                  select m.id, m.membership_no, c.id as cid, c.full_name, c.phone, p.name, p.product_type, m.status,
                         to_char(m.valid_until at time zone b.timezone, 'YYYY-MM-DD') as het_han,
                         (m.valid_until at time zone b.timezone)::date - (now() at time zone b.timezone)::date as con_ngay,
                         (select sum(eb.units_balance) from v_entitlement_balance eb
                           where eb.membership_id = m.id and eb.usage_kind = 'pt' and not eb.is_unlimited) as con_buoi,
                         b.id as bid, b.name as bten, l.id as lid, l.stage, e.full_name as sale
                    from memberships m
                    join order_items oi on oi.id = m.order_item_id
                    join orders o on o.id = oi.order_id
                    join customers c on c.id = o.customer_id
                    join product_versions v on v.id = oi.product_version_id
                    join products p on p.id = v.product_id
                    join branches b on b.id = o.branch_id
                    left join leads l on l.tenant_id = m.tenant_id and l.source_membership_id = m.id
                                     and l.opportunity_type = 'renewal' and l.stage not in ('won', 'lost')
                    left join employees e on e.id = l.assigned_sale_id
                   where m.tenant_id = :t and m.status in ('active', 'frozen')
                     and p.product_type in ('membership', 'pt_package')
                     and (cast(:b as bigint) is null or o.branch_id = cast(:b as bigint))
                     and not exists (select 1 from memberships n where n.tenant_id = m.tenant_id
                                      and n.previous_membership_id = m.id and n.status <> 'cancelled')
                     and (cast(:e as bigint) is null
                          or l.assigned_sale_id = cast(:e as bigint)
                          or exists (select 1 from membership_staff_assignments a
                                      where a.tenant_id = m.tenant_id and a.membership_id = m.id
                                        and a.assignment_role = 'care_sale' and a.employee_id = cast(:e as bigint)
                                        and a.valid_from <= now() and (a.valid_until is null or a.valid_until > now()))
                          or exists (select 1 from sales_attributions s
                                      where s.tenant_id = m.tenant_id and s.order_item_id = oi.id
                                        and s.credit_group = 'SALE' and s.employee_id = cast(:e as bigint))
                          or exists (select 1 from leads lg where lg.id = o.lead_id
                                      and lg.assigned_sale_id = cast(:e as bigint)))
                ) x
                 where (x.product_type = 'membership' and x.con_ngay <= 30)
                    or (x.product_type = 'pt_package' and x.con_buoi is not null and x.con_buoi <= 3)
                 order by coalesce(x.con_ngay, 9999), x.con_buoi nulls last
                 limit 500""")
                .setParameter("t", tenantId).setParameter("b", locationId).setParameter("e", toi).getResultList();
        List<Dong> ra = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            ra.add(new Dong(str(r[0]), (String) r[1], str(r[2]), (String) r[3], (String) r[4], (String) r[5],
                    "pt_package".equals(r[6]) ? "pt" : "mbs", (String) r[7], (String) r[8], intg(r[9]), intg(r[10]),
                    str(r[11]), (String) r[12], str(r[13]), (String) r[14], (String) r[15]));
        }
        return ra;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static Integer intg(Object o) {
        return o == null ? null : ((Number) o).intValue();
    }
}
