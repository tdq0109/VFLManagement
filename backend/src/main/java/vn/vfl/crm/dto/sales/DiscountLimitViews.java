package vn.vfl.crm.dto.sales;

import java.math.BigDecimal;

/** Company discount limits (rule of 03/12/2026). Rates are ratios 0..1 of the list-price total. */
public final class DiscountLimitViews {

    private DiscountLimitViews() {
    }

    /**
     * @param selfApplyRate total discount anyone applies without approval
     * @param ceilingRate   hard ceiling of the total discount, even with approval
     * @param canEdit       whether the caller may change the limits
     */
    public record DiscountLimits(BigDecimal selfApplyRate, BigDecimal ceilingRate, boolean canEdit) {
    }

    public record DiscountLimitsInput(BigDecimal selfApplyRate, BigDecimal ceilingRate) {
    }
}
