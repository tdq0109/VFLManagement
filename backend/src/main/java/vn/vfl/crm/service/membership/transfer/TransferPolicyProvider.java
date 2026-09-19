package vn.vfl.crm.service.membership.transfer;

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
 * Reads the transfer rules from {@code tenants.settings -> membership.transfer} (BE-10B).
 *
 * <pre>{@code
 * { "membership": { "transfer": {
 *     "configured": true,
 *     "requireRecipientAtSameBranch": false,
 *     "futureBookingHandling": "BLOCK_TRANSFER",
 *     "feeApplies": false
 * } } }
 * }</pre>
 *
 * <p>Empty means refuse, never "transfer with defaults".
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TransferPolicyProvider {

    private final TenantRepository tenantRepository;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public Optional<TransferPolicy> forTenant(Long tenantId) {
        Optional<Tenant> tenant = tenantRepository.findById(tenantId);
        if (tenant.isEmpty() || tenant.get().getSettings() == null
                || tenant.get().getSettings().isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode node = objectMapper.readTree(tenant.get().getSettings())
                    .path("membership").path("transfer");
            if (node.isMissingNode() || !node.path("configured").asBoolean(false)) {
                return Optional.empty();
            }
            TransferPolicy.FutureBookingHandling handling;
            try {
                handling = TransferPolicy.FutureBookingHandling.valueOf(
                        node.path("futureBookingHandling").asText(""));
            } catch (IllegalArgumentException e) {
                // No stated rule for existing bookings means no safe way to proceed.
                log.warn("Tenant {} transfer settings have no valid futureBookingHandling; "
                        + "treating transfer policy as unconfigured", tenantId);
                return Optional.empty();
            }
            return Optional.of(new TransferPolicy(
                    node.path("requireRecipientAtSameBranch").asBoolean(false),
                    handling,
                    node.path("feeApplies").asBoolean(false)));
        } catch (Exception e) {
            log.warn("Tenant {} transfer settings unreadable; treating as unconfigured", tenantId);
            return Optional.empty();
        }
    }
}
