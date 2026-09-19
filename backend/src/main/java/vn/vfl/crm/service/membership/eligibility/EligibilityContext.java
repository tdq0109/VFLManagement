package vn.vfl.crm.service.membership.eligibility;

/**
 * What the caller is about to do. One shared evaluator, different question per context
 * (BE-06) — activation, walking through the gate and booking a session do not ask the
 * same thing of a package.
 */
public enum EligibilityContext {

    /** Turning a pending package into an active one. */
    ACTIVATION,

    /** Entering a club right now (HV11 check-in). */
    ACCESS,

    /** Reserving a session (class or PT). */
    BOOKING
}
