package vn.vfl.crm.service.hoivien.policy;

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
 * Reads the P01 rule from {@code tenants.settings}.
 *
 * <pre>{@code
 * { "member": { "manualCreation": {
 *     "configured": true,
 *     "allowed": true,
 *     "allowNewCustomer": true
 * } } }
 * }</pre>
 *
 * <p>{@code configured} must be explicitly true. A missing, partial or unparseable block reads
 * as absent, and absent means <em>refuse</em> — never "allow with defaults". That is what keeps
 * an operator half-way through entering settings from accidentally opening the door.
 *
 * <p><strong>Why a switch rather than just deleting the guard.</strong> P01 has not been
 * decided; this is an interim opening, so it has to be closable again without a code change or
 * a deploy. The same shape as {@code FreezePolicyProvider} (P04) and the other open policies,
 * so there is one way to read a policy in this codebase, not two.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MemberCreationPolicyProvider {

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Optional<MemberCreationPolicy> forTenant(Long tenantId) {
        Optional<Tenant> tenant = tenantRepository.findById(tenantId);
        if (tenant.isEmpty() || tenant.get().getSettings() == null
                || tenant.get().getSettings().isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode node = objectMapper.readTree(tenant.get().getSettings())
                    .path("member").path("manualCreation");
            if (node.isMissingNode() || !node.path("configured").asBoolean(false)) {
                return Optional.empty();
            }
            return Optional.of(new MemberCreationPolicy(
                    node.path("allowed").asBoolean(false),
                    // Defaults to false: creating the customer too is the riskier half, so it
                    // has to be asked for explicitly.
                    node.path("allowNewCustomer").asBoolean(false)));
        } catch (Exception e) {
            log.warn("Tenant {} member.manualCreation settings unreadable; P01 treated as unconfigured",
                    tenantId);
            return Optional.empty();
        }
    }
}
