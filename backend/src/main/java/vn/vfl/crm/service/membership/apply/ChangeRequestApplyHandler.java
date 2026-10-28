package vn.vfl.crm.service.membership.apply;

/**
 * Applies one type of membership change request (BE-10A).
 *
 * <p>This is the extension point BE-10B (transfer), BE-10C (upgrade, cancellation) and BE-10D
 * (renewal) plug into: add a {@code @Component} implementing this interface and the dispatcher
 * picks it up. Nothing else needs to change.
 *
 * <h2>Contract for implementors</h2>
 * <ul>
 *   <li>Run inside the dispatcher's transaction. Never open your own, never commit.</li>
 *   <li>Do <strong>not</strong> re-check approval, effective time, version or permission —
 *       the dispatcher did, under lock. Re-checking invites the two layers to disagree.</li>
 *   <li>Do <strong>not</strong> set the request's status or {@code applied_at}. The dispatcher
 *       owns the single transition to {@code applied}.</li>
 *   <li>Return the {@code membership_changes} row you wrote. It is the audit source, and the
 *       dispatcher links it to the request.</li>
 *   <li>Use {@link ApplyContext#appliedAt()} for every timestamp so the whole application
 *       shares one instant.</li>
 *   <li>Throw to abort. The whole application rolls back together — no half-applied change.</li>
 * </ul>
 */
public interface ChangeRequestApplyHandler {

    /** The {@code request_type} this handler owns, e.g. {@code "extension"}. */
    String requestType();

    /**
     * Validate anything type-specific and perform the mutation.
     *
     * @throws vn.vfl.crm.exception.PolicyViolationException when an approved rule forbids it
     *         or the deciding policy is not configured
     */
    ApplyResult apply(ApplyContext context);
}
