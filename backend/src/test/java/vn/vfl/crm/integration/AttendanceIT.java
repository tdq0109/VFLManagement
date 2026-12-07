package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.vfl.crm.dto.admin.ClbViews;
import vn.vfl.crm.dto.hr.AttendanceViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.admin.ClbService;
import vn.vfl.crm.service.hr.AttendanceService;
import vn.vfl.crm.service.hr.MyHrService;
import vn.vfl.crm.service.khuonmat.FaceMatchClient;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Attendance from the punch log (V69, UC-NS-08 / UC-NS-27) on the real schema with RLS: punches from every
 * source fold into one session per person per day, the session is matched with shifts, the front desk punches
 * by employee code, and the shift monitor reports on time / late / left early / missing / off shift.
 */
@RequiresTestDatabase
@DisplayName("Attendance: punch log, daily session, desk punch, shift monitor")
class AttendanceIT {

    private static final long TENANT = 966L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private AttendanceService attendance;
    @Autowired private MyHrService me;
    @Autowired private ClbService clubs;
    @MockitoBean private FaceMatchClient faceMatch;

    private CustomerScopeFixtures world;
    private long adminId;
    private long b1;
    private LocalDate yesterday;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t966");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        adminId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        yesterday = LocalDate.now(VN).minusDays(1);
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("punches from different sources fold into one session per day; out-of-order and repeated punches are handled")
    void foldsPunchesIntoDailySession() throws Exception {
        long staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        shift(staff, at(yesterday, 8, 0), at(yesterday, 17, 0));

        var first = punch(staff, "qr", at(yesterday, 12, 0), "k-1");
        assertThat(first.action()).isEqualTo("clock_in");
        assertThat(punch(staff, "face_device", at(yesterday, 17, 30), "k-2").action()).isEqualTo("clock_out");
        // Arrives last but is the earliest punch of the day.
        assertThat(punch(staff, "kiosk_face", at(yesterday, 8, 10), "k-3").action()).isEqualTo("clock_in");
        var again = punch(staff, "qr", at(yesterday, 12, 0), "k-1");
        assertThat(again.duplicate()).as("same idempotency key").isTrue();

        assertThat(number("SELECT count(*) FROM employee_attendance WHERE tenant_id = " + TENANT + " AND employee_id = " + staff))
                .isEqualTo(1);
        assertThat(number("SELECT count(*) FROM attendance_punches WHERE tenant_id = " + TENANT)).isEqualTo(3);
        long id = first.sessionId();
        assertThat(epoch("clock_in_at", id)).isEqualTo(at(yesterday, 8, 10).toEpochSecond());
        assertThat(epoch("clock_out_at", id)).isEqualTo(at(yesterday, 17, 30).toEpochSecond());
        assertThat(number("SELECT punch_count FROM employee_attendance WHERE id = " + id)).isEqualTo(3);
        assertThat(number("SELECT late_minutes FROM employee_attendance WHERE id = " + id)).isEqualTo(10);
        assertThat(number("SELECT early_leave_minutes FROM employee_attendance WHERE id = " + id)).isZero();
        assertThat(text("SELECT approval_status FROM employee_attendance WHERE id = " + id))
                .as("shift + clock-in inside the window + clock-out → approved").isEqualTo("approved");
    }

    @Test
    @DisplayName("a day with one punch stays open without blocking the next day; no shift → pending")
    void singlePunchDayDoesNotBlockNextDay() throws Exception {
        long staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        var dayOne = punch(staff, "face_device", at(yesterday, 9, 0), "d-1");
        var dayTwo = punch(staff, "qr", at(yesterday.plusDays(1), 0, 30), "d-2");

        assertThat(dayTwo.sessionId()).isNotEqualTo(dayOne.sessionId());
        assertThat(text("SELECT coalesce(clock_out_at::text, 'none') FROM employee_attendance WHERE id = "
                + dayOne.sessionId())).isEqualTo("none");
        assertThat(text("SELECT approval_status FROM employee_attendance WHERE id = " + dayOne.sessionId()))
                .isEqualTo("pending");
    }

    @Test
    @DisplayName("desk punch by employee code: duplicate scan within 60 s, unknown code, terminated, no permission")
    void deskPunch() throws Exception {
        long staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        String code = text("SELECT employee_code FROM employees WHERE id = " + staff);

        var ok = attendance.punchAtDesk(new AttendanceViews.DeskPunchInput(String.valueOf(b1), code.toLowerCase(),
                null, "qr", null));
        assertThat(ok.duplicate()).isFalse();
        assertThat(ok.employeeId()).isEqualTo(String.valueOf(staff));
        assertThat(ok.sessionId()).isNotNull();
        var twice = attendance.punchAtDesk(new AttendanceViews.DeskPunchInput(String.valueOf(b1), code, null, "qr",
                null));
        assertThat(twice.duplicate()).isTrue();
        assertThat(number("SELECT count(*) FROM attendance_punches WHERE tenant_id = " + TENANT)).isEqualTo(1);

        long coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        var keyed = attendance.punchAtDesk(new AttendanceViews.DeskPunchInput(String.valueOf(b1), null,
                String.valueOf(coach), "kiosk_face", "scan-1"));
        var keyedAgain = attendance.punchAtDesk(new AttendanceViews.DeskPunchInput(String.valueOf(b1), null,
                String.valueOf(coach), "kiosk_face", "scan-1"));
        assertThat(keyed.duplicate()).isFalse();
        assertThat(keyedAgain.duplicate()).isTrue();
        assertThat(text("SELECT source FROM attendance_punches WHERE idempotency_key = 'desk:scan-1'"))
                .isEqualTo("kiosk_face");

        assertThatThrownBy(() -> attendance.punchAtDesk(new AttendanceViews.DeskPunchInput(String.valueOf(b1),
                "NO-SUCH", null, "qr", null)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(404);

        long leader = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_LEADER);
        admin("UPDATE employees SET employment_status = 'terminated', end_date = current_date WHERE id = " + leader);
        assertThatThrownBy(() -> attendance.punchAtDesk(new AttendanceViews.DeskPunchInput(String.valueOf(b1), null,
                String.valueOf(leader), "qr", null)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(409);

        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        assertThatThrownBy(() -> attendance.punchAtDesk(new AttendanceViews.DeskPunchInput(String.valueOf(b1), code,
                null, "qr", null)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(403);
    }

    @Test
    @DisplayName("shift monitor: on time, late, left early, missing clock-out, missing, off shift; needs ATTENDANCE_MANAGE")
    void shiftMonitor() throws Exception {
        long staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        long leader = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_LEADER);
        long coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        long director = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_DIRECTOR);
        long accountant = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT);

        shift(staff, at(yesterday, 8, 0), at(yesterday, 17, 0));
        punch(staff, "qr", at(yesterday, 8, 10), "m-1");
        punch(staff, "face_device", at(yesterday, 17, 5), "m-2");
        shift(leader, at(yesterday, 8, 0), at(yesterday, 12, 0));          // never punched
        shift(coach, at(yesterday, 9, 0), at(yesterday, 18, 0));
        punch(coach, "qr", at(yesterday, 8, 55), "m-3");                    // no clock-out
        shift(director, at(yesterday, 7, 0), at(yesterday, 15, 0));
        punch(director, "qr", at(yesterday, 7, 0), "m-4");
        punch(director, "qr", at(yesterday, 14, 0), "m-5");                 // left 60 min early
        punch(accountant, "qr", at(yesterday, 10, 0), "m-6");               // no shift

        AttendanceViews.Monitor m = attendance.monitor(String.valueOf(b1), yesterday.toString());
        Map<String, AttendanceViews.MonitorRow> rows = m.onShift().stream()
                .collect(Collectors.toMap(AttendanceViews.MonitorRow::employeeId, Function.identity()));

        assertThat(m.totalShifts()).isEqualTo(4);
        assertThat(rows.get(String.valueOf(staff)).status()).isEqualTo("late");
        assertThat(rows.get(String.valueOf(staff)).lateMinutes()).isEqualTo(10);
        assertThat(rows.get(String.valueOf(leader)).status()).isEqualTo("missing");
        assertThat(rows.get(String.valueOf(coach)).status()).isEqualTo("on_time");
        assertThat(rows.get(String.valueOf(coach)).missingClockOut()).isTrue();
        assertThat(rows.get(String.valueOf(director)).earlyLeaveMinutes()).isEqualTo(60);
        assertThat(m.late()).isEqualTo(1);
        assertThat(m.onTime()).isEqualTo(2);
        assertThat(m.missing()).isEqualTo(1);
        assertThat(m.leftEarly()).isEqualTo(1);
        assertThat(m.offShift()).extracting(AttendanceViews.MonitorRow::employeeId)
                .containsExactly(String.valueOf(accountant));

        assertThat(attendance.punchesOfDay(String.valueOf(b1), String.valueOf(staff), yesterday.toString()))
                .extracting(AttendanceViews.Punch::source).containsExactly("qr", "face_device");

        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        assertThatThrownBy(() -> attendance.monitor(String.valueOf(b1), yesterday.toString()))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(403);
    }

    @Test
    @DisplayName("phone punch: GPS within the club radius and the face matching the registered profile; session auto-approved; selfie for the manager")
    void phonePunch() throws Exception {
        long staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        assertThatThrownBy(() -> me.punchFromPhone(phone(21.0290, 105.8048, "tap-0")))
                .as("no club has a position yet").isInstanceOf(ProblemException.class)
                .extracting("status").isEqualTo(409);

        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        var club = clubs.sua(String.valueOf(b1), new ClbViews.SuaClb(null, null, null, null, null, null, null, null,
                21.028511, 105.804817, 150));
        assertThat(club.clb().latitude()).isEqualTo(21.028511);
        assertThat(club.clb().punchRadiusMeters()).isEqualTo(150);
        assertThatThrownBy(() -> clubs.sua(String.valueOf(b1), new ClbViews.SuaClb(null, null, null, null, null,
                null, null, null, null, null, 5)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);

        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        // ~300 m north of the club: outside the 150 m radius.
        assertThatThrownBy(() -> me.punchFromPhone(phone(21.031211, 105.804817, "tap-1")))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);
        assertThatThrownBy(() -> me.punchFromPhone(new AttendanceViews.PhonePunchInput(21.0290, 105.8048, 15.0,
                java.util.List.of("data:image/png;base64,iVBORw0KGgo="), "tap-2")))
                .as("not a JPEG").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);
        assertThatThrownBy(() -> me.punchFromPhone(phone(21.0290, 105.8048, "tap-2")))
                .as("no registered face").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(409);
        verify(faceMatch, never()).compare(anyList(), anyList());

        admin("INSERT INTO face_profiles (tenant_id, employee_id, custom_id, person_name, consent_at,"
                + " consent_recorded_by) VALUES (" + TENANT + ", " + staff + ", 'E" + staff + "', 'Staff', now(), "
                + adminId + ")");
        admin("INSERT INTO face_profile_photos (tenant_id, profile_id, seq, photo) SELECT tenant_id, id, 1,"
                + " decode('ffd8ffd9', 'hex') FROM face_profiles WHERE employee_id = " + staff);
        when(faceMatch.compare(any(), any())).thenReturn(new FaceMatchClient.Result(false, 0.12, "khong-khop"));
        assertThatThrownBy(() -> me.punchFromPhone(phone(21.0290, 105.8048, "tap-2")))
                .as("someone else's face").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);
        assertThat(number("SELECT count(*) FROM attendance_punches WHERE tenant_id = " + TENANT)).isZero();

        when(faceMatch.compare(any(), any())).thenReturn(new FaceMatchClient.Result(true, 0.71, null));

        // ~55 m from the club.
        var ok = me.punchFromPhone(phone(21.0290, 105.8048, "tap-3"));
        assertThat(ok.duplicate()).isFalse();
        assertThat(ok.locationId()).isEqualTo(String.valueOf(b1));
        assertThat(ok.distanceMeters()).isBetween(40, 70);
        assertThat(ok.clockInAt()).isNotNull();
        assertThat(me.myAttendance(null).approvalStatus())
                .as("face-verified phone punch approves the day without a shift or clock-out").isEqualTo("approved");
        assertThat(me.punchFromPhone(phone(21.0290, 105.8048, "tap-3")).duplicate()).as("same key").isTrue();
        assertThat(me.punchFromPhone(phone(21.0290, 105.8048, "tap-4")).duplicate()).as("within 60 s").isTrue();
        assertThat(number("SELECT count(*) FROM attendance_punches WHERE tenant_id = " + TENANT)).isEqualTo(1);
        assertThat(text("SELECT source || ':' || device_ref FROM attendance_punches WHERE tenant_id = " + TENANT))
                .isEqualTo("mobile:phone");

        var punch = me.myAttendance(null).punches().getFirst();
        assertThat(punch.hasPhoto()).isTrue();
        assertThat(punch.distanceMeters()).isEqualTo(ok.distanceMeters());
        assertThat(me.myPunchPhoto(punch.id()).photo()).startsWith("data:image/jpeg;base64,");

        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_COACH));
        assertThatThrownBy(() -> me.myPunchPhoto(punch.id())).as("someone else's punch")
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(404);
        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        assertThat(attendance.punchPhoto(punch.id()).photo()).startsWith("data:image/jpeg;base64,");
    }

    @Test
    @DisplayName("attendance log: per person per day only the first scan (in) and the last (out); search, paging, permission")
    void logShowsFirstAndLastScanOnly() throws Exception {
        long staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        long coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        punch(staff, "face_device", at(yesterday, 8, 10), "l-1");
        punch(staff, "face_device", at(yesterday, 8, 11), "l-2");
        punch(staff, "face_device", at(yesterday, 12, 0), "l-3");
        punch(staff, "qr", at(yesterday, 17, 30), "l-4");
        punch(coach, "face_device", at(yesterday, 9, 0), "l-5");
        punch(staff, "face_device", at(yesterday.minusDays(1), 7, 0), "l-6");

        var log = attendance.log(String.valueOf(b1), yesterday.toString(), yesterday.toString(), null, 1, 20);
        assertThat(log.total()).as("staff: in + out; coach: one scan → in only").isEqualTo(3);
        assertThat(log.items()).extracting(r -> r.employeeId() + ":" + r.kind() + ":" + r.source())
                .containsExactly(staff + ":out:qr", coach + ":in:face_device", staff + ":in:face_device");
        assertThat(log.items().get(2).punchedAt().toEpochSecond()).isEqualTo(at(yesterday, 8, 10).toEpochSecond());
        assertThat(log.items().getFirst().punchedAt().toEpochSecond())
                .isEqualTo(at(yesterday, 17, 30).toEpochSecond());
        assertThat(log.items().getFirst().date()).isEqualTo(yesterday.toString());

        var twoDays = attendance.log(String.valueOf(b1), yesterday.minusDays(1).toString(), yesterday.toString(),
                null, 1, 2);
        assertThat(twoDays.total()).isEqualTo(4);
        assertThat(twoDays.items()).hasSize(2);
        assertThat(twoDays.totalPages()).isEqualTo(2);
        String code = text("SELECT employee_code FROM employees WHERE id = " + coach);
        assertThat(attendance.log(String.valueOf(b1), yesterday.minusDays(1).toString(), yesterday.toString(),
                code.toLowerCase(), 1, 20).items()).extracting(AttendanceViews.LogRow::employeeId)
                .containsExactly(String.valueOf(coach));

        signIn(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        assertThatThrownBy(() -> attendance.log(String.valueOf(b1), null, null, null, null, null))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(403);
    }

    /* ─────────────── helpers ─────────────── */

    /** A phone punch with two tiny JPEG frames (only the header is checked; the face service is mocked). */
    private static AttendanceViews.PhonePunchInput phone(double lat, double lon, String key) {
        String jpeg = java.util.Base64.getEncoder().encodeToString(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF,
                (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F', 0, (byte) 0xFF, (byte) 0xD9});
        return new AttendanceViews.PhonePunchInput(lat, lon, 15.0,
                java.util.List.of("data:image/jpeg;base64," + jpeg, "data:image/jpeg;base64," + jpeg), key);
    }

    private AttendanceService.PunchResult punch(long employeeId, String source, OffsetDateTime at, String key) {
        return attendance.recordPunch(new AttendanceService.NewPunch(TENANT, employeeId, b1, source, at, key, null,
                null, null));
    }

    private void shift(long employeeId, OffsetDateTime start, OffsetDateTime end) throws Exception {
        admin("INSERT INTO employee_shifts (tenant_id, employee_id, branch_id, starts_at, ends_at, assigned_by)"
                + " VALUES (" + TENANT + ", " + employeeId + ", " + b1 + ", '" + start + "', '" + end + "', "
                + adminId + ")");
    }

    private static OffsetDateTime at(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).atZone(VN).toOffsetDateTime();
    }

    private long epoch(String column, long sessionId) throws Exception {
        return number("SELECT extract(epoch from " + column + ")::bigint FROM employee_attendance WHERE id = " + sessionId);
    }

    private void signIn(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void admin(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private long number(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private String text(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
