package vn.vfl.crm.service.membership.eligibility;

import java.math.BigDecimal;

/**
 * The activation rules of policy <strong>P02</strong>, as configured data rather than code.
 *
 * <p>P02 is open, so this project does not hardcode an answer. The rules live in
 * {@code tenants.settings -> membership.activation} and are read by
 * {@link ActivationPolicyProvider}. Until the project owner approves P02 and writes them,
 * the provider returns nothing and activation is refused — which is P02's registered default
 * ("deny activation; return NOT_READY with reasons").
 *
 * <p>Shaping it this way means the activation logic is real, tested and complete today; the
 * only thing missing is the decision, and supplying it is a configuration change rather than
 * a code change.
 *
 * @param minPaymentRatio     minimum collected/total ratio, e.g. 0.5. When null the package's
 *                            own {@code activation_payment_ratio_snapshot} is used — the ratio
 *                            as sold, never a newer product value.
 * @param contractRequired    a signed contract must exist for the order
 * @param debtBlocksActivation overdue debt blocks activation
 * @param startDateRule       which day the validity window opens on
 * @param autoStartDays       bug log row 16: with no start date the package starts this many
 *                            days after the contract is signed, and a start date further out
 *                            needs a director's approval. {@code null} = rule off.
 */
public record ActivationPolicy(
        BigDecimal minPaymentRatio,
        boolean contractRequired,
        boolean debtBlocksActivation,
        StartDateRule startDateRule,
        Integer autoStartDays) {

    /** Existing callers that predate {@code autoStartDays}: rule off. */
    public ActivationPolicy(BigDecimal minPaymentRatio, boolean contractRequired,
                            boolean debtBlocksActivation, StartDateRule startDateRule) {
        this(minPaymentRatio, contractRequired, debtBlocksActivation, startDateRule, null);
    }

    /**
     * Whether a start date chosen at sale (or by the caller) is honoured. The start date rule
     * ({@code autoStartDays}) is built on dates in the future, so it implies {@code REQUESTED_DATE}.
     */
    public boolean acceptsRequestedDate() {
        return startDateRule == StartDateRule.REQUESTED_DATE || autoStartDays != null;
    }

    /** Where {@code validFrom} comes from. */
    public enum StartDateRule {
        /** The moment of activation. */
        ACTIVATION_TIME,
        /** A start date supplied by the caller, which may be in the future. */
        REQUESTED_DATE
    }
}
