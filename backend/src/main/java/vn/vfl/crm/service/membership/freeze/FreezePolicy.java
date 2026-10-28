package vn.vfl.crm.service.membership.freeze;

/**
 * The freeze rules of policy <strong>P04</strong>, as configured data rather than code.
 *
 * <p>P04 is open — max days/count, how a day is counted, whether validity is compensated, fees
 * and what happens to bookings in the window are all undecided. Its registered default is
 * "freeze submission accepted; approve/apply blocked", so submitting works without this and
 * approving does not.
 *
 * <p>Read from {@code tenants.settings -> membership.freeze} by {@link FreezePolicyProvider}.
 *
 * @param dayCountRule        how the length of a freeze window is measured
 * @param extendsValidity     whether an approved freeze compensates the package's validity
 * @param maxDaysOverride     max days per freeze; null means use the package's sold snapshot
 * @param maxCountOverride    max freezes per package; null means use the sold snapshot
 * @param allowFutureWindow   whether a freeze may start in the future
 * @param reversalOnCancel    whether cancelling an APPROVED freeze reverses its compensation
 */
public record FreezePolicy(
        DayCountRule dayCountRule,
        boolean extendsValidity,
        Integer maxDaysOverride,
        Integer maxCountOverride,
        boolean allowFutureWindow,
        boolean reversalOnCancel) {

    /**
     * How many days a freeze window is worth.
     *
     * <p>This is exactly the decision the pre-BE-08 code made silently by calling
     * {@code Duration.between(from, to).toDays()}, which truncates (a 47-hour freeze counted
     * as 1 day) and ignores the club's timezone. The two readings differ for real customers,
     * so the choice belongs to P04, not to the code.
     */
    public enum DayCountRule {
        /** Whole 24-hour blocks between the two instants; a partial block is dropped. */
        TWENTY_FOUR_HOUR_BLOCKS,
        /** Calendar days touched by the window, in the branch timezone. */
        CALENDAR_DAYS
    }
}
