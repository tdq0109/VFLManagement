package vn.vfl.crm.dto.hr;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * "Của tôi" — the signed-in employee's own leave and attendance (HR SRS v1.1, S-08, UC-NS-08 / UC-NS-10).
 * Matches {@code frontend/src/features/my-hr/api.ts}. Dates yyyy-MM-dd, instants ISO UTC.
 */
public final class MeViews {

    private MeViews() {}

    /** Annual leave of the current year and comp-day balance. */
    public record LeaveBalance(int annualDays, double used, double remaining, int compDays) {}

    /**
     * One of my leave requests.
     *
     * @param type   weekly_off | annual_paid | personal_paid | unpaid | sick_bhxh
     * @param status requested | approved | rejected | cancelled
     * @param dayPart full | morning | afternoon; a half day counts 0.5 in {@code days}
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LeaveItem(String id, String type, String from, String to, double days, String dayPart,
                            boolean paid, String status, String reason, String decidedBy, String decidedAt,
                            String decisionNote, boolean canCancel) {}

    public record MyLeave(LeaveBalance balance, List<LeaveItem> items) {}

    /**
     * My attendance on one day: the session folded from every punch source, the day's shift and the punches.
     *
     * @param approvalStatus pending | approved | rejected (no session → omitted)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MyAttendanceDay(String date, OffsetDateTime shiftStartAt, OffsetDateTime shiftEndAt,
                                  String sessionId, OffsetDateTime clockInAt, OffsetDateTime clockOutAt,
                                  Integer lateMinutes, Integer earlyLeaveMinutes, String approvalStatus,
                                  List<AttendanceViews.Punch> punches) {}
}
