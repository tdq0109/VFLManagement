package vn.vfl.crm.dto.hr;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Positions and pay terms of one employee (HR SRS v1.1, UC-NS-03 / UC-NS-04). Matches
 * {@code frontend/src/features/hr-profile/api.ts}. Ids are strings, dates yyyy-MM-dd, money in whole VND,
 * null fields are omitted.
 */
public final class EmployeeHrViews {

    private EmployeeHrViews() {}

    /* ═══════════════ Positions (UC-NS-03) ═══════════════ */

    /**
     * One position of the employee at a club.
     *
     * @param rank    PT / class teacher rank: junior | senior | master
     * @param primary the primary position: leave requests go to its manager (BR-NS-02)
     * @param active  valid today (valid_to empty or not before today)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Position(String id, String jobRoleId, String jobRoleCode, String jobRoleName, String locationId,
                           String locationName, String rank, String managerId, String managerCode,
                           String managerName, boolean primary, String validFrom, String validTo, boolean active) {}

    /** @param canEdit the caller may add, change and end positions of this employee */
    public record PositionList(List<Position> items, boolean canEdit) {}

    /** New position. {@code validFrom} empty = today; {@code primary} null = only when the employee has none. */
    public record NewPosition(String jobRoleId, String locationId, String rank, String managerId, String validFrom,
                              Boolean primary) {}

    /** Change rank / direct manager / primary flag of an existing position. */
    public record PositionChange(String rank, String managerId, Boolean primary) {}

    /** End a position: last day it applies. Empty = yesterday. */
    public record PositionEnd(String validTo) {}

    /** A person who can be picked as direct manager. */
    public record ManagerCandidate(String id, String code, String fullName) {}

    /* ═══════════════ Pay terms (UC-NS-04) ═══════════════ */

    /**
     * One pay term, effective from {@code validFrom} to {@code validUntil} (open = current).
     *
     * @param employmentType official | probation | part_time | collaborator
     * @param payBasis       monthly = fixed salary (Lương cứng); daily = per-workday pay (Lương theo công). Both
     *                       are paid by workdays (BR-NS-04)
     * @param baseAmount     monthly salary (monthly) or pay for one workday (daily)
     * @param ptRateMode     fixed (PT rate per session) | percent (share of the session value)
     * @param ptSessionPercent share of the session value, 0..1
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PayTerm(String id, String validFrom, String validUntil, String employmentType, String payBasis,
                          Long baseAmount, Long insuranceBase, Double standardDays, String ptRateMode,
                          Long ptSessionRate, Double ptSessionPercent, Long classRate, boolean current) {}

    /** @param canEdit the caller may add pay terms for this employee */
    public record PayTermList(List<PayTerm> items, boolean canEdit) {}

    /** New pay term; the previous one ends the day before {@code validFrom}. Same date as the latest = correct it. */
    public record NewPayTerm(String validFrom, String employmentType, String payBasis, Long baseAmount,
                             Long insuranceBase, Double standardDays, String ptRateMode, Long ptSessionRate,
                             Double ptSessionPercent, Long classRate) {}
}
