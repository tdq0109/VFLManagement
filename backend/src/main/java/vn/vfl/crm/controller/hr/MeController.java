package vn.vfl.crm.controller.hr;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.hr.AttendanceViews;
import vn.vfl.crm.dto.hr.MeViews;
import vn.vfl.crm.service.hr.MyHrService;

/**
 * "Của tôi" (HR SRS v1.1, S-08): any signed-in account linked to an employee. Contract:
 * {@code frontend/src/features/my-hr/api.ts}.
 *
 * <ul>
 *   <li>GET /leave-requests — own leave requests (this year and the last 3 months of the previous one) and the
 *       annual leave balance.</li>
 *   <li>GET /attendance — own attendance of a day (default today): shift span, session, punches.</li>
 *   <li>POST /attendance/punches — punch in / out on my own phone: selfie + GPS position, within the radius of
 *       the nearest club (V78).</li>
 *   <li>GET /attendance/punches/{id}/photo — the selfie of one of my phone punches.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private final MyHrService me;

    public MeController(MyHrService me) {
        this.me = me;
    }

    @GetMapping("/leave-requests")
    public MeViews.MyLeave leaveRequests() {
        return me.myLeave();
    }

    @GetMapping("/attendance")
    public MeViews.MyAttendanceDay attendance(@RequestParam(required = false) String date) {
        return me.myAttendance(date);
    }

    @PostMapping("/attendance/punches")
    public AttendanceViews.PhonePunchResult punch(@RequestBody AttendanceViews.PhonePunchInput in) {
        return me.punchFromPhone(in);
    }

    @GetMapping("/attendance/punches/{id}/photo")
    public AttendanceViews.PunchPhoto photo(@PathVariable String id) {
        return me.myPunchPhoto(id);
    }
}
