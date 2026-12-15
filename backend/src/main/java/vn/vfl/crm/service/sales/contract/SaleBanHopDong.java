package vn.vfl.crm.service.sales.contract;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.SalesAttribution;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.FieldValidationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Sale bán của một hợp đồng (phản hồi 30/10/2026).
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Một <b>lead</b> chỉ có MỘT sale phụ trách (đã có: {@code leads.assigned_sale_id} +
 *       {@code ex_lead_owner_period}). Hợp đồng thì ghi được <b>tối đa 2 nhân viên tư vấn</b> —
 *       Sale hoặc PT. Nhóm ghi là {@code SALE} ("người bán") bất kể chức danh: đây là phần ghi
 *       doanh số bán, không phải nhóm {@code PT} của buổi dạy.</li>
 *   <li>15/12/2026: người phụ trách lead (hoặc Sale take care / người bán gần nhất của khách) chỉ là
 *       gợi ý điền sẵn, đổi được; lập hợp đồng mà bỏ người gợi ý thì ghi nhật ký
 *       {@code SALE_DEFAULT_OVERRIDE}. Gửi danh sách rỗng = khách tự đến, không ghi người bán.</li>
 *   <li>Tỷ lệ chia tự tính theo số người: {@code 1 / n}. Ai lập hợp đồng cũng thêm được.</li>
 *   <li>Không gửi danh sách thì lấy sale phụ trách lead — hợp đồng cũ / client cũ vẫn ra đúng người
 *       như trước. Lead chưa có sale và không gửi ai → lỗi: <b>hợp đồng bắt buộc có người bán</b>
 *       (31/10: người lập — admin, lễ tân — không phải người bán).</li>
 *   <li>Gán / đổi người bán sau khi lập: {@code HopDongCommandService.ganNguoiBan}.</li>
 * </ul>
 *
 * <h2>Lưu ở đâu</h2>
 * {@code sales_attributions} (V0), nhóm {@code SALE}, một dòng cho mỗi (dòng đơn × sale). Bảng này
 * đã được Bảng lương (hoa hồng chia đều) và gia hạn (người phụ trách tái tục) đọc; báo cáo Hiệu suất
 * bán hàng đọc nó từ 30/10.
 */
@Service
public class SaleBanHopDong {

    public static final int TOI_DA = 2;
    static final String NHOM_SALE = "SALE";

    @PersistenceContext
    private EntityManager em;

    /**
     * Chuẩn hoá và kiểm danh sách sale bán gửi lên cho một đơn. Ném lỗi ô {@code saleBanIds} khi sai.
     *
     * @return id nhân viên theo thứ tự gửi lên (không trùng); rỗng = không ghi gì
     */
    @Transactional(readOnly = true)
    public List<Long> chuanHoa(Long tenantId, Order order, List<String> saleBanIds) {
        return chuanHoa(tenantId, order, saleBanIds, false);
    }

    /**
     * @param allowNone an explicit empty list means "no seller" (the customer came on their own); a missing list
     *                  still falls back to the lead's owner
     */
    @Transactional(readOnly = true)
    public List<Long> chuanHoa(Long tenantId, Order order, List<String> saleBanIds, boolean allowNone) {
        Set<Long> ds = new LinkedHashSet<>();
        if (saleBanIds != null) {
            for (String s : saleBanIds) {
                if (s == null || s.isBlank()) continue;
                try {
                    ds.add(Long.valueOf(s.trim()));
                } catch (NumberFormatException e) {
                    throw new FieldValidationException("saleBanIds", "Nhân viên tư vấn không hợp lệ.");
                }
            }
        }
        Long saleLead = order.getLead() == null || order.getLead().getAssignedSale() == null
                ? null : order.getLead().getAssignedSale().getId();
        if (ds.isEmpty() && allowNone && saleBanIds != null) return List.of();
        if (ds.isEmpty()) {
            /* 31/10: hợp đồng PHẢI có người bán. Người lập (admin, lễ tân) không tự động là người bán —
               trước đây doanh số rơi về người lập khi lead chưa có sale. */
            if (saleLead == null) {
                throw new FieldValidationException("saleBanIds",
                        "Chọn nhân viên tư vấn (người bán) cho hợp đồng — người lập hợp đồng không tự động là người bán.");
            }
            return List.of(saleLead);
        }
        if (ds.size() > TOI_DA) {
            throw new FieldValidationException("saleBanIds", "Hợp đồng ghi tối đa " + TOI_DA + " nhân viên tư vấn.");
        }
        for (Long id : ds) {
            Long co = em.createQuery("select count(e) from Employee e where e.id = :id and e.tenant.id = :t",
                            Long.class)
                    .setParameter("id", id).setParameter("t", tenantId).getSingleResult();
            if (co == 0) {
                throw new FieldValidationException("saleBanIds", "Không tìm thấy nhân viên tư vấn.");
            }
        }
        return new ArrayList<>(ds);
    }

    /** Xoá sale bán của mọi dòng của đơn — gọi TRƯỚC khi thay dòng (khoá ngoại tới order_items). */
    @Transactional
    public void xoa(Long tenantId, Long orderId) {
        em.createQuery("delete from SalesAttribution s where s.tenant.id = :t and s.orderItem.id in "
                        + "(select i.id from OrderItem i where i.tenant.id = :t and i.order.id = :o)")
                .setParameter("t", tenantId).setParameter("o", orderId).executeUpdate();
    }

    /** Ghi sale bán cho mọi dòng của đơn, mỗi người phần {@code 1 / n}. */
    @Transactional
    public void ghi(Long tenantId, Long orderId, List<Long> nhanVienIds) {
        if (nhanVienIds == null || nhanVienIds.isEmpty()) return;
        List<OrderItem> dong = em.createQuery(
                        "select i from OrderItem i where i.tenant.id = :t and i.order.id = :o", OrderItem.class)
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList();
        BigDecimal phan = tyLe(nhanVienIds.size());
        Tenant tenant = em.getReference(Tenant.class, tenantId);
        OffsetDateTime luc = OffsetDateTime.now();
        for (OrderItem i : dong) {
            for (Long nv : nhanVienIds) {
                em.persist(SalesAttribution.builder()
                        .tenant(tenant)
                        .orderItem(i)
                        .employee(em.getReference(Employee.class, nv))
                        .creditGroup(NHOM_SALE)
                        .shareRatio(phan)
                        .createdAt(luc)
                        .updatedAt(luc)
                        .build());
            }
        }
        em.flush();
    }

    /** Sale bán đã ghi của một đơn (theo thứ tự ghi). Rỗng khi hợp đồng chưa khai. */
    @Transactional(readOnly = true)
    public List<HopDongViews.SaleBan> doc(Long tenantId, Long orderId) {
        List<Object[]> rows = em.createQuery(
                        "select e.id, coalesce(e.displayName, e.fullName), min(s.id) from SalesAttribution s "
                                + "join s.employee e join s.orderItem i "
                                + "where s.tenant.id = :t and i.order.id = :o and s.creditGroup = :g "
                                + "group by e.id, e.displayName, e.fullName order by min(s.id)", Object[].class)
                .setParameter("t", tenantId).setParameter("o", orderId).setParameter("g", NHOM_SALE)
                .getResultList();
        List<HopDongViews.SaleBan> out = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            out.add(new HopDongViews.SaleBan(String.valueOf(r[0]), (String) r[1]));
        }
        return out;
    }

    /**
     * Trong các nhân viên cho trước, ai là PT: vị trí PT / Giáo viên còn hiệu lực, hoặc vai trò COACH /
     * PT_MANAGER (theo CLB hay cả đơn vị). Dùng để in hợp đồng tách "Sale phụ trách" và "PT phụ trách"
     * (03/11) — cùng định nghĩa HLV với Lịch PT và danh mục lead.
     */
    @Transactional(readOnly = true)
    public Set<Long> laPt(Long tenantId, java.util.Collection<Long> nhanVienIds) {
        if (nhanVienIds == null || nhanVienIds.isEmpty()) return Set.of();
        @SuppressWarnings("unchecked")
        List<Number> rows = em.createNativeQuery("""
                        select ejr.employee_id
                          from employee_job_roles ejr
                          join job_roles jr on jr.id = ejr.job_role_id
                         where ejr.tenant_id = :t and ejr.employee_id in (:ids)
                           and jr.code in ('PT', 'GIAO_VIEN')
                           and ejr.valid_from <= current_date
                           and (ejr.valid_to is null or ejr.valid_to >= current_date)
                        union
                        select u.employee_id
                          from user_branch_roles ubr
                          join users u on u.id = ubr.user_id
                          join app_roles r on r.id = ubr.role_id
                         where ubr.tenant_id = :t and u.employee_id in (:ids) and r.code in ('COACH', 'PT_MANAGER')
                        union
                        select u.employee_id
                          from tenant_user_roles tur
                          join users u on u.id = tur.user_id
                          join app_roles r on r.id = tur.role_id
                         where tur.tenant_id = :t and u.employee_id in (:ids) and r.code in ('COACH', 'PT_MANAGER')
                        """)
                .setParameter("t", tenantId).setParameter("ids", nhanVienIds)
                .getResultList();
        Set<Long> out = new LinkedHashSet<>();
        for (Number n : rows) out.add(n.longValue());
        return out;
    }

    /** Seller suggested for a customer's new contract; null fields = none. source: take_care / last_sale / lead. */
    public record SuggestedSeller(String employeeId, String name, String source) {
        static final SuggestedSeller NONE = new SuggestedSeller(null, null, null);
    }

    /**
     * 15/12/2026: the Sale taking care of the customer (care_sale on one of their packages, running packages
     * first), else the first seller of their latest contract.
     */
    @Transactional(readOnly = true)
    public SuggestedSeller suggest(Long tenantId, Long customerId) {
        if (customerId == null) return SuggestedSeller.NONE;
        @SuppressWarnings("unchecked")
        List<Object[]> care = em.createNativeQuery("""
                        select e.id, coalesce(e.display_name, e.full_name)
                          from membership_participants pa
                          join memberships ms on ms.tenant_id = pa.tenant_id and ms.id = pa.membership_id
                          join membership_staff_assignments a on a.tenant_id = ms.tenant_id and a.membership_id = ms.id
                          join employees e on e.id = a.employee_id
                         where pa.tenant_id = :t and pa.customer_id = :c and a.assignment_role = 'care_sale'
                           and ms.status <> 'cancelled'
                           and a.valid_from <= now() and (a.valid_until is null or a.valid_until > now())
                         order by (ms.status in ('active', 'frozen') and ms.valid_until > now()) desc,
                                  ms.valid_until desc nulls last, a.valid_from desc, a.id desc
                         limit 1""")
                .setParameter("t", tenantId).setParameter("c", customerId).getResultList();
        if (!care.isEmpty()) {
            return new SuggestedSeller(String.valueOf(care.get(0)[0]), (String) care.get(0)[1], "take_care");
        }
        @SuppressWarnings("unchecked")
        List<Object[]> last = em.createNativeQuery("""
                        select e.id, coalesce(e.display_name, e.full_name)
                          from sales_attributions s
                          join order_items i on i.id = s.order_item_id
                          join orders o on o.id = i.order_id
                          join employees e on e.id = s.employee_id
                         where s.tenant_id = :t and o.customer_id = :c and s.credit_group = 'SALE'
                           and o.status <> 'cancelled'
                         order by o.created_at desc, o.id desc, s.id
                         limit 1""")
                .setParameter("t", tenantId).setParameter("c", customerId).getResultList();
        if (!last.isEmpty()) {
            return new SuggestedSeller(String.valueOf(last.get(0)[0]), (String) last.get(0)[1], "last_sale");
        }
        return SuggestedSeller.NONE;
    }

    /** {@code 1 / n} với 6 chữ số (numeric(7,6)). */
    static BigDecimal tyLe(int n) {
        return BigDecimal.ONE.divide(BigDecimal.valueOf(Math.max(1, n)), 6, RoundingMode.HALF_UP);
    }
}
