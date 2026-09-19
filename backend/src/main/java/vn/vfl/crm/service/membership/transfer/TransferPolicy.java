package vn.vfl.crm.service.membership.transfer;

/**
 * Transfer rules, as configured data rather than code (BE-10B).
 *
 * <p>Policy <strong>P05</strong> covers "extension/renew/upgrade/transfer/cancel: financial
 * formulas" and is open; its registered default is "request submission accepted; apply
 * blocked". So the mechanics below are implemented and tested, and applying is refused until a
 * tenant writes these rules into {@code tenants.settings -> membership.transfer}.
 *
 * @param requireRecipientAtSameBranch the receiving customer must already be related to a branch
 *                                     the package grants access at
 * @param futureBookingHandling        what happens to bookings the outgoing participant holds
 *                                     inside the remaining validity
 * @param feeApplies                   whether a transfer fee is charged. When true the apply is
 *                                     refused, because charging needs a formula P05 has not
 *                                     supplied and this ticket must not invent one.
 */
public record TransferPolicy(
        boolean requireRecipientAtSameBranch,
        FutureBookingHandling futureBookingHandling,
        boolean feeApplies) {

    /**
     * Bookings the outgoing participant already holds.
     *
     * <p>There is no booking service in this codebase yet, so only the two options that need
     * no booking engine are offered. Reassigning a booking to the new participant would mean
     * moving a held unit between entitlements, which is booking logic and is deliberately not
     * invented here.
     */
    public enum FutureBookingHandling {
        /** Refuse the transfer while the outgoing participant still holds future bookings. */
        BLOCK_TRANSFER,
        /** Transfer anyway and leave the bookings with the outgoing participant. */
        LEAVE_WITH_OUTGOING
    }
}
