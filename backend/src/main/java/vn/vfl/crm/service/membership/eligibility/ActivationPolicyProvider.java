package vn.vfl.crm.service.membership.eligibility;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.TenantRepository;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Reads the P02 activation rules from {@code tenants.settings}.
 *
 * <p>Expected shape:
 * <pre>{@code
 * {
 *   "membership": {
 *     "activation": {
 *       "configured": true,
 *       "minPaymentRatio": 0.5,          // omit to use the package's sold snapshot
 *       "contractRequired": true,
 *       "debtBlocksActivation": true,
 *       "startDateRule": "ACTIVATION_TIME"
 *     }
 *   }
 * }
 * }</pre>
 *
 * <p>{@code configured} must be explicitly true. A half-filled block is treated as absent:
 * an operator part-way through entering the rules must not accidentally open activation.
 *
 * <p>Returns {@link Optional#empty()} when the tenant has not configured P02, which every
 * caller must treat as "refuse", never as "allow with defaults".
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ActivationPolicyProvider {

    private static final String SETTINGS_ROOT = "membership";
    private static final String SETTINGS_NODE = "activation";

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Optional<ActivationPolicy> forTenant(Long tenantId) {
        Optional<Tenant> tenant = tenantRepository.findById(tenantId);
        if (tenant.isEmpty()) {
            return Optional.empty();
        }
        String settings = tenant.get().getSettings();
        if (settings == null || settings.isBlank()) {
            return Optional.empty();
        }

        try {
            JsonNode node = objectMapper.readTree(settings)
                    .path(SETTINGS_ROOT).path(SETTINGS_NODE);
            if (node.isMissingNode() || !node.path("configured").asBoolean(false)) {
                return Optional.empty();
            }

            BigDecimal minPaymentRatio = node.hasNonNull("minPaymentRatio")
                    ? node.get("minPaymentRatio").decimalValue()
                    : null;

            ActivationPolicy.StartDateRule startDateRule;
            try {
                startDateRule = ActivationPolicy.StartDateRule.valueOf(
                        node.path("startDateRule").asText(
                                ActivationPolicy.StartDateRule.ACTIVATION_TIME.name()));
            } catch (IllegalArgumentException e) {
                log.warn("Tenant {} has an unknown startDateRule; treating P02 as unconfigured",
                        tenantId);
                return Optional.empty();
            }

            return Optional.of(new ActivationPolicy(
                    minPaymentRatio,
                    node.path("contractRequired").asBoolean(false),
                    node.path("debtBlocksActivation").asBoolean(false),
                    startDateRule,
                    node.path("autoStartDays").isInt() && node.path("autoStartDays").asInt() > 0
                            ? node.path("autoStartDays").asInt() : null));
        } catch (Exception e) {
            // Unreadable settings must not be read as "no restrictions".
            log.warn("Tenant {} activation settings could not be parsed; treating P02 as unconfigured",
                    tenantId);
            return Optional.empty();
        }
    }
}
