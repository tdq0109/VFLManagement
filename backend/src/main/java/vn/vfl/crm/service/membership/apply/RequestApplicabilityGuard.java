package vn.vfl.crm.service.membership.apply;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StaleVersionException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.SqlHelperRepository;

import java.time.OffsetDateTime;

/**
 * Locks the request and the package and asserts that applying is legitimate (BE-10A).
 *
 * <h2>Who owns this check: SQL or Java</h2>
 * The design SQL defines {@code crm_assert_request_applicable(request_id)}, which does exactly
 * this: takes {@code FOR UPDATE} on both rows and raises unless the request is {@code approved},
 * its {@code effective_at} has passed, and the membership's {@code updated_at} still equals the
 * request's {@code expected_membership_updated_at}.
 *
 * <p>That function lives in SECTION B of {@code CRM_Phase_1_v2_migration.sql}, which has never
 * been applied — Flyway is not wired (see docs/handoffs/BE-03.md § 1.1) — so at runtime it does
 * not exist. This guard therefore probes for it once and:
 * <ul>
 *   <li><strong>present</strong> → delegates. SQL owns the locking and the assertions.</li>
 *   <li><strong>absent</strong> → performs the identical checks in Java, with the same
 *       pessimistic locks.</li>
 * </ul>
 *
 * <p>Either way the work happens <strong>once</strong>. Both paths only assert and lock; neither
 * mutates, neither extends validity and neither writes an event — so adopting the SQL layer
 * later cannot produce a double application. The mutation is always Java's
 * ({@link ChangeRequestApplyHandler}); the lead/order win for a free activation is always
 * SQL's ({@code crm_record_free_activation_win}). Nothing is owned by both.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RequestApplicabilityGuard {

    static final String SQL_ASSERT_FUNCTION = "crm_assert_request_applicable";

    private final SqlHelperRepository sqlHelperRepository;
    private final MembershipChangeRequestRepository changeRequestRepository;
    private final MembershipRepository membershipRepository;

    /**
     * Take the row lock on the request only.
     *
     * <p>The dispatcher calls this first so it can recognise a request another transaction has
     * just applied and replay it, rather than letting the assertion below reject it as "not
     * approved" — which is technically true but tells the caller nothing useful. Re-locking
     * inside {@link #lockAndAssert} afterwards is a no-op within the same transaction.
     */
    public MembershipChangeRequest lockRequest(Long tenantId, Long requestId) {
        return changeRequestRepository.lockByTenantIdAndId(tenantId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ChangeRequest", requestId));
    }

    /**
     * Lock and validate. Returns the locked pair for the dispatcher to hand to the handler.
     *
     * @param at the instant this application is being made at
     */
    public Locked lockAndAssert(Long tenantId, Long requestId, OffsetDateTime at) {
        if (sqlHelperRepository.functionExists(SQL_ASSERT_FUNCTION)) {
            // SQL owns it: the function takes both locks and raises on any violation.
            log.debug("Delegating applicability assertion for request {} to {}",
                    requestId, SQL_ASSERT_FUNCTION);
            sqlHelperRepository.assertRequestApplicable(requestId);
            return loadLocked(tenantId, requestId);
        }
        return assertInJava(tenantId, requestId, at);
    }

    /**
     * The Java equivalent of {@code crm_assert_request_applicable}, kept deliberately
     * line-for-line comparable with it so the two cannot drift into disagreeing.
     */
    private Locked assertInJava(Long tenantId, Long requestId, OffsetDateTime at) {
        MembershipChangeRequest request = changeRequestRepository
                .lockByTenantIdAndId(tenantId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ChangeRequest", requestId));

        if (!"approved".equals(request.getStatus())) {
            // An approval is the only thing that authorizes applying; 'requested' is not.
            throw new StateConflictException("CHANGE_REQUEST_NOT_APPROVED",
                    "Chỉ áp dụng yêu cầu đã duyệt. Trạng thái hiện tại: " + request.getStatus());
        }
        if (request.getEffectiveAt() != null && request.getEffectiveAt().isAfter(at)) {
            throw new PolicyViolationException("NOT_YET_EFFECTIVE",
                    "Chưa tới thời điểm hiệu lực của yêu cầu (" + request.getEffectiveAt() + ")");
        }

        Membership membership = membershipRepository
                .lockByTenantIdAndId(tenantId, request.getMembership().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Membership", request.getMembership().getId()));

        // "An approval is not a guarantee that the package is unchanged" — if the package moved
        // after the request was raised, the decision was made about a different thing.
        OffsetDateTime expected = request.getExpectedMembershipUpdatedAt();
        OffsetDateTime actual = membership.getUpdatedAt();
        if (expected == null || actual == null || !actual.isEqual(expected)) {
            throw new StaleVersionException(actual, expected);
        }

        return new Locked(request, membership);
    }

    private Locked loadLocked(Long tenantId, Long requestId) {
        MembershipChangeRequest request = changeRequestRepository
                .lockByTenantIdAndId(tenantId, requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ChangeRequest", requestId));
        Membership membership = membershipRepository
                .lockByTenantIdAndId(tenantId, request.getMembership().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Membership", request.getMembership().getId()));
        return new Locked(request, membership);
    }

    /** The request and package, both row-locked for the rest of the transaction. */
    public record Locked(MembershipChangeRequest request, Membership membership) {}
}
