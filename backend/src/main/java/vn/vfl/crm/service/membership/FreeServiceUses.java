package vn.vfl.crm.service.membership;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.repository.TenantRepository;

import java.util.List;

/**
 * Free uses of the transfer / upgrade / freeze services per package (decision of 15/12/2026).
 *
 * <ul>
 *   <li>Allowance: the product's own number ({@code products.free_*_uses}), else the company setting
 *       {@code settings.membership.freeServiceUses.<kind>}, else {@value #DEFAULT_USES}. Only membership and PT
 *       packages have one; anything else pays.</li>
 *   <li>Used: earlier requests of that service on the package that were not rejected or cancelled. A package
 *       born from an upgrade continues the one it replaced, so the count follows the upgrade chain — otherwise
 *       every upgrade would be the first one.</li>
 *   <li>Free while used &lt; allowance. "Earlier" = lower id, so two requests made side by side do not each
 *       count the other.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FreeServiceUses {

    public static final String TRANSFER = "transfer";
    public static final String UPGRADE = "upgrade";
    public static final String FREEZE = "freeze";
    public static final int DEFAULT_USES = 1;
    public static final int MAX_USES = 99;

    /** Company setting: free uses of each service per package. */
    public record CompanyUses(int transfer, int upgrade, int freeze) {
        public static final CompanyUses DEFAULT = new CompanyUses(DEFAULT_USES, DEFAULT_USES, DEFAULT_USES);

        public int of(String kind) {
            return switch (kind) {
                case TRANSFER -> transfer;
                case UPGRADE -> upgrade;
                case FREEZE -> freeze;
                default -> 0;
            };
        }
    }

    @PersistenceContext
    private EntityManager em;

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public CompanyUses company(Long tenantId) {
        String s = tenantId == null ? null : tenantRepository.findById(tenantId).map(t -> t.getSettings()).orElse(null);
        if (s == null || s.isBlank()) return CompanyUses.DEFAULT;
        try {
            JsonNode f = objectMapper.readTree(s).path("membership").path("freeServiceUses");
            return new CompanyUses(uses(f, TRANSFER), uses(f, UPGRADE), uses(f, FREEZE));
        } catch (Exception e) {
            log.warn("Tenant {}: settings unreadable, free service uses fall back to {}", tenantId, DEFAULT_USES);
            return CompanyUses.DEFAULT;
        }
    }

    private static int uses(JsonNode f, String kind) {
        JsonNode v = f.path(kind);
        return v.isInt() && v.asInt() >= 0 && v.asInt() <= MAX_USES ? v.asInt() : DEFAULT_USES;
    }

    /** Free uses of {@code kind} the package is entitled to. */
    @Transactional(readOnly = true)
    public int allowance(Long tenantId, Long membershipId, String kind) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select p.product_type, p.free_transfer_uses, p.free_upgrade_uses, p.free_freeze_uses
                          from memberships m
                          join order_items i on i.id = m.order_item_id
                          join product_versions v on v.id = i.product_version_id
                          join products p on p.id = v.product_id
                         where m.tenant_id = :t and m.id = :m""")
                .setParameter("t", tenantId).setParameter("m", membershipId).getResultList();
        if (rows.isEmpty()) return 0;
        Object[] r = rows.get(0);
        if (!"membership".equals(r[0]) && !"pt_package".equals(r[0])) return 0;
        Object own = switch (kind) {
            case TRANSFER -> r[1];
            case UPGRADE -> r[2];
            case FREEZE -> r[3];
            default -> 0;
        };
        return own != null ? ((Number) own).intValue() : company(tenantId).of(kind);
    }

    /** Uses of {@code kind} on the package and its upgrade predecessors with an id below {@code beforeId}. */
    @Transactional(readOnly = true)
    public int used(Long tenantId, Long membershipId, String kind, Long beforeId) {
        String chain = """
                with recursive chain(id) as (
                    select cast(:m as bigint)
                    union
                    select c.membership_id
                      from chain
                      join memberships n on n.id = chain.id
                      join membership_changes c on c.related_order_item_id = n.order_item_id
                                               and c.change_type = 'upgrade' and c.tenant_id = :t
                )
                """;
        String count = FREEZE.equals(kind)
                ? "select count(*) from membership_freezes f where f.tenant_id = :t"
                  + " and f.membership_id in (select id from chain) and f.status not in ('rejected', 'cancelled')"
                  + " and f.id < :b"
                : "select count(*) from membership_change_requests r where r.tenant_id = :t"
                  + " and r.membership_id in (select id from chain) and r.request_type = :k"
                  + " and r.status not in ('rejected', 'cancelled') and r.id < :b";
        var q = em.createNativeQuery(chain + count)
                .setParameter("t", tenantId).setParameter("m", membershipId)
                .setParameter("b", beforeId == null ? Long.MAX_VALUE : beforeId);
        if (!FREEZE.equals(kind)) q.setParameter("k", kind);
        return ((Number) q.getSingleResult()).intValue();
    }

    /** Whether this use of {@code kind} (request / freeze {@code beforeId}; null = the next one) is free. */
    @Transactional(readOnly = true)
    public boolean isFree(Long tenantId, Long membershipId, String kind, Long beforeId) {
        int allowance = allowance(tenantId, membershipId, kind);
        return allowance > 0 && used(tenantId, membershipId, kind, beforeId) < allowance;
    }
}
