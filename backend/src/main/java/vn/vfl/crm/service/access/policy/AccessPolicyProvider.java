package vn.vfl.crm.service.access.policy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.TenantRepository;

import java.util.Optional;

/**
 * Reads the P08 access rules from {@code tenants.settings -> membership.access} (BE-11).
 *
 * <pre>{@code
 * { "membership": { "access": {
 *     "configured": true,
 *     "entitlementSelection": "EARLIEST_EXPIRY",
 *     "deductOnCheckIn": false,
 *     "reEntry": "BLOCK_WHILE_OPEN",
 *     "debtBlocksAccess": false
 * } } }
 * }</pre>
 *
 * <p>Empty means deny, never "let them in with defaults".
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AccessPolicyProvider {

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Optional<AccessPolicy> forTenant(Long tenantId) {
        Optional<Tenant> tenant = tenantRepository.findById(tenantId);
        if (tenant.isEmpty() || tenant.get().getSettings() == null
                || tenant.get().getSettings().isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode node = objectMapper.readTree(tenant.get().getSettings())
                    .path("membership").path("access");
            if (node.isMissingNode() || !node.path("configured").asBoolean(false)) {
                return Optional.empty();
            }
            AccessPolicy.EntitlementSelection selection;
            AccessPolicy.ReEntryRule reEntry;
            try {
                selection = AccessPolicy.EntitlementSelection.valueOf(
                        node.path("entitlementSelection").asText(""));
                reEntry = AccessPolicy.ReEntryRule.valueOf(node.path("reEntry").asText(""));
            } catch (IllegalArgumentException e) {
                log.warn("Tenant {} access settings have an unknown selection/re-entry rule; "
                        + "treating P08 as unconfigured", tenantId);
                return Optional.empty();
            }
            return Optional.of(new AccessPolicy(
                    selection,
                    node.path("deductOnCheckIn").asBoolean(false),
                    reEntry,
                    node.path("debtBlocksAccess").asBoolean(false)));
        } catch (Exception e) {
            log.warn("Tenant {} access settings unreadable; treating P08 as unconfigured", tenantId);
            return Optional.empty();
        }
    }
}
