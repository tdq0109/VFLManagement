package vn.vfl.crm.service.membership.renewal;

/**
 * Renewal rules, as configured data rather than code (BE-10D).
 *
 * <p>Read from {@code tenants.settings -> membership.renewal}. Absent means refuse: when the
 * club has not said when a new cycle starts or whether cycles may overlap, guessing would
 * either give the member free days or take paid days away.
 *
 * @param startRule       when the new cycle begins
 * @param allowOverlap    whether a new cycle may be created while the source is still valid
 * @param openWindowDays  how long before the source expires a renewal may be started;
 *                        null means no restriction
 */
public record RenewalPolicy(
        StartRule startRule,
        boolean allowOverlap,
        Integer openWindowDays) {

    /** Where the renewed cycle's {@code validFrom} comes from. */
    public enum StartRule {
        /**
         * The day after the source package ends. The member keeps every day they paid for and
         * the two cycles do not overlap.
         */
        AFTER_SOURCE_ENDS,
        /** Whenever the new package is activated, even if the source is still running. */
        ON_ACTIVATION
    }
}
