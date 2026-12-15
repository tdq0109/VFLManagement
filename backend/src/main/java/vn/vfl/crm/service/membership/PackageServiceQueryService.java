package vn.vfl.crm.service.membership;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.PackageServiceViews;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Read side of Bán hàng › Đơn phí dịch vụ for package services (15/12/2026): the transfers, upgrades and
 * freezes of every package in the clubs the caller may request changes for, newest first, and a package search
 * to start a new one. Writing goes through the existing endpoints (change requests, freezes), which keep their
 * rules and permissions.
 */
@Service
@RequiredArgsConstructor
public class PackageServiceQueryService {

    public static final Set<String> KINDS = Set.of("transfer", "upgrade", "freeze");

    @PersistenceContext
    private EntityManager em;

    private final ChangeRequestService changeRequests;
    private final MembershipFreezeService freezes;

    /**
     * @param kind    transfer / upgrade / freeze; empty = all three
     * @param pending true = only what still needs someone: awaiting approval, approved but not applied, or a
     *                freeze not over yet
     */
    @Transactional(readOnly = true)
    public PackageServiceViews.Paged<PackageServiceViews.Row> list(String locationId, String kind, boolean pending,
                                                                   int page, int pageSize) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        int size = Math.max(1, Math.min(100, pageSize <= 0 ? 20 : pageSize));
        int p = Math.max(1, page);
        Map<String, Object> params = new HashMap<>();
        params.put("t", tenantId);
        String where = scope(principal, locationId, params);
        if (kind != null && !kind.isBlank()) {
            if (!KINDS.contains(kind)) throw new ProblemException(400, "Loại dịch vụ không hợp lệ.");
            where += " and x.kind = :kind";
            params.put("kind", kind);
        }
        if (pending) where += " and x.is_open";

        String rows = """
                select r.request_type as kind, r.id, r.membership_id, r.status, r.requested_at as created_at,
                       o.branch_id, r.status in ('requested', 'approved') as is_open
                  from membership_change_requests r
                  join memberships m on m.id = r.membership_id
                  join order_items i on i.id = m.order_item_id
                  join orders o on o.id = i.order_id
                 where r.tenant_id = :t and r.request_type in ('transfer', 'upgrade')
                union all
                select 'freeze', f.id, f.membership_id, f.status, f.created_at, o.branch_id,
                       f.status = 'requested' or (f.status = 'approved' and f.ends_at > now())
                  from membership_freezes f
                  join memberships m on m.id = f.membership_id
                  join order_items i on i.id = m.order_item_id
                  join orders o on o.id = i.order_id
                 where f.tenant_id = :t
                """;
        var count = em.createNativeQuery("select count(*) from (" + rows + ") x where true" + where);
        params.forEach(count::setParameter);
        long total = ((Number) count.getSingleResult()).longValue();

        var q = em.createNativeQuery("""
                        select x.kind, x.id, x.membership_id, x.status, x.created_at, m.membership_no, pr.name,
                               k.full_name, k.phone
                          from (%s) x
                          join memberships m on m.id = x.membership_id
                          join order_items i on i.id = m.order_item_id
                          join product_versions v on v.id = i.product_version_id
                          join products pr on pr.id = v.product_id
                          join orders o on o.id = i.order_id
                          left join customers k on k.id = o.customer_id
                         where true %s
                         order by x.created_at desc, x.id desc
                         limit :lim offset :off""".formatted(rows, where))
                .setParameter("lim", size).setParameter("off", (p - 1) * size);
        params.forEach(q::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> found = q.getResultList();

        List<PackageServiceViews.Row> items = new ArrayList<>();
        for (Object[] r : found) {
            String k = (String) r[0];
            Long id = ((Number) r[1]).longValue();
            boolean freeze = "freeze".equals(k);
            items.add(new PackageServiceViews.Row(k, String.valueOf(id), String.valueOf(r[2]), (String) r[5],
                    (String) r[6], (String) r[7], (String) r[8], (String) r[3], time(r[4]),
                    freeze ? null : changeRequests.getById(id), freeze ? freezes.getById(id) : null));
        }
        return new PackageServiceViews.Paged<>(items, p, size, total, (int) ((total + size - 1) / size));
    }

    /** Running membership / PT packages whose customer name, phone or package number matches. */
    @Transactional(readOnly = true)
    public List<PackageServiceViews.PackageOption> packages(String search, String locationId) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        String s = search == null ? "" : search.trim();
        if (s.length() < 2) return List.of();
        Map<String, Object> params = new HashMap<>();
        params.put("t", principal.getActiveTenantId());
        String where = scope(principal, locationId, params).replace("x.branch_id", "o.branch_id");
        String digits = s.replaceAll("\\D", "");
        params.put("q", "%" + s.toLowerCase() + "%");
        params.put("d", digits.length() >= 3 ? "%" + digits + "%" : "-");
        var q = em.createNativeQuery("""
                        select m.id, m.membership_no, pr.name, pr.product_type, m.status, m.valid_until,
                               k.full_name, k.phone, o.branch_id, b.name
                          from memberships m
                          join order_items i on i.id = m.order_item_id
                          join orders o on o.id = i.order_id
                          join branches b on b.id = o.branch_id
                          join product_versions v on v.id = i.product_version_id
                          join products pr on pr.id = v.product_id
                          left join customers k on k.id = o.customer_id
                         where m.tenant_id = :t and m.status in ('active', 'frozen', 'pending')
                           and pr.product_type in ('membership', 'pt_package')
                           and (lower(k.full_name) like :q or lower(m.membership_no) like :q
                                or regexp_replace(coalesce(k.phone, ''), '\\D', '', 'g') like :d
                                or exists (select 1 from membership_participants mp
                                             join customers c on c.id = mp.customer_id
                                            where mp.membership_id = m.id
                                              and (mp.valid_until is null or mp.valid_until > now())
                                              and (lower(c.full_name) like :q
                                                   or regexp_replace(coalesce(c.phone, ''), '\\D', '', 'g') like :d)))
                           %s
                         order by m.valid_until desc nulls last, m.id desc
                         limit 20""".formatted(where));
        params.forEach(q::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        return rows.stream().map(r -> new PackageServiceViews.PackageOption(String.valueOf(r[0]), (String) r[1],
                (String) r[2], (String) r[3], (String) r[4], time(r[5]), (String) r[6], (String) r[7],
                String.valueOf(r[8]), (String) r[9])).toList();
    }

    /**
     * Clubs filter: the chosen club (the caller must hold the request permission there), else every club the
     * caller holds it for. Returns an SQL fragment on {@code x.branch_id}.
     */
    private String scope(TenantUserPrincipal principal, String locationId, Map<String, Object> params) {
        Optional<Set<Long>> granted = changeRequests.grantedBranches(principal, ChangeRequestService.PERM_REQUEST);
        if (locationId != null && !locationId.isBlank()) {
            Long branch;
            try {
                branch = Long.valueOf(locationId.trim());
            } catch (NumberFormatException e) {
                throw new ProblemException(400, "CLB không hợp lệ.");
            }
            if (granted.isPresent() && !granted.get().contains(branch)) {
                throw new InsufficientScopeException(ChangeRequestService.PERM_REQUEST, branch);
            }
            params.put("b", List.of(branch));
            return " and x.branch_id in (:b)";
        }
        if (granted.isEmpty()) return "";
        if (granted.get().isEmpty()) throw new InsufficientScopeException(ChangeRequestService.PERM_REQUEST, null);
        params.put("b", List.copyOf(granted.get()));
        return " and x.branch_id in (:b)";
    }

    private static OffsetDateTime time(Object v) {
        if (v == null) return null;
        if (v instanceof OffsetDateTime o) return o;
        if (v instanceof java.time.Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (v instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        return null;
    }
}
