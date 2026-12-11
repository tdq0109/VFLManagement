package vn.vfl.crm.dto.worklog;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;
import java.util.List;

/** Request / response shapes of the "my work log" and "my daily plan" endpoints. Contract: features/work-log/api.ts. */
public final class WorkLogViews {

    private WorkLogViews() {}

    /** status: none (nothing saved yet) | draft | submitted. hoursWorked comes from today's attendance, never typed. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record WorkLogDay(String date, String template, Double hoursWorked, String status, String workDone,
                             String supportNeeded, OffsetDateTime submittedAt) {}

    public record WorkLogInput(String date, String workDone, String supportNeeded) {}

    public record SubmitInput(String date) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskItem(String id, String content, String dueDate, boolean done, boolean overdue) {}

    /** Open tasks due today or earlier (overdue ones carry over), plus the log status of today. */
    public record DailyPlan(String date, String template, String workLogStatus, int overdueCount,
                            int doneToday, List<TaskItem> tasks) {}

    public record TaskInput(String content, String dueDate) {}

    public record TaskDoneInput(boolean done) {}

    /**
     * One row of the manager's view: who has submitted the log of the day, what it says, and who is behind on
     * tasks. A draft is shown too, so the manager sees work in progress before the end of the shift.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TeamRow(String employeeId, String fullName, String template, String status,
                          OffsetDateTime submittedAt, int overdueCount, String workDone, String supportNeeded) {}

    public record TeamDay(String date, String branchId, int submitted, List<TeamRow> rows) {}

    public record RemindInput(String branchId, String employeeId, String date) {}

    /** pushQueued = a push message was queued (push is on and the employee has a device that allowed it). */
    public record RemindResult(OffsetDateTime remindedAt, boolean pushQueued) {}
}
