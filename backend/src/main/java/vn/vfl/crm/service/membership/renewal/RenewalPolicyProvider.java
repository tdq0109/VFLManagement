package vn.vfl.crm.service.membership.renewal;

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
 * Reads the renewal rules from {@code tenants.settings -> membership.renewal} (BE-10D).
 *
 * <pre>{@code
 * { "membership": { "renewal": {
 *     "configured": true,
 *     "startRule": "AFTER_SOURCE_ENDS",
 *     "allowOverlap": false,
 *     "openWindowDays": 60
 * } } }
 * }</pre>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RenewalPolicyProvider {

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Optional<RenewalPolicy> forTenant(Long tenantId) {
        Optional<Tenant> tenant = tenantRepository.findById(tenantId);
        if (tenant.isEmpty() || tenant.get().getSettings() == null
                || tenant.get().getSettings().isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode node = objectMapper.readTree(tenant.get().getSettings())
                    .path("membership").path("renewal");
            if (node.isMissingNode() || !node.path("configured").asBoolean(false)) {
                return Optional.empty();
            }
            RenewalPolicy.StartRule rule;
            try {
                rule = RenewalPolicy.StartRule.valueOf(node.path("startRule").asText(""));
            } catch (IllegalArgumentException e) {
                log.warn("Tenant {} renewal settings have no valid startRule; treating as unconfigured",
                        tenantId);
                return Optional.empty();
            }
            return Optional.of(new RenewalPolicy(
                    rule,
                    node.path("allowOverlap").asBoolean(false),
                    node.hasNonNull("openWindowDays") ? node.get("openWindowDays").asInt() : null));
        } catch (Exception e) {
            log.warn("Tenant {} renewal settings unreadable; treating as unconfigured", tenantId);
            return Optional.empty();
        }
    }
}
