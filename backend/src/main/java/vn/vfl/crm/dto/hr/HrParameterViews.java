package vn.vfl.crm.dto.hr;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * HR parameters with effective dates (HR SRS v1.1, UC-NS-05; table hr_parameters from V66). Matches
 * {@code frontend/src/features/hr-settings/api.ts}. Numbers only for now; dates yyyy-MM-dd.
 */
public final class HrParameterViews {

    private HrParameterViews() {}

    /**
     * One parameter as it applies today at the requested scope.
     *
     * @param value      value in force today (club row first, then company row, then the SRS default)
     * @param source     where {@code value} comes from: club | company | default
     * @param validFrom  start date of the row in force (empty for the default)
     * @param next       a row that starts after today, if any
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Parameter(String key, String group, String unit, double min, double max, double defaultValue,
                            double value, String source, String validFrom, Version next) {}

    public record Version(double value, String validFrom) {}

    /** @param canEdit the caller may save new versions at this scope (HR_SETTINGS) */
    public record ParameterList(String locationId, List<Parameter> items, boolean canEdit) {}

    /** New version of one parameter. {@code locationId} empty = company-wide; {@code validFrom} empty = today. */
    public record NewVersion(String key, Double value, String validFrom, String locationId) {}
}
