package vn.vfl.crm.service.lichpt;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.lichpt.FocViews;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.hoivien.MemberProvisioningService;
import vn.vfl.crm.service.sales.DonKhongHopDongService;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Company-gifted PT sessions (FOC, bug log, V87).
 *
 * <ul>
 *   <li>Only holders of {@code PT_FOC_GRANT} at the club (Admin, Director, or a senior manager given the
 *       permission) may grant or adjust. A grant takes effect at once: there is no approval step.</li>
 *   <li>The customer must already hold a running package (active or frozen, not past its end date) that is
 *       not itself a FOC package.</li>
 *   <li>Each grant creates its own PT package: a 0đ order of kind {@code foc} on the hidden system product
 *       {@value #PRODUCT_CODE}, an active membership valid for {@value #DAYS_PER_SESSION} days per session,
 *       one PT entitlement and its opening {@code grant} ledger entry. Bookings on it are typed {@code foc}.</li>
 *   <li>Adjusting the total writes an {@code adjustment} ledger entry with the reason. The total cannot drop
 *       below what is already used or booked. Adding sessions extends the end date by
 *       {@value #DAYS_PER_SESSION} days each; removing sessions leaves the end date as it is.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class FocGrantService {

    public static final String PERMISSION = "PT_FOC_GRANT";
    static final String PRODUCT_CODE = "SYS-PT-FOC";
    static final String PRODUCT_NAME = "Gói PT FOC (công ty tặng)";
    static final int DAYS_PER_SESSION = 4;
    static final int MAX_SESSIONS = 1000;
    static final int MAX_REASON = 500;
    /** Problem code for a caller without {@link #PERMISSION}. */
    private static final String FORBIDDEN = "PT_FOC_FORBIDDEN";
    /** Advisory-lock key for creating the system product once per tenant. */
    private static final int LOCK_PRODUCT = 0x464F4350; // "FOCP"

    @PersistenceContext
    private EntityManager em;
    private final PermissionEvaluator permissionEvaluator;
    private final DonKhongHopDongService orders;
    private final MembershipRepository membershipRepository;
    private final MemberProvisioningService memberProvisioning;
    private final AuditService auditService;

    // ═══════════════════════════════ Query ═══════════════════════════════

    @Transactional(readOnly = true)
    public List<FocViews.FocGrant> listForCustomer(String customerId) {
        long customer = parseId(customerId, "customerId", "Khách hàng");
        Long tenantId = TenantContext.getCurrentTenantId();
        @SuppressWarnings("unchecked")
        List<Object> ids = em.createNativeQuery("""
                        select g.id from pt_foc_grants g
                         where g.tenant_id = :t and g.customer_id = :c order by g.granted_at desc, g.id desc""")
                .setParameter("t", tenantId).setParameter("c", customer).getResultList();
        List<FocViews.FocGrant> out = new ArrayList<>();
        for (Object id : ids) out.add(view(tenantId, ((Number) id).longValue()));
        return out;
    }

    // ═══════════════════════════════ Commands ═══════════════════════════════

    @Transactional
    public FocViews.FocGrant grant(FocViews.GrantInput in) {
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin tặng buổi FOC.");
        ProblemException.Errors errors = new ProblemException.Errors();
        Long customer = idOrNull(in.customerId());
        Long branch = idOrNull(in.branchId());
        if (customer == null) errors.add("customerId", "Chọn hội viên.");
        if (branch == null) errors.add("branchId", "Chọn CLB.");
        checkSessions(in.sessions(), errors);
        String reason = checkReason(in.reason(), errors);
        errors.throwIfAny("Thông tin tặng buổi FOC chưa hợp lệ.");

        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Long userId = principal.getUserId();
        requireBranch(tenantId, branch);
        requireGrantPermission(principal, branch);
        requireRunningPackage(tenantId, customer);
        long serviceType = ptServiceType(tenantId);
        int sessions = in.sessions();

        ProductVersion pv = em.find(ProductVersion.class, systemProductVersion(tenantId));
        Order order = orders.taoDon(branch, customer, null, "foc", null, "Tặng buổi PT FOC: " + reason,
                List.of(new DonKhongHopDongService.Dong(pv, 1, BigDecimal.ZERO)));
        long orderItem = ((Number) em.createNativeQuery(
                        "select id from order_items where tenant_id = :t and order_id = :o order by line_no limit 1")
                .setParameter("t", tenantId).setParameter("o", order.getId()).getSingleResult()).longValue();

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Long maxNo = membershipRepository.findMaxMembershipNoSuffix(tenantId);
        String membershipNo = nextMembershipNo(tenantId, maxNo == null ? 0 : maxNo);
        long membership = insertId("""
                        insert into memberships (tenant_id, membership_no, order_item_id, instance_no, status, activated_at,
                               valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,
                               cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot, notes)
                        values (:t, :no, :oi, 1, 'active', :now, :now, :until, 1, 0, 0, false, false, :notes)
                        returning id""",
                Map.of("t", tenantId, "no", membershipNo, "oi", orderItem, "now", Timestamp.from(now.toInstant()),
                        "until", Timestamp.from(now.plusDays((long) DAYS_PER_SESSION * sessions).toInstant()),
                        "notes", "Gói PT FOC công ty tặng: " + reason));
        long participant = insertId("""
                        insert into membership_participants (tenant_id, membership_id, customer_id, is_bearer, valid_from)
                        values (:t, :m, :c, false, :now) returning id""",
                Map.of("t", tenantId, "m", membership, "c", customer, "now", Timestamp.from(now.toInstant())));
        insertId("insert into membership_branch_access (tenant_id, membership_id, branch_id) values (:t, :m, :b) returning id",
                Map.of("t", tenantId, "m", membership, "b", branch));
        long entitlement = insertId("""
                        insert into membership_entitlements (tenant_id, membership_id, participant_id, service_type_id,
                               usage_kind, is_unlimited, initial_units_snapshot, units_per_use)
                        values (:t, :m, :p, :st, 'pt', false, :n, 1) returning id""",
                Map.of("t", tenantId, "m", membership, "p", participant, "st", serviceType, "n", sessions));
        ledger(tenantId, entitlement, "grant", sessions, userId, "Tặng buổi PT FOC: " + reason,
                "foc:grant:" + membership);
        memberProvisioning.ensureMemberForCustomer(customer, branch);

        long grantId = insertId("""
                        insert into pt_foc_grants (tenant_id, membership_id, customer_id, branch_id, sessions, reason,
                                                   granted_by, granted_at, updated_at)
                        values (:t, :m, :c, :b, :n, :r, :u, :now, :now) returning id""",
                Map.of("t", tenantId, "m", membership, "c", customer, "b", branch, "n", sessions, "r", reason,
                        "u", userId, "now", Timestamp.from(now.toInstant())));
        auditService.log("PtFocGrant", grantId, "GRANT", null,
                Map.of("membershipId", membership, "customerId", customer, "sessions", sessions, "reason", reason),
                branch);
        return view(tenantId, grantId);
    }

    @Transactional
    public FocViews.FocGrant adjust(String id, FocViews.AdjustInput in) {
        long grantId = parseId(id, "id", "Gói FOC");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin sửa số buổi FOC.");
        ProblemException.Errors errors = new ProblemException.Errors();
        checkSessions(in.sessions(), errors);
        String reason = checkReason(in.reason(), errors);
        errors.throwIfAny("Thông tin sửa số buổi FOC chưa hợp lệ.");

        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Object[] g = row(em.createNativeQuery("""
                        select g.membership_id, g.branch_id, g.sessions, m.status, e.id
                          from pt_foc_grants g
                          join memberships m on m.id = g.membership_id
                          join membership_entitlements e on e.membership_id = m.id and e.usage_kind = 'pt'
                         where g.tenant_id = :t and g.id = :g
                         for update of g, m""")
                .setParameter("t", tenantId).setParameter("g", grantId).getResultList());
        if (g == null) throw ProblemException.notFound("Không tìm thấy gói FOC.");
        long membership = ((Number) g[0]).longValue();
        long branch = ((Number) g[1]).longValue();
        int current = ((Number) g[2]).intValue();
        long entitlement = ((Number) g[4]).longValue();
        requireGrantPermission(principal, branch);
        if (!"active".equals(g[3]) && !"exhausted".equals(g[3])) {
            throw ProblemException.conflict("Gói FOC đã kết thúc hoặc đang bảo lưu, không sửa số buổi được.");
        }

        int target = in.sessions();
        int delta = target - current;
        if (delta == 0) {
            throw ProblemException.field(400, "Số buổi không đổi.", "sessions", "Nhập số buổi khác số hiện tại.");
        }
        int available = available(tenantId, entitlement);
        if (delta < 0 && -delta > available) {
            int min = current - available;
            throw ProblemException.field(409, "Không giảm được dưới số buổi đã dùng hoặc đã đặt.", "sessions",
                    "Tối thiểu " + min + " buổi (đã dùng hoặc đã đặt lịch " + min + " buổi).");
        }

        ledger(tenantId, entitlement, "adjustment", delta, principal.getUserId(),
                "Sửa số buổi FOC " + current + " → " + target + ": " + reason,
                "foc:adjust:" + grantId + ":" + UUID.randomUUID());
        em.createNativeQuery("update pt_foc_grants set sessions = :n, updated_at = now() where tenant_id = :t and id = :g")
                .setParameter("n", target).setParameter("t", tenantId).setParameter("g", grantId).executeUpdate();
        if (delta > 0) {
            em.createNativeQuery("""
                            update memberships
                               set valid_until = valid_until + make_interval(days => :d),
                                   status = case when status = 'exhausted' then 'active' else status end,
                                   updated_at = now()
                             where tenant_id = :t and id = :m""")
                    .setParameter("d", DAYS_PER_SESSION * delta).setParameter("t", tenantId)
                    .setParameter("m", membership).executeUpdate();
        }
        auditService.log("PtFocGrant", grantId, "ADJUST_SESSIONS", Map.of("sessions", current),
                Map.of("sessions", target, "reason", reason), branch);
        return view(tenantId, grantId);
    }

    // ═══════════════════════════════ Rules ═══════════════════════════════

    private static void checkSessions(Integer sessions, ProblemException.Errors errors) {
        if (sessions == null) errors.add("sessions", "Nhập số buổi.");
        else if (sessions < 1 || sessions > MAX_SESSIONS) errors.add("sessions", "Từ 1 đến " + MAX_SESSIONS + " buổi.");
    }

    private static String checkReason(String reason, ProblemException.Errors errors) {
        String r = reason == null ? "" : reason.trim();
        if (r.isEmpty()) errors.add("reason", "Nhập lý do tặng.");
        else if (r.length() > MAX_REASON) errors.add("reason", "Tối đa " + MAX_REASON + " ký tự.");
        return r;
    }

    private void requireGrantPermission(TenantUserPrincipal principal, long branch) {
        if (!permissionEvaluator.hasPermission(principal, PERMISSION, branch)) {
            throw new ProblemException(403, "Chỉ Giám đốc hoặc quản lý cấp cao được tặng / sửa buổi FOC.", null,
                    FORBIDDEN);
        }
    }

    private void requireBranch(Long tenantId, long branch) {
        Number n = (Number) em.createNativeQuery("select count(*) from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branch).getSingleResult();
        if (n.longValue() == 0) throw ProblemException.field(400, "Không tìm thấy CLB.", "branchId", "Không tìm thấy CLB.");
    }

    /** Only members with a running package (not a FOC one) may receive FOC sessions. */
    private void requireRunningPackage(Long tenantId, long customer) {
        Number n = (Number) em.createNativeQuery("""
                        select count(*) from memberships m
                          join membership_participants p on p.membership_id = m.id
                         where m.tenant_id = :t and p.customer_id = :c
                           and m.status in ('active', 'frozen')
                           and (m.valid_until is null or m.valid_until > now())
                           and not exists (select 1 from pt_foc_grants g where g.membership_id = m.id)""")
                .setParameter("t", tenantId).setParameter("c", customer).getSingleResult();
        if (n.longValue() == 0) {
            throw ProblemException.field(409, "Chỉ tặng buổi FOC cho hội viên đang có gói còn hiệu lực.", "customerId",
                    "Khách chưa có gói đang hoạt động.");
        }
    }

    /** The PT service type this tenant's PT packages use most; else any active one coded like PT. */
    private long ptServiceType(Long tenantId) {
        Object[] r = row(em.createNativeQuery("""
                        select st.id from service_types st
                          left join membership_entitlements e on e.service_type_id = st.id and e.usage_kind = 'pt'
                         where st.tenant_id = :t and st.is_active
                         group by st.id, st.code
                        having count(e.id) > 0 or upper(st.code) like '%PT%'
                         order by count(e.id) desc, st.id limit 1""")
                .setParameter("t", tenantId).getResultList());
        if (r == null) {
            throw ProblemException.conflict("Công ty chưa có loại dịch vụ PT, chưa tặng buổi FOC được.");
        }
        return ((Number) r[0]).longValue();
    }

    /** The hidden 0đ PT product every FOC order is written on; created once per tenant. */
    private long systemProductVersion(Long tenantId) {
        em.createNativeQuery("select pg_advisory_xact_lock(:ns, cast(:t as integer))")
                .setParameter("ns", LOCK_PRODUCT).setParameter("t", tenantId).getSingleResult();
        @SuppressWarnings("unchecked")
        List<Object> found = em.createNativeQuery("""
                        select v.id from product_versions v join products p on p.id = v.product_id
                         where p.tenant_id = :t and p.code = :code order by v.version_no desc limit 1""")
                .setParameter("t", tenantId).setParameter("code", PRODUCT_CODE).getResultList();
        if (!found.isEmpty()) return ((Number) found.get(0)).longValue();
        long product = insertId("""
                        insert into products (tenant_id, code, name, product_type, revenue_category, is_active)
                        values (:t, :code, :name, 'pt_package', 'PT', false) returning id""",
                Map.of("t", tenantId, "code", PRODUCT_CODE, "name", PRODUCT_NAME));
        return insertId("""
                        insert into product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross,
                                                      tax_rate, duration_months, duration_days)
                        values (:t, :p, 1, now() - interval '1 day', 0, 0, 0, 0) returning id""",
                Map.of("t", tenantId, "p", product));
    }

    private String nextMembershipNo(Long tenantId, long max) {
        long next = max;
        while (true) {
            String candidate = "MEM-%06d".formatted(++next);
            if (!membershipRepository.existsByTenantIdAndMembershipNo(tenantId, candidate)) return candidate;
        }
    }

    // ═══════════════════════════════ Reading ═══════════════════════════════

    private int available(Long tenantId, long entitlement) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select (select coalesce(sum(u.delta_units), 0) from usage_ledger u
                                 where u.tenant_id = :t and u.entitlement_id = :e),
                               (select coalesce(sum(b.reserved_units), 0) from bookings b
                                 where b.tenant_id = :t and b.entitlement_id = :e
                                   and b.status in ('pending', 'confirmed', 'checked_in'))""")
                .setParameter("t", tenantId).setParameter("e", entitlement).getSingleResult();
        return (int) (((Number) r[0]).longValue() - ((Number) r[1]).longValue());
    }

    private FocViews.FocGrant view(Long tenantId, long grantId) {
        Object[] r = row(em.createNativeQuery("""
                        select g.id, g.membership_id, m.membership_no, g.customer_id, g.branch_id, br.name, g.sessions,
                               (select coalesce(sum(u.delta_units), 0) from usage_ledger u where u.entitlement_id = e.id),
                               (select coalesce(sum(b.reserved_units), 0) from bookings b where b.entitlement_id = e.id
                                   and b.status in ('pending', 'confirmed', 'checked_in')),
                               m.status, m.valid_until, g.reason, coalesce(emp.full_name, u.login), g.granted_at
                          from pt_foc_grants g
                          join memberships m on m.id = g.membership_id
                          join membership_entitlements e on e.membership_id = m.id and e.usage_kind = 'pt'
                          join branches br on br.id = g.branch_id
                          join users u on u.id = g.granted_by
                          left join employees emp on emp.id = u.employee_id
                         where g.tenant_id = :t and g.id = :g""")
                .setParameter("t", tenantId).setParameter("g", grantId).getResultList());
        if (r == null) throw ProblemException.notFound("Không tìm thấy gói FOC.");
        int sessions = ((Number) r[6]).intValue();
        int balance = ((Number) r[7]).intValue();
        int reserved = ((Number) r[8]).intValue();
        long branch = ((Number) r[4]).longValue();
        boolean canManage = permissionEvaluator.hasPermission(TenantContext.getCurrentPrincipal(), PERMISSION, branch);
        return new FocViews.FocGrant(String.valueOf(r[0]), String.valueOf(r[1]), (String) r[2], String.valueOf(r[3]),
                String.valueOf(branch), (String) r[5], sessions, sessions - balance, reserved, balance - reserved,
                (String) r[9], iso(r[10]), (String) r[11], (String) r[12], iso(r[13]), canManage);
    }

    // ═══════════════════════════════ Helpers ═══════════════════════════════

    private void ledger(Long tenantId, long entitlement, String type, int delta, Long userId, String reason, String key) {
        em.createNativeQuery("""
                        insert into usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, created_by, reason,
                                                  idempotency_key)
                        values (:t, :e, :type, :d, :u, :r, :k)""")
                .setParameter("t", tenantId).setParameter("e", entitlement).setParameter("type", type)
                .setParameter("d", delta).setParameter("u", userId).setParameter("r", reason).setParameter("k", key)
                .executeUpdate();
    }

    private long insertId(String sql, Map<String, Object> params) {
        var q = em.createNativeQuery(sql);
        params.forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    private static Object[] row(List<?> rows) {
        if (rows.isEmpty()) return null;
        Object first = rows.get(0);
        return first instanceof Object[] a ? a : new Object[] {first};
    }

    private static String iso(Object t) {
        if (t == null) return null;
        OffsetDateTime odt = t instanceof Timestamp ts ? ts.toInstant().atOffset(ZoneOffset.UTC)
                : t instanceof java.time.Instant i ? i.atOffset(ZoneOffset.UTC)
                : ((OffsetDateTime) t).withOffsetSameInstant(ZoneOffset.UTC);
        return odt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    private static Long idOrNull(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long parseId(String s, String field, String label) {
        Long id = idOrNull(s);
        if (id == null) throw ProblemException.field(400, label + " không hợp lệ.", field, label + " không hợp lệ.");
        return id;
    }
}
