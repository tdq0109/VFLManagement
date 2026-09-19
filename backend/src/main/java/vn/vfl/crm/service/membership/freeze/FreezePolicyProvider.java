package vn.vfl.crm.service.membership.freeze;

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
 * Reads the P04 freeze rules from {@code tenants.settings}.
 *
 * <pre>{@code
 * { "membership": { "freeze": {
 *     "configured": true,
 *     "dayCountRule": "CALENDAR_DAYS",
 *     "extendsValidity": true,
 *     "maxDaysOverride": null,
 *     "maxCountOverride": null,
 *     "allowFutureWindow": true,
 *     "reversalOnCancel": false
 * } } }
 * }</pre>
 *
 * <p>{@code configured} must be explicitly true; a partial or unparseable block reads as
 * absent, so an operator half-way through entering the rules cannot accidentally open
 * approval. Empty means "refuse to approve", never "approve with defaults".
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class FreezePolicyProvider {

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Optional<FreezePolicy> forTenant(Long tenantId) {
        Optional<Tenant> tenant = tenantRepository.findById(tenantId);
        if (tenant.isEmpty() || tenant.get().getSettings() == null
                || tenant.get().getSettings().isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode node = objectMapper.readTree(tenant.get().getSettings())
                    .path("membership").path("freeze");
            if (node.isMissingNode() || !node.path("configured").asBoolean(false)) {
                return Optional.empty();
            }
            FreezePolicy.DayCountRule rule;
            try {
                rule = FreezePolicy.DayCountRule.valueOf(node.path("dayCountRule").asText(""));
            } catch (IllegalArgumentException e) {
                // No day-count rule means no defensible way to measure the freeze.
                log.warn("Tenant {} freeze settings have no valid dayCountRule; P04 treated as unconfigured",
                        tenantId);
                return Optional.empty();
            }
            return Optional.of(new FreezePolicy(
                    rule,
                    node.path("extendsValidity").asBoolean(false),
                    node.hasNonNull("maxDaysOverride") ? node.get("maxDaysOverride").asInt() : null,
                    node.hasNonNull("maxCountOverride") ? node.get("maxCountOverride").asInt() : null,
                    node.path("allowFutureWindow").asBoolean(true),
                    node.path("reversalOnCancel").asBoolean(false)));
        } catch (Exception e) {
            log.warn("Tenant {} freeze settings unreadable; P04 treated as unconfigured", tenantId);
            return Optional.empty();
        }
    }
}
