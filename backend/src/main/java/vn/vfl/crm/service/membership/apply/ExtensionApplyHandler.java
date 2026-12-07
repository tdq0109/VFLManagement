package vn.vfl.crm.service.membership.apply;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.MembershipChangeRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.UserRepository;

import java.time.OffsetDateTime;

/**
 * Applies an {@code extension} (BE-10A): moves the package's {@code valid_until} out to the
 * approved date.
 *
 * <h2>Extension is not renewal</h2>
 * This lengthens the <strong>existing</strong> package. It never creates a second membership,
 * never touches {@code previous_membership_id} and never creates an order — those belong to
 * renewal (BE-10D), which is a new sale with its own money. Conflating the two would give a
 * customer a new cycle without anyone selling it.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ExtensionApplyHandler implements ChangeRequestApplyHandler {

    private final MembershipRepository membershipRepository;
    private final MembershipChangeRepository membershipChangeRepository;
    private final UserRepository userRepository;

    @Override
    public String requestType() {
        return "extension";
    }

    @Override
    public ApplyResult apply(ApplyContext context) {
        MembershipChangeRequest request = context.request();
        Membership membership = context.membership();

        OffsetDateTime proposed = request.getProposedValidUntil();
        if (proposed == null) {
            // ck_membership_change_requests_8 requires it, but a request created before that
            // constraint existed would still be here.
            throw new PolicyViolationException("EXTENSION_NO_TARGET_DATE",
                    "Yêu cầu gia hạn không có ngày hết hạn mới");
        }

        OffsetDateTime current = membership.getValidUntil();
        if (current == null) {
            throw new StateConflictException("MEMBERSHIP_NO_VALIDITY",
                    "Gói chưa được kích hoạt nên chưa có hạn để gia hạn");
        }
        if (!proposed.isAfter(current)) {
            // Shortening a package is a different act with different consequences; it is not
            // an extension and must not arrive through this path.
            throw new PolicyViolationException("EXTENSION_NOT_FORWARD",
                    "Ngày gia hạn (" + proposed + ") phải sau hạn hiện tại (" + current + ")");
        }

        // Gói đã hết hạn (được nhận yêu cầu trong khoảng cho phép): hạn mới phải còn ở tương lai.
        boolean hetHan = "expired".equals(membership.getStatus()) || !current.isAfter(context.appliedAt());
        if (hetHan && !proposed.isAfter(context.appliedAt())) {
            throw new PolicyViolationException("EXTENSION_NOT_FORWARD",
                    "Ngày gia hạn (" + proposed + ") đã qua; huỷ yêu cầu và gửi lại");
        }

        Tenant tenant = new Tenant();
        tenant.setId(context.tenantId());

        // The change row is the source record of the new date. The dispatcher links it to the
        // request; nothing else writes validity for this request.
        MembershipChange change = membershipChangeRepository.save(MembershipChange.builder()
                .tenant(tenant)
                .membership(membership)
                .changeType("extension")
                .relatedOrderItem(request.getRelatedOrderItem())
                .oldValidUntil(current)
                .newValidUntil(proposed)
                .bonusDays(0)
                .bonusMonths(0)
                .reason(request.getReason())
                .approvedBy(userRepository.getReferenceById(
                        request.getDecidedBy() != null
                                ? request.getDecidedBy().getId()
                                : context.principal().getUserId()))
                .appliedAt(context.appliedAt())
                // The client's key from the request, so a retried apply collides on
                // (tenant_id, idempotency_key) rather than writing a second change.
                .idempotencyKey(request.getIdempotencyKey())
                .build());

        membership.setValidUntil(proposed);
        if ("expired".equals(membership.getStatus())) {
            membership.setStatus("active");
        }
        membershipRepository.save(membership);

        log.debug("Extension applied to membership {}: {} -> {}",
                membership.getId(), current, proposed);
        return ApplyResult.of(change);
    }
}
