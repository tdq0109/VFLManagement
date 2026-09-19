package vn.vfl.crm.service.access.policy;

/**
 * Why a scan was refused (BE-11).
 *
 * <p>Stable codes for the reception screen: it branches on these, never on the Vietnamese
 * text. The vocabulary follows the {@code access_attempts} note in the schema —
 * "expired, debt, wrong_branch, frozen, exhausted, invalid_token, already_inside" — extended
 * with the cases the shared eligibility evaluator can also report.
 */
public final class AccessReasonCode {

    private AccessReasonCode() {}

    /** No token matches the scanned value. */
    public static final String INVALID_TOKEN = "INVALID_TOKEN";
    /** The token was revoked, e.g. after a transfer (BE-10B). */
    public static final String TOKEN_REVOKED = "TOKEN_REVOKED";
    public static final String TOKEN_EXPIRED = "TOKEN_EXPIRED";

    /** The package is not active. */
    public static final String MEMBERSHIP_NOT_ACTIVE = "MEMBERSHIP_NOT_ACTIVE";
    /** Before validFrom. */
    public static final String NOT_YET_VALID = "NOT_YET_VALID";
    /** At or after validUntil — the interval is half-open. */
    public static final String EXPIRED = "EXPIRED";
    /** An approved freeze covers this moment. */
    public static final String FROZEN = "FROZEN";
    /** The package grants no access at this club. */
    public static final String WRONG_BRANCH = "WRONG_BRANCH";
    /** The person is not a current participant. */
    public static final String PARTICIPANT_INVALID = "PARTICIPANT_INVALID";
    /** The member profile is blocked or archived. */
    public static final String MEMBER_BLOCKED = "MEMBER_BLOCKED";
    /** No units left. */
    public static final String EXHAUSTED = "EXHAUSTED";
    /** Outstanding debt blocks entry, where policy says it does. */
    public static final String DEBT = "DEBT";
    /** A visit is already open and policy blocks a second one. */
    public static final String ALREADY_INSIDE = "ALREADY_INSIDE";
    /** Several packages could pay and policy requires the operator to choose. */
    public static final String MULTIPLE_PACKAGES = "MULTIPLE_PACKAGES";
    /** No usable entitlement at all. */
    public static final String NO_ENTITLEMENT = "NO_ENTITLEMENT";
    /** P08 is not configured for this tenant. */
    public static final String POLICY_NOT_CONFIGURED = "POLICY_NOT_CONFIGURED";
}
