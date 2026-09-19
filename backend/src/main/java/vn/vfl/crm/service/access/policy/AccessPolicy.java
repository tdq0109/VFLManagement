package vn.vfl.crm.service.access.policy;

/**
 * Access rules of policy <strong>P08</strong>, as configured data rather than code (BE-11).
 *
 * <p>P08 covers "multi-package selection, re-entry, open visit, debt/freeze check, usage
 * deduction" and is open. Its registered default is "deny check-in; return reason", so
 * check-in is refused until a tenant writes these rules into
 * {@code tenants.settings -> membership.access}.
 *
 * <p>Every field below is a question nobody has answered yet, and each has a different right
 * answer per club. Deducting a unit for a gym entry that was sold as unlimited, or letting a
 * member re-enter free after stepping out for lunch, are both real decisions.
 *
 * @param entitlementSelection which entitlement to draw on when a member has several usable ones
 * @param deductOnCheckIn      whether entering consumes units from the entitlement
 * @param reEntry              what happens when the member is already inside or re-enters today
 * @param debtBlocksAccess     whether outstanding debt stops entry
 */
public record AccessPolicy(
        EntitlementSelection entitlementSelection,
        boolean deductOnCheckIn,
        ReEntryRule reEntry,
        boolean debtBlocksAccess) {

    /**
     * Which package pays for the visit when more than one could.
     *
     * <p>Picking arbitrarily would spend the wrong customer's units.
     */
    public enum EntitlementSelection {
        /** The package whose validity ends soonest, so nothing expires unused. */
        EARLIEST_EXPIRY,
        /** Refuse and make the operator choose explicitly. */
        REQUIRE_EXPLICIT
    }

    /** Entering again on the same day, or while a visit is still open. */
    public enum ReEntryRule {
        /** An open visit blocks a second check-in ({@code already_inside}). */
        BLOCK_WHILE_OPEN,
        /** Close the open visit automatically and start a new one, deducting again if configured. */
        AUTO_CLOSE_PREVIOUS,
        /** Allow re-entry on the same day without a second deduction. */
        FREE_SAME_DAY
    }
}
