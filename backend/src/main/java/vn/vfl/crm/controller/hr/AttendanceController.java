package vn.vfl.crm.controller.hr;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.hr.AttendanceViews;
import vn.vfl.crm.service.hr.AttendanceService;

import java.util.List;

/**
 * Attendance (HR SRS v1.1). Contract: {@code frontend/src/features/attendance/api.ts}.
 *
 * <ul>
 *   <li>POST /punches — punch at the front desk by QR or Face ID (UC-NS-08). Needs CHECKIN_PERFORM or
 *       ATTENDANCE_MANAGE at the club.</li>
 *   <li>GET /monitor — the day's shifts at one club: on time, late, left early, missing (UC-NS-27). Needs
 *       ATTENDANCE_MANAGE at the club. Not paginated: one club's shifts on one day are bounded by its staff.</li>
 *   <li>GET /punches — one employee's punches on a day. Needs ATTENDANCE_MANAGE at the club.</li>
 *   <li>GET /log — attendance log of a club: per person per day two lines only, the first scan (in) and the last
 *       one (out); paginated, newest first. Needs ATTENDANCE_MANAGE, FACE_PERSON_MAP or FACE_DEVICE_MANAGE.</li>
 *   <li>GET /punches/{id}/photo — the selfie of a phone punch. Needs ATTENDANCE_MANAGE at the punch's club.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/attendance")
public class AttendanceController {

    private final AttendanceService attendance;

    public AttendanceController(AttendanceService attendance) {
        this.attendance = attendance;
    }

    @PostMapping("/punches")
    public AttendanceViews.DeskPunchResult punch(@RequestBody AttendanceViews.DeskPunchInput in) {
        return attendance.punchAtDesk(in);
    }

    @GetMapping("/monitor")
    public AttendanceViews.Monitor monitor(@RequestParam String locationId,
                                           @RequestParam(required = false) String date) {
        return attendance.monitor(locationId, date);
    }

    @GetMapping("/punches")
    public List<AttendanceViews.Punch> punches(@RequestParam String locationId, @RequestParam String employeeId,
                                               @RequestParam(required = false) String date) {
        return attendance.punchesOfDay(locationId, employeeId, date);
    }

    @GetMapping("/log")
    public Paged<AttendanceViews.LogRow> log(@RequestParam String locationId,
                                             @RequestParam(required = false) String from,
                                             @RequestParam(required = false) String to,
                                             @RequestParam(required = false) String search,
                                             @RequestParam(required = false) Integer page,
                                             @RequestParam(required = false) Integer pageSize) {
        return attendance.log(locationId, from, to, search, page, pageSize);
    }

    @GetMapping("/punches/{id}/photo")
    public AttendanceViews.PunchPhoto photo(@PathVariable String id) {
        return attendance.punchPhoto(id);
    }
}
