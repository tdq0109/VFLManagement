package vn.vfl.crm.controller.worklog;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.worklog.WorkLogViews;
import vn.vfl.crm.service.worklog.WorkLogService;

/**
 * Daily work log and daily plan. Contract: {@code frontend/src/features/work-log/api.ts}.
 *
 * <ul>
 *   <li>GET /me/work-log?date= — my log of a day (default today), with hours worked from attendance.</li>
 *   <li>PUT /me/work-log — save my log (keeps it submitted if it already was).</li>
 *   <li>POST /me/work-log/submit — submit the log of a day.</li>
 *   <li>GET /me/daily-plan — today's open tasks, overdue ones carried over.</li>
 *   <li>POST /me/daily-plan/tasks — add a task; PATCH /me/daily-plan/tasks/{id} — mark done or open.</li>
 *   <li>GET /work-log/team?branchId=&amp;date= — who submitted, who is behind (HR_VIEW, club scope).</li>
 *   <li>POST /work-log/team/remind — remind one employee to submit (in-app + push; once an hour).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1")
public class WorkLogController {

    private final WorkLogService service;

    public WorkLogController(WorkLogService service) {
        this.service = service;
    }

    @GetMapping("/me/work-log")
    public WorkLogViews.WorkLogDay myLog(@RequestParam(required = false) String date) {
        return service.myLog(date);
    }

    @PutMapping("/me/work-log")
    public WorkLogViews.WorkLogDay saveLog(@RequestBody WorkLogViews.WorkLogInput in) {
        return service.saveLog(in);
    }

    @PostMapping("/me/work-log/submit")
    public WorkLogViews.WorkLogDay submitLog(@RequestBody WorkLogViews.SubmitInput in) {
        return service.submitLog(in);
    }

    @GetMapping("/me/daily-plan")
    public WorkLogViews.DailyPlan myPlan() {
        return service.myPlan();
    }

    @PostMapping("/me/daily-plan/tasks")
    public WorkLogViews.TaskItem addTask(@RequestBody WorkLogViews.TaskInput in) {
        return service.addTask(in);
    }

    @PatchMapping("/me/daily-plan/tasks/{id}")
    public WorkLogViews.TaskItem setTaskDone(@PathVariable String id, @RequestBody WorkLogViews.TaskDoneInput in) {
        return service.setTaskDone(id, in.done());
    }

    @GetMapping("/work-log/team")
    public WorkLogViews.TeamDay team(@RequestParam String branchId, @RequestParam(required = false) String date) {
        return service.team(branchId, date);
    }

    @PostMapping("/work-log/team/remind")
    public WorkLogViews.RemindResult remind(@RequestBody WorkLogViews.RemindInput in) {
        return service.remind(in);
    }
}
