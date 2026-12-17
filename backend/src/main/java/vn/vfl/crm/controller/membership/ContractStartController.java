package vn.vfl.crm.controller.membership;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.service.membership.ContractStartService;
import vn.vfl.crm.service.membership.MembershipActivationService;

/**
 * Contract start date rule (bug log row 16/17, V91).
 *
 * <ul>
 *   <li>GET  /api/v1/contract-start/approvals — lines whose start date waits for a director
 *       ({@code CONTRACT_START_APPROVE})</li>
 *   <li>POST /api/v1/contract-start/approvals/{orderItemId}/approve — keep the far start date</li>
 *   <li>POST /api/v1/contract-start/approvals/{orderItemId}/reject — drop it (note required);
 *       the package falls back to the automatic start</li>
 *   <li>POST /api/v1/contract-start/early-activation/{membershipId} — start a waiting package
 *       today ({@code MEMBERSHIP_EARLY_ACTIVATE})</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/contract-start")
@RequiredArgsConstructor
public class ContractStartController {

    private final ContractStartService service;
    private final MembershipActivationService activationService;

    public record EarlyActivation(String membershipId, String status, String validFrom, String validUntil) {}

    @GetMapping("/approvals")
    public ContractStartService.Paged<ContractStartService.PendingItem> pending(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize) {
        return service.pending(page, pageSize);
    }

    @PostMapping("/approvals/{orderItemId}/approve")
    public ContractStartService.DecisionResult approve(@PathVariable Long orderItemId,
                                                       @RequestBody(required = false) ContractStartService.Decision body) {
        return service.approve(orderItemId, body);
    }

    @PostMapping("/approvals/{orderItemId}/reject")
    public ContractStartService.DecisionResult reject(@PathVariable Long orderItemId,
                                                      @RequestBody(required = false) ContractStartService.Decision body) {
        return service.reject(orderItemId, body);
    }

    @PostMapping("/early-activation/{membershipId}")
    public EarlyActivation activateEarly(@PathVariable Long membershipId) {
        MembershipResponse m = activationService.activateEarly(membershipId);
        return new EarlyActivation(m.getId(), m.getStatus(),
                m.getValidFrom() == null ? null : m.getValidFrom().toInstant().toString(),
                m.getValidUntil() == null ? null : m.getValidUntil().toInstant().toString());
    }
}
