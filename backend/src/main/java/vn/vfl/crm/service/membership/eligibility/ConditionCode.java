package vn.vfl.crm.service.membership.eligibility;

/**
 * Machine-readable eligibility condition codes (BE-06).
 *
 * <p>Stable identifiers: the FE and the other backend tickets branch on these, never on the
 * Vietnamese {@code detail} text.
 */
public final class ConditionCode {

    private ConditionCode() {}

    // ── Activation ──────────────────────────────────────────────────
    /** Package is in a state that can be activated at all. */
    public static final String PACKAGE_STATUS = "PACKAGE_STATUS";
    /** Verified receipts allocated to this order item reach the sold ratio. */
    public static final String PAYMENT_RATIO = "PAYMENT_RATIO";
    /** A signed contract exists for the order. */
    public static final String CONTRACT_SIGNED = "CONTRACT_SIGNED";
    /** A zero-price package needs the approved free-activation path, not activate. */
    public static final String FREE_APPROVAL = "FREE_APPROVAL";
    /** The requested start date is allowed by policy. */
    public static final String START_DATE = "START_DATE";
    /** Plan duration is usable (not null/zero), so validUntil can be computed. */
    public static final String DURATION_DEFINED = "DURATION_DEFINED";

    // ── Shared ──────────────────────────────────────────────────────
    /** The member profile is not blocked/archived. */
    public static final String MEMBER_ACTIVE = "MEMBER_ACTIVE";
    /** Outstanding debt does not block the action. */
    public static final String NO_DEBT_BLOCK = "NO_DEBT_BLOCK";

    // ── Usage (access / booking) ────────────────────────────────────
    /** Package is active. */
    public static final String PACKAGE_ACTIVE = "PACKAGE_ACTIVE";
    /** now is inside [validFrom, validUntil). */
    public static final String WITHIN_VALIDITY = "WITHIN_VALIDITY";
    /** The person is a current participant of this package. */
    public static final String PARTICIPANT_VALID = "PARTICIPANT_VALID";
    /** The package grants access at the branch being used. */
    public static final String BRANCH_ALLOWED = "BRANCH_ALLOWED";
    /** No approved freeze covers this moment. */
    public static final String NOT_FROZEN = "NOT_FROZEN";
    /** Units remain, or the entitlement is unlimited. */
    public static final String QUOTA_AVAILABLE = "QUOTA_AVAILABLE";

    /** Reported when the deciding policy has not been configured yet. */
    public static final String POLICY_NOT_CONFIGURED = "POLICY_NOT_CONFIGURED";
}
