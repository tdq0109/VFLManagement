package vn.vfl.crm.dto.membership;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

import java.util.List;
import java.util.Map;

/**
 * Read-only eligibility result — contract schema {@code EligibilityResponse} (BE-06).
 *
 * <p>No side effects: asking whether a package can be activated never activates it, never
 * writes a ledger row and never extends validity.
 *
 * <p>{@code conditions[].detail} is written for a human and is masked: amounts appear only
 * for a caller holding finance-read permission. Branch on {@code code}, never on the text.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EligibilityResponse {

    private boolean eligible;

    private List<Condition> conditions;

    /**
     * What this caller may do with this package right now, per
     * membership-decisions.md § 11. Computed from permissions AND state, so the FE shows or
     * hides buttons without recomputing business rules. The backend rechecks on every command
     * regardless of what this said.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Map<String, ActionAvailability> allowedActions;

    @Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class Condition {
        private String code;
        private boolean met;
        private String detail;

        /**
         * [BE-06, additive] True when this condition could not be evaluated because the
         * deciding policy is not configured yet — distinct from "evaluated and not met".
         * Without it the FE cannot tell "customer still owes money" from "nobody has decided
         * the threshold".
         */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private Boolean policyBlocked;
    }

    @Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class ActionAvailability {
        private boolean allowed;
        /** Required when {@code allowed} is false. */
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private String reason;
    }
}
