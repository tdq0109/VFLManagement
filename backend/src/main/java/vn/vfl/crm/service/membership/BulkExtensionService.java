package vn.vfl.crm.service.membership;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.membership.BulkExtensionViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Bulk extension (bug log #40): the admin adds N days to every running package of the chosen clubs, e.g. for a
 * holiday or while a club is closed for repairs.
 *
 * <ul>
 *   <li>Running = active and not yet past its end date, or frozen. Pending, expired, cancelled, transferred
 *       packages are left alone.</li>
 *   <li>Club = the club that sold the package (the order's branch), as everywhere else in membership.</li>
 *   <li>Each package gets an {@code extension} row in {@code membership_changes}; reverting the order writes a
 *       {@code correction} row taking the same number of days back off packages that are still running.</li>
 *   <li>Unlike a single extension request (PT only, bug log #39) this covers membership and PT packages.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class BulkExtensionService {

    static final int MAX_DAYS = 366;
    static final int MAX_REASON = 500;
    private static final Map<String, List<String>> KINDS = Map.of(
            "membership", List.of("membership"),
            "pt_package", List.of("pt_package"),
            "all", List.of("membership", "pt_package"));

    @PersistenceContext
    private EntityManager em;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public BulkExtensionViews.Preview preview(BulkExtensionViews.Input in) {
        Order o = validate(in, false);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select p.product_type, count(*) from memberships m
                        """ + MATCH + " group by p.product_type")
                .setParameter("t", o.tenantId).setParameter("kinds", o.kindsArray())
                .setParameter("branches", o.branchesArray())
                .getResultList();
        long mbs = 0, pt = 0;
        for (Object[] r : rows) {
            long n = ((Number) r[1]).longValue();
            if ("pt_package".equals(r[0])) pt += n; else mbs += n;
        }
        return new BulkExtensionViews.Preview(mbs, pt, mbs + pt);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public BulkExtensionViews.BulkExtension run(BulkExtensionViews.Input in) {
        Order o = validate(in, true);
        Long userId = TenantContext.getCurrentUserId();
        @SuppressWarnings("unchecked")
        List<Object> ids = em.createNativeQuery("select m.id from memberships m " + MATCH + " for update of m")
                .setParameter("t", o.tenantId).setParameter("kinds", o.kindsArray())
                .setParameter("branches", o.branchesArray())
                .getResultList();
        if (ids.isEmpty()) {
            throw new ProblemException(409, "Không có gói nào đang hoạt động hoặc bảo lưu khớp điều kiện.",
                    Map.of("packageKind", List.of("Không có gói nào khớp điều kiện.")), "BULK_EXTENSION_EMPTY");
        }
        String idArray = ids.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        long bulkId = ((Number) em.createNativeQuery("""
                        insert into bulk_extensions (tenant_id, package_kind, branch_ids, days, reason, affected_count,
                                                     applied_by, applied_at)
                        values (:t, :kind, nullif(cast(:branches as bigint[]), '{}'), :d, :reason, :n, :u, :now) returning id""")
                .setParameter("t", o.tenantId).setParameter("kind", o.kind).setParameter("branches", o.branchesArray())
                .setParameter("d", o.days).setParameter("reason", o.reason).setParameter("n", ids.size())
                .setParameter("u", userId).setParameter("now", now)
                .getSingleResult()).longValue();

        em.createNativeQuery("""
                        insert into bulk_extension_items (tenant_id, bulk_extension_id, membership_id, old_valid_until,
                                                          new_valid_until)
                        select m.tenant_id, :b, m.id, m.valid_until, m.valid_until + make_interval(days => :d)
                          from memberships m where m.tenant_id = :t and m.id = any(cast(:ids as bigint[]))""")
                .setParameter("t", o.tenantId).setParameter("b", bulkId).setParameter("d", o.days)
                .setParameter("ids", idArray).executeUpdate();
        em.createNativeQuery("""
                        insert into membership_changes (tenant_id, membership_id, change_type, old_valid_until,
                               new_valid_until, bonus_days, bonus_months, reason, approved_by, applied_at,
                               idempotency_key)
                        select i.tenant_id, i.membership_id, 'extension', i.old_valid_until, i.new_valid_until, :d, 0,
                               :reason, :u, :now, 'bulk-ext:' || i.bulk_extension_id || ':' || i.membership_id
                          from bulk_extension_items i where i.tenant_id = :t and i.bulk_extension_id = :b""")
                .setParameter("t", o.tenantId).setParameter("b", bulkId).setParameter("d", o.days)
                .setParameter("reason", "Gia hạn hàng loạt #" + bulkId + ": " + o.reason)
                .setParameter("u", userId).setParameter("now", now).executeUpdate();
        // updated_at moves too, so a pending request priced on the old end date must be reviewed again.
        em.createNativeQuery("""
                        update memberships m set valid_until = i.new_valid_until, updated_at = now()
                          from bulk_extension_items i
                         where i.tenant_id = :t and i.bulk_extension_id = :b
                           and m.tenant_id = i.tenant_id and m.id = i.membership_id""")
                .setParameter("t", o.tenantId).setParameter("b", bulkId).executeUpdate();

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("packageKind", o.kind);
        after.put("branchIds", o.branchIds);
        after.put("days", o.days);
        after.put("reason", o.reason);
        after.put("affectedCount", ids.size());
        auditService.log("BulkExtension", bulkId, "BULK_EXTEND", null, after);
        return get(o.tenantId, bulkId);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public BulkExtensionViews.BulkExtension revert(String id, BulkExtensionViews.RevertInput in) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long userId = TenantContext.getCurrentUserId();
        long bulkId = parseId(id);
        String reason = in == null || in.reason() == null ? "" : in.reason().trim();
        if (reason.isEmpty() || reason.length() > MAX_REASON) {
            throw field("reason", reason.isEmpty() ? "Nhập lý do huỷ lệnh." : "Lý do tối đa " + MAX_REASON + " ký tự.");
        }
        @SuppressWarnings("unchecked")
        List<Object[]> found = em.createNativeQuery(
                        "select status, days from bulk_extensions where tenant_id = :t and id = :b for update")
                .setParameter("t", tenantId).setParameter("b", bulkId).getResultList();
        if (found.isEmpty()) throw ProblemException.notFound("Không tìm thấy lệnh gia hạn hàng loạt.");
        if (!"applied".equals(found.getFirst()[0])) {
            throw new ProblemException(409, "Lệnh này đã được huỷ trước đó.", null, "BULK_EXTENSION_REVERTED");
        }
        int days = ((Number) found.getFirst()[1]).intValue();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // Only packages still running give the days back; an expired or cancelled one has nothing left to shorten.
        @SuppressWarnings("unchecked")
        List<Object> still = em.createNativeQuery("""
                        select m.id from bulk_extension_items i
                          join memberships m on m.tenant_id = i.tenant_id and m.id = i.membership_id
                         where i.tenant_id = :t and i.bulk_extension_id = :b and m.status in ('active', 'frozen')
                           and m.valid_until is not null
                         for update of m""")
                .setParameter("t", tenantId).setParameter("b", bulkId).getResultList();
        if (!still.isEmpty()) {
            String idArray = still.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
            em.createNativeQuery("""
                            insert into membership_changes (tenant_id, membership_id, change_type, old_valid_until,
                                   new_valid_until, bonus_days, bonus_months, reason, approved_by, applied_at,
                                   idempotency_key)
                            select m.tenant_id, m.id, 'correction', m.valid_until,
                                   m.valid_until - make_interval(days => :d), 0, 0, :reason, :u, :now,
                                   'bulk-ext-undo:' || :b || ':' || m.id
                              from memberships m where m.tenant_id = :t and m.id = any(cast(:ids as bigint[]))""")
                    .setParameter("t", tenantId).setParameter("b", bulkId).setParameter("d", days)
                    .setParameter("reason", "Huỷ gia hạn hàng loạt #" + bulkId + ": " + reason)
                    .setParameter("u", userId).setParameter("now", now).setParameter("ids", idArray)
                    .executeUpdate();
            em.createNativeQuery("""
                            update memberships set valid_until = valid_until - make_interval(days => :d),
                                   updated_at = now()
                             where tenant_id = :t and id = any(cast(:ids as bigint[]))""")
                    .setParameter("t", tenantId).setParameter("d", days).setParameter("ids", idArray)
                    .executeUpdate();
        }
        em.createNativeQuery("""
                        update bulk_extensions set status = 'reverted', reverted_by = :u, reverted_at = :now,
                               revert_reason = :reason, reverted_count = :n
                         where tenant_id = :t and id = :b""")
                .setParameter("t", tenantId).setParameter("b", bulkId).setParameter("u", userId)
                .setParameter("now", now).setParameter("reason", reason).setParameter("n", still.size())
                .executeUpdate();
        auditService.log("BulkExtension", bulkId, "BULK_EXTEND_REVERT", Map.of("status", "applied"),
                Map.of("status", "reverted", "reason", reason, "revertedCount", still.size()));
        return get(tenantId, bulkId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public Paged<BulkExtensionViews.BulkExtension> list(Integer page, Integer pageSize) {
        Long tenantId = TenantContext.getCurrentTenantId();
        int p = Paged.trang(page);
        int size = Paged.co(pageSize);
        long total = ((Number) em.createNativeQuery("select count(*) from bulk_extensions where tenant_id = :t")
                .setParameter("t", tenantId).getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(SELECT + " where b.tenant_id = :t order by b.applied_at desc, b.id desc"
                        + " limit :lim offset :off")
                .setParameter("t", tenantId).setParameter("lim", size).setParameter("off", Paged.boQua(p, size))
                .getResultList();
        return Paged.of(rows.stream().map(BulkExtensionService::view).toList(), p, size, total);
    }

    /* ─────────── helpers ─────────── */

    /** Packages the order covers: running, of the chosen product types, sold by the chosen clubs. */
    private static final String MATCH = """
             join order_items oi on oi.tenant_id = m.tenant_id and oi.id = m.order_item_id
             join orders o on o.tenant_id = m.tenant_id and o.id = oi.order_id
             join product_versions pv on pv.tenant_id = m.tenant_id and pv.id = oi.product_version_id
             join products p on p.tenant_id = m.tenant_id and p.id = pv.product_id
            where m.tenant_id = :t and m.valid_until is not null
              and (m.status = 'frozen' or (m.status = 'active' and m.valid_until > now()))
              and p.product_type = any(cast(:kinds as text[]))
              and (cardinality(cast(:branches as bigint[])) = 0 or o.branch_id = any(cast(:branches as bigint[])))
            """;

    private static final String SELECT = """
            select b.id, b.package_kind, cast(b.branch_ids as text),
                   (select string_agg(br.name, '|' order by br.name) from branches br
                     where br.tenant_id = b.tenant_id and br.id = any(b.branch_ids)),
                   b.days, b.reason, b.status, b.affected_count,
                   (select coalesce(e.full_name, u.login) from users u
                      left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                     where u.id = b.applied_by),
                   b.applied_at,
                   (select coalesce(e.full_name, u.login) from users u
                      left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                     where u.id = b.reverted_by),
                   b.reverted_at, b.revert_reason, b.reverted_count
              from bulk_extensions b""";

    private BulkExtensionViews.BulkExtension get(Long tenantId, long bulkId) {
        Object[] r = (Object[]) em.createNativeQuery(SELECT + " where b.tenant_id = :t and b.id = :b")
                .setParameter("t", tenantId).setParameter("b", bulkId).getSingleResult();
        return view(r);
    }

    private static BulkExtensionViews.BulkExtension view(Object[] r) {
        String ids = (String) r[2];
        List<String> branchIds = ids == null ? List.of()
                : Arrays.stream(ids.replaceAll("[{}]", "").split(",")).filter(s -> !s.isBlank()).toList();
        List<String> names = r[3] == null ? List.of() : List.of(((String) r[3]).split("\\|"));
        return new BulkExtensionViews.BulkExtension(String.valueOf(r[0]), (String) r[1], branchIds, names,
                ((Number) r[4]).intValue(), (String) r[5], (String) r[6], ((Number) r[7]).intValue(),
                (String) r[8], iso(r[9]), (String) r[10], iso(r[11]), (String) r[12],
                r[13] == null ? null : ((Number) r[13]).intValue());
    }

    private Order validate(BulkExtensionViews.Input in, boolean forRun) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin lệnh gia hạn.");
        String kind = in.packageKind() == null ? "" : in.packageKind().trim();
        if (!KINDS.containsKey(kind)) throw field("packageKind", "Chọn loại gói.");
        Integer days = in.days();
        if (days == null || days < 1 || days > MAX_DAYS) throw field("days", "Số ngày từ 1 đến " + MAX_DAYS + ".");
        String reason = in.reason() == null ? "" : in.reason().trim();
        if (forRun && reason.isEmpty()) throw field("reason", "Nhập lý do gia hạn (vd. nghỉ Tết, CLB sửa chữa).");
        if (reason.length() > MAX_REASON) throw field("reason", "Lý do tối đa " + MAX_REASON + " ký tự.");

        Set<Long> branches = new LinkedHashSet<>();
        for (String b : in.branchIds() == null ? List.<String>of() : in.branchIds()) {
            try {
                branches.add(Long.parseLong(b.trim()));
            } catch (RuntimeException e) {
                throw field("branchIds", "CLB không hợp lệ.");
            }
        }
        if (!branches.isEmpty()) {
            long known = ((Number) em.createNativeQuery(
                            "select count(*) from branches where tenant_id = :t and id = any(cast(:ids as bigint[]))")
                    .setParameter("t", tenantId)
                    .setParameter("ids", branches.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}")))
                    .getSingleResult()).longValue();
            if (known != branches.size()) throw field("branchIds", "Có CLB không tồn tại.");
        }
        return new Order(tenantId, kind, List.copyOf(branches), days, reason);
    }

    private record Order(Long tenantId, String kind, List<Long> branchIds, int days, String reason) {
        String kindsArray() {
            return KINDS.get(kind).stream().collect(Collectors.joining(",", "{", "}"));
        }

        /** Postgres array literal; empty = every club. */
        String branchesArray() {
            return branchIds.stream().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
        }
    }

    private static long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (RuntimeException e) {
            throw ProblemException.notFound("Không tìm thấy lệnh gia hạn hàng loạt.");
        }
    }

    private static ProblemException field(String name, String message) {
        return new ProblemException(400, message, Map.of(name, List.of(message)));
    }

    private static String iso(Object o) {
        if (o == null) return null;
        Instant i = switch (o) {
            case Instant v -> v;
            case OffsetDateTime v -> v.toInstant();
            case Timestamp v -> v.toInstant();
            default -> throw new IllegalStateException("Unexpected time type: " + o.getClass());
        };
        return i.toString();
    }
}
