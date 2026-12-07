package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.hibernate.query.TypedParameterValue;
import org.hibernate.type.StandardBasicTypes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.hr.AttendanceViews;
import vn.vfl.crm.dto.hr.MeViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.khuonmat.FaceMatchClient;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Attendance built from a punch log fed by every source (HR SRS v1.1, UC-NS-08, UC-NS-27; migration V69).
 *
 * <ol>
 *   <li>Every punch is one row in {@code attendance_punches} (append-only, idempotency key against double
 *       writes).</li>
 *   <li>A person's punches on one day (club time) fold into ONE session in {@code employee_attendance}, whatever
 *       the source: earliest punch = clock-in, latest = clock-out. A day with a single punch leaves the session
 *       without a clock-out for the manager to complete on the timesheet (UC-NS-09).</li>
 *   <li>The session is matched with the day's shifts: minutes late against the first shift start, minutes left
 *       early against the last shift end. With a shift, clock-in inside the window
 *       ({@code attendance_early_minutes} / {@code attendance_late_minutes}) and a clock-out, the session is
 *       approved automatically; so is a session with a face-verified phone punch (V78). Otherwise it stays
 *       pending. A session a manager already decided keeps its status. Lateness is only recorded [GĐ-06].</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class AttendanceService {

    public static final String SOURCE_FACE_DEVICE = "face_device";
    static final String SOURCE_MOBILE = "mobile";
    /** A phone fix less accurate than this is refused: the distance check would mean nothing. */
    static final int MAX_PHONE_ACCURACY_METERS = 500;
    static final int MAX_PHOTO_BYTES = 400 * 1024;
    static final int MAX_PHONE_FRAMES = 5;
    private static final double EARTH_RADIUS_METERS = 6_371_000;
    static final Set<String> DESK_SOURCES = Set.of("qr", "kiosk_face");
    /** A second scan of the same person at the desk within this many seconds counts as a duplicate. */
    static final int DUPLICATE_WINDOW_SECONDS = 60;

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final HrParameterService hrParameters;
    private final FaceMatchClient faceMatch;

    /**
     * A punch to record. {@code idempotencyKey} is unique within the tenant. {@code phone}: position and selfie
     * of a punch from the employee's own phone, null for the other sources.
     */
    public record NewPunch(long tenantId, long employeeId, long branchId, String source, OffsetDateTime punchedAt,
                           String idempotencyKey, Long faceDeviceEventId, String deviceRef, Long createdBy,
                           PhoneFix phone) {
        public NewPunch(long tenantId, long employeeId, long branchId, String source, OffsetDateTime punchedAt,
                        String idempotencyKey, Long faceDeviceEventId, String deviceRef, Long createdBy) {
            this(tenantId, employeeId, branchId, source, punchedAt, idempotencyKey, faceDeviceEventId, deviceRef,
                    createdBy, null);
        }
    }

    /** Where a phone punch was taken: position, its accuracy, distance to the club, and the selfie (JPEG). */
    public record PhoneFix(double latitude, double longitude, Integer accuracyMeters, int distanceMeters,
                           byte[] photo) {}

    /**
     * @param duplicate the punch already existed (same key) — nothing recorded
     * @param action    {@code clock_in} | {@code clock_out} | {@code no_change}
     */
    public record PunchResult(long punchId, long sessionId, boolean duplicate, String action,
                              OffsetDateTime clockInAt, OffsetDateTime clockOutAt) {}

    private record Session(long id, OffsetDateTime clockIn, OffsetDateTime clockOut, Long firstPunchId,
                           Long lastPunchId) {}

    /* ════════════════════════ Recording punches (all sources) ════════════════════════ */

    /** No permission check: the caller (device, desk) has checked. Runs in the caller's transaction. */
    @Transactional
    public PunchResult recordPunch(NewPunch punch) {
        // Lock the employee row so one person's punches are applied one at a time (never two sessions a day).
        em.createNativeQuery("select id from employees where tenant_id = :t and id = :e for update")
                .setParameter("t", punch.tenantId()).setParameter("e", punch.employeeId()).getResultList();
        ZoneId zone = branchZone(punch.tenantId(), punch.branchId());

        List<?> existing = em.createNativeQuery("""
                        select id, punched_at from attendance_punches where tenant_id = :t and idempotency_key = :k""")
                .setParameter("t", punch.tenantId()).setParameter("k", punch.idempotencyKey()).getResultList();
        if (!existing.isEmpty()) {
            Object[] r = (Object[]) existing.getFirst();
            Session s = sessionOfDay(punch.tenantId(), punch.employeeId(), startOfDay(odt(r[1]), zone));
            return duplicate(lng(r[0]), s);
        }

        long punchId = punch.phone() == null ? lng(em.createNativeQuery("""
                        insert into attendance_punches (tenant_id, employee_id, branch_id, source, punched_at,
                               face_device_event_id, device_ref, idempotency_key, created_by)
                        values (:t, :e, :b, :src, :at, cast(:ev as bigint), cast(:dev as varchar), :k,
                                cast(:u as bigint))
                        returning id""")
                .setParameter("t", punch.tenantId()).setParameter("e", punch.employeeId())
                .setParameter("b", punch.branchId()).setParameter("src", punch.source())
                .setParameter("at", punch.punchedAt()).setParameter("ev", punch.faceDeviceEventId())
                .setParameter("dev", punch.deviceRef()).setParameter("k", punch.idempotencyKey())
                .setParameter("u", punch.createdBy()).getSingleResult())
                : insertPhonePunch(punch);
        return foldIntoSession(punch, punchId, zone);
    }

    private long insertPhonePunch(NewPunch punch) {
        PhoneFix f = punch.phone();
        return lng(em.createNativeQuery("""
                        insert into attendance_punches (tenant_id, employee_id, branch_id, source, punched_at,
                               device_ref, idempotency_key, created_by, latitude, longitude, accuracy_m,
                               distance_m, photo)
                        values (:t, :e, :b, :src, :at, :dev, :k, :u, :lat, :lon, cast(:acc as integer), :dist, :photo)
                        returning id""")
                .setParameter("t", punch.tenantId()).setParameter("e", punch.employeeId())
                .setParameter("b", punch.branchId()).setParameter("src", punch.source())
                .setParameter("at", punch.punchedAt()).setParameter("dev", punch.deviceRef())
                .setParameter("k", punch.idempotencyKey()).setParameter("u", punch.createdBy())
                .setParameter("lat", java.math.BigDecimal.valueOf(f.latitude()).setScale(6, java.math.RoundingMode.HALF_UP))
                .setParameter("lon", java.math.BigDecimal.valueOf(f.longitude()).setScale(6, java.math.RoundingMode.HALF_UP))
                .setParameter("acc", new TypedParameterValue<>(StandardBasicTypes.INTEGER, f.accuracyMeters())).setParameter("dist", f.distanceMeters())
                .setParameter("photo", f.photo()).getSingleResult());
    }

    private PunchResult foldIntoSession(NewPunch punch, long punchId, ZoneId zone) {
        OffsetDateTime dayStart = startOfDay(punch.punchedAt(), zone);
        OffsetDateTime at = punch.punchedAt();
        Session s = sessionOfDay(punch.tenantId(), punch.employeeId(), dayStart);
        long sessionId;
        String action;
        OffsetDateTime clockIn;
        OffsetDateTime clockOut;
        if (s == null) {
            String key = "att:" + punch.employeeId() + ":" + dayStart.atZoneSameInstant(zone).toLocalDate();
            sessionId = lng(em.createNativeQuery("""
                            insert into employee_attendance (tenant_id, employee_id, branch_id, clock_in_at, source,
                                   approval_status, idempotency_key, first_punch_id, last_punch_id, punch_count)
                            values (:t, :e, :b, :in, :src, 'pending', :k, :p, :p, 1)
                            returning id""")
                    .setParameter("t", punch.tenantId()).setParameter("e", punch.employeeId())
                    .setParameter("b", punch.branchId()).setParameter("in", at).setParameter("src", punch.source())
                    .setParameter("k", key).setParameter("p", punchId).getSingleResult());
            clockIn = at;
            clockOut = null;
            action = "clock_in";
        } else {
            sessionId = s.id();
            OffsetDateTime last = s.clockOut() == null ? s.clockIn() : s.clockOut();
            clockIn = at.isBefore(s.clockIn()) ? at : s.clockIn();
            clockOut = at.isAfter(last) ? at : last;
            if (!clockOut.isAfter(clockIn)) clockOut = null; // ck_employee_attendance_1: clock-out after clock-in
            Long firstId = at.isBefore(s.clockIn()) ? Long.valueOf(punchId) : s.firstPunchId();
            Long lastId = at.isAfter(last) ? Long.valueOf(punchId) : s.lastPunchId();
            action = clockIn.isEqual(s.clockIn()) && Objects.equals(clockOut, s.clockOut()) ? "no_change"
                    : at.isBefore(s.clockIn()) ? "clock_in" : "clock_out";
            em.createNativeQuery("""
                            update employee_attendance
                               set clock_in_at = :in, clock_out_at = cast(:out as timestamptz),
                                   first_punch_id = cast(:f as bigint), last_punch_id = cast(:l as bigint),
                                   punch_count = punch_count + 1, updated_at = now()
                             where tenant_id = :t and id = :id""")
                    .setParameter("in", clockIn).setParameter("out", clockOut).setParameter("f", firstId)
                    .setParameter("l", lastId).setParameter("t", punch.tenantId()).setParameter("id", sessionId)
                    .executeUpdate();
        }
        matchShifts(punch.tenantId(), punch.employeeId(), punch.branchId(), sessionId, clockIn, clockOut, dayStart,
                zone);
        return new PunchResult(punchId, sessionId, false, action, clockIn, clockOut);
    }

    /** The day's session: clock-in within the day (club time), any source, sessions from before V69 included. */
    private Session sessionOfDay(long tenantId, long employeeId, OffsetDateTime dayStart) {
        List<?> rows = em.createNativeQuery("""
                        select id, clock_in_at, clock_out_at, first_punch_id, last_punch_id from employee_attendance
                         where tenant_id = :t and employee_id = :e and clock_in_at >= :from and clock_in_at < :to
                         order by clock_in_at, id limit 1""")
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("from", dayStart)
                .setParameter("to", dayStart.plusDays(1)).getResultList();
        if (rows.isEmpty()) return null;
        Object[] r = (Object[]) rows.getFirst();
        return new Session(lng(r[0]), odt(r[1]), odt(r[2]), lngOrNull(r[3]), lngOrNull(r[4]));
    }

    /** Match the session with the day's shifts; compute late / early-leave minutes and auto-approve when valid. */
    private void matchShifts(long tenantId, long employeeId, long branchId, long sessionId, OffsetDateTime clockIn,
                             OffsetDateTime clockOut, OffsetDateTime dayStart, ZoneId zone) {
        List<?> shifts = em.createNativeQuery("""
                        select id, starts_at, ends_at from employee_shifts
                         where tenant_id = :t and employee_id = :e and status <> 'cancelled'
                           and starts_at >= :from and starts_at < :to
                         order by starts_at, id""")
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("from", dayStart)
                .setParameter("to", dayStart.plusDays(1)).getResultList();
        Long shiftId = null;
        Integer late = null;
        Integer early = null;
        boolean valid = false;
        if (!shifts.isEmpty()) {
            Object[] first = (Object[]) shifts.getFirst();
            shiftId = lng(first[0]);
            OffsetDateTime start = odt(first[1]);
            OffsetDateTime end = null;
            for (Object o : shifts) {
                OffsetDateTime e = odt(((Object[]) o)[2]);
                if (end == null || e.isAfter(end)) end = e;
            }
            late = (int) Math.max(0, Duration.between(start, clockIn).toMinutes());
            early = clockOut == null ? null : (int) Math.max(0, Duration.between(clockOut, end).toMinutes());
            LocalDate day = dayStart.atZoneSameInstant(zone).toLocalDate();
            int before = hrParameters.integer(tenantId, branchId, HrParameterService.ATTENDANCE_EARLY_MINUTES, day);
            int after = hrParameters.integer(tenantId, branchId, HrParameterService.ATTENDANCE_LATE_MINUTES, day);
            valid = clockOut != null && !clockIn.isBefore(start.minusMinutes(before))
                    && !clockIn.isAfter(start.plusMinutes(after));
        }
        // A phone punch is recorded only after the face matched the registered profile (V78): the session of that
        // day is approved automatically, shift or not. Late / early-leave minutes are still recorded.
        if (!valid) valid = hasPhonePunch(tenantId, employeeId, dayStart);
        em.createNativeQuery("""
                        update employee_attendance
                           set employee_shift_id = cast(:shift as bigint), late_minutes = cast(:late as integer),
                               early_leave_minutes = cast(:early as integer),
                               approval_status = case when approved_by is not null then approval_status
                                                      when :valid then 'approved' else 'pending' end,
                               approved_at = case when approved_by is not null then approved_at
                                                  when :valid then coalesce(approved_at, now()) end
                         where tenant_id = :t and id = :id""")
                .setParameter("shift", shiftId).setParameter("late", late).setParameter("early", early)
                .setParameter("valid", valid).setParameter("t", tenantId).setParameter("id", sessionId)
                .executeUpdate();
    }

    private boolean hasPhonePunch(long tenantId, long employeeId, OffsetDateTime dayStart) {
        return !em.createNativeQuery("""
                        select 1 from attendance_punches
                         where tenant_id = :t and employee_id = :e and source = :src
                           and punched_at >= :from and punched_at < :to limit 1""")
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("src", SOURCE_MOBILE)
                .setParameter("from", dayStart).setParameter("to", dayStart.plusDays(1)).getResultList().isEmpty();
    }

    private static PunchResult duplicate(long punchId, Session s) {
        return new PunchResult(punchId, s == null ? 0 : s.id(), true, "no_change",
                s == null ? null : s.clockIn(), s == null ? null : s.clockOut());
    }

    /* ════════════════════════ Front-desk punch ════════════════════════ */

    /** The receptionist scans the employee's QR (employee code), or Face ID recognises the employee at the desk. */
    @Transactional
    public AttendanceViews.DeskPunchResult punchAtDesk(AttendanceViews.DeskPunchInput in) {
        TenantUserPrincipal p = principal();
        long branchId = parseId(in == null ? null : in.locationId(), "locationId", "Chọn CLB.");
        boolean allowed = permissionEvaluator.hasPermission(p, MaQuyenSrs.CHECKIN_PERFORM, branchId)
                || permissionEvaluator.hasPermission(p, MaQuyenSrs.ATTENDANCE_MANAGE, branchId);
        if (!allowed) {
            throw new ProblemException(403, "Bạn không có quyền chấm công tại CLB này.", null, "PERMISSION_DENIED");
        }
        String source = in.source() == null ? "qr" : in.source().trim();
        if (!DESK_SOURCES.contains(source)) {
            throw ProblemException.field(400, "Nguồn chấm công không hợp lệ.", "source", "Chọn QR hoặc Face ID.");
        }
        long tenantId = p.getActiveTenantId();
        Object[] emp = findEmployee(tenantId, in);
        long employeeId = lng(emp[0]);
        if ("terminated".equals(emp[3])) {
            throw ProblemException.conflict("Nhân viên " + emp[2] + " đã nghỉ việc — không chấm công.");
        }
        String key = in.idempotencyKey() != null && !in.idempotencyKey().isBlank()
                ? "desk:" + in.idempotencyKey().trim()
                : null;
        if (key != null && key.length() > 150) {
            throw ProblemException.field(400, "Khoá chống lặp quá dài.", "idempotencyKey", "Tối đa 145 ký tự.");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        PunchResult result;
        Long recent = key != null && keyExists(tenantId, key) ? null : recentPunch(tenantId, employeeId, now);
        if (recent != null) {
            // Same person scanned again within 60 s: return the punch just recorded, record nothing.
            Session s = sessionOfDay(tenantId, employeeId, startOfDay(now, branchZone(tenantId, branchId)));
            result = duplicate(recent, s);
        } else {
            if (key == null) key = "desk:" + source + ":" + employeeId + ":" + now.toEpochSecond();
            result = recordPunch(new NewPunch(tenantId, employeeId, branchId, source, now, key, null, "desk",
                    p.getUserId()));
        }
        OffsetDateTime punchedAt = result.duplicate() ? punchTime(tenantId, result.punchId()) : now;
        return new AttendanceViews.DeskPunchResult(String.valueOf(employeeId), (String) emp[1], (String) emp[2],
                punchedAt, result.duplicate(), result.sessionId() == 0 ? null : String.valueOf(result.sessionId()),
                result.clockInAt(), result.clockOutAt());
    }

    private Object[] findEmployee(long tenantId, AttendanceViews.DeskPunchInput in) {
        List<?> rows;
        if (in.employeeId() != null && !in.employeeId().isBlank()) {
            long id = parseId(in.employeeId(), "employeeId", "Chọn nhân viên.");
            rows = em.createNativeQuery("""
                            select id, employee_code, full_name, employment_status from employees
                             where tenant_id = :t and id = :id""")
                    .setParameter("t", tenantId).setParameter("id", id).getResultList();
        } else {
            String code = in.code() == null ? "" : in.code().trim();
            if (code.isEmpty()) {
                throw ProblemException.field(400, "Quét hoặc nhập mã nhân viên.", "code", "Nhập mã nhân viên.");
            }
            rows = em.createNativeQuery("""
                            select id, employee_code, full_name, employment_status from employees
                             where tenant_id = :t and lower(employee_code) = lower(:c)""")
                    .setParameter("t", tenantId).setParameter("c", code).getResultList();
        }
        if (rows.size() != 1) {
            throw ProblemException.field(404, "Không thấy nhân viên có mã này.", "code", "Mã nhân viên không đúng.");
        }
        return (Object[]) rows.getFirst();
    }

    private Long recentPunch(long tenantId, long employeeId, OffsetDateTime now) {
        List<?> rows = em.createNativeQuery("""
                        select id from attendance_punches
                         where tenant_id = :t and employee_id = :e and punched_at > :since
                         order by punched_at desc, id desc limit 1""")
                .setParameter("t", tenantId).setParameter("e", employeeId)
                .setParameter("since", now.minusSeconds(DUPLICATE_WINDOW_SECONDS)).getResultList();
        return rows.isEmpty() ? null : lng(rows.getFirst());
    }

    private boolean keyExists(long tenantId, String key) {
        return !em.createNativeQuery("select 1 from attendance_punches where tenant_id = :t and idempotency_key = :k")
                .setParameter("t", tenantId).setParameter("k", key).getResultList().isEmpty();
    }

    private OffsetDateTime punchTime(long tenantId, long punchId) {
        return odt(em.createNativeQuery("select punched_at from attendance_punches where tenant_id = :t and id = :id")
                .setParameter("t", tenantId).setParameter("id", punchId).getSingleResult());
    }

    /* ════════════════════════ Phone punch ("Của tôi", V78) ════════════════════════ */

    /**
     * The signed-in employee punches on their own phone: camera frames and the GPS position. Accepted at the
     * nearest active club that has a position, when within its radius, and only when the frames match the
     * employee's registered face (face profile, V62) — checked 1:1 by the face service. No permission check: the
     * caller passes the signed-in employee only.
     */
    @Transactional
    AttendanceViews.PhonePunchResult punchFromPhone(long tenantId, long employeeId, long userId,
                                                    AttendanceViews.PhonePunchInput in) {
        if (in == null || in.latitude() == null || in.longitude() == null) {
            throw ProblemException.field(400, "Chưa lấy được vị trí.", "location",
                    "Cho phép trình duyệt dùng vị trí rồi thử lại.");
        }
        double lat = in.latitude(), lon = in.longitude();
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) {
            throw ProblemException.field(400, "Vị trí không hợp lệ.", "location", "Vị trí không hợp lệ.");
        }
        Integer accuracy = in.accuracy() == null ? null : (int) Math.round(in.accuracy());
        if (accuracy != null && accuracy > MAX_PHONE_ACCURACY_METERS) {
            throw ProblemException.field(400, "Vị trí chưa đủ chính xác.", "location",
                    "Sai số ±" + accuracy + " m — bật GPS / định vị chính xác rồi thử lại.");
        }
        List<byte[]> frames = phoneFrames(in.photos());

        Object[] club = nearestClub(tenantId, lat, lon);
        if (club == null) {
            throw ProblemException.conflict("Chưa CLB nào được đặt vị trí — nhờ quản trị đặt vị trí ở màn CLB.");
        }
        long branchId = lng(club[0]);
        String clubName = (String) club[1];
        int distance = (int) Math.round((double) club[2]);
        int radius = ((Number) club[3]).intValue();
        if (distance > radius) {
            throw ProblemException.field(400, "Bạn đang ở ngoài phạm vi CLB.", "location",
                    "Cách " + clubName + " khoảng " + distance + " m — chỉ chấm công được trong " + radius + " m.");
        }

        List<byte[]> samples = registeredFace(tenantId, employeeId);
        if (samples.isEmpty()) {
            throw ProblemException.conflict("Bạn chưa đăng ký khuôn mặt — nhờ quản lý đăng ký ở Nhân viên › "
                    + "Chấm công › Đăng ký khuôn mặt rồi chấm công lại.");
        }
        FaceMatchClient.Result face = faceMatch.compare(samples, frames);
        if (!face.match()) {
            throw ProblemException.field(400, "Khuôn mặt chưa được xác nhận.", "photos", faceMessage(face.reason()));
        }

        String key = in.idempotencyKey() != null && !in.idempotencyKey().isBlank()
                ? "phone:" + in.idempotencyKey().trim()
                : null;
        if (key != null && key.length() > 150) {
            throw ProblemException.field(400, "Khoá chống lặp quá dài.", "idempotencyKey", "Tối đa 144 ký tự.");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        PunchResult result;
        Long recent = key != null && keyExists(tenantId, key) ? null : recentPunch(tenantId, employeeId, now);
        if (recent != null) {
            Session s = sessionOfDay(tenantId, employeeId, startOfDay(now, branchZone(tenantId, branchId)));
            result = duplicate(recent, s);
        } else {
            if (key == null) key = "phone:" + employeeId + ":" + now.toEpochSecond();
            result = recordPunch(new NewPunch(tenantId, employeeId, branchId, SOURCE_MOBILE, now, key, null, "phone",
                    userId, new PhoneFix(lat, lon, accuracy, distance, frames.getFirst())));
        }
        OffsetDateTime punchedAt = result.duplicate() ? punchTime(tenantId, result.punchId()) : now;
        return new AttendanceViews.PhonePunchResult(punchedAt, String.valueOf(branchId), clubName, distance,
                result.duplicate(), result.clockInAt(), result.clockOutAt());
    }

    /** Nearest active club with a position: {id, name, distance in metres, radius}, or null. */
    private Object[] nearestClub(long tenantId, double lat, double lon) {
        Object[] best = null;
        for (Object o : em.createNativeQuery("""
                        select id, name, latitude, longitude, punch_radius_m from branches
                         where tenant_id = :t and is_active and latitude is not null""")
                .setParameter("t", tenantId).getResultList()) {
            Object[] r = (Object[]) o;
            double d = distanceMeters(lat, lon, ((Number) r[2]).doubleValue(), ((Number) r[3]).doubleValue());
            if (best == null || d < (double) best[2]) best = new Object[] {r[0], r[1], d, r[4]};
        }
        return best;
    }

    /** Great-circle distance (haversine), metres. */
    static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** The camera frames: 1–5 JPEGs, base64 (data URLs accepted), each at most {@link #MAX_PHOTO_BYTES}. */
    private static List<byte[]> phoneFrames(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            throw ProblemException.field(400, "Chưa có ảnh chụp.", "photos", "Quét khuôn mặt bằng camera rồi chấm công.");
        }
        if (texts.size() > MAX_PHONE_FRAMES) {
            throw ProblemException.field(400, "Quá nhiều ảnh.", "photos", "Tối đa " + MAX_PHONE_FRAMES + " ảnh.");
        }
        List<byte[]> out = new ArrayList<>();
        for (String text : texts) {
            String b64 = text == null ? "" : text.trim();
            int comma = b64.startsWith("data:") ? b64.indexOf(',') : -1;
            if (comma >= 0) b64 = b64.substring(comma + 1);
            byte[] bytes;
            try {
                bytes = java.util.Base64.getDecoder().decode(b64);
            } catch (IllegalArgumentException e) {
                throw ProblemException.field(400, "Ảnh không hợp lệ.", "photos", "Chụp lại ảnh.");
            }
            if (bytes.length < 3 || (bytes[0] & 0xFF) != 0xFF || (bytes[1] & 0xFF) != 0xD8
                    || (bytes[2] & 0xFF) != 0xFF) {
                throw ProblemException.field(400, "Ảnh không hợp lệ.", "photos", "Ảnh phải là JPEG — chụp lại ảnh.");
            }
            if (bytes.length > MAX_PHOTO_BYTES) {
                throw ProblemException.field(400, "Ảnh quá lớn.", "photos",
                        "Mỗi ảnh tối đa " + MAX_PHOTO_BYTES / 1024 + " KB.");
            }
            out.add(bytes);
        }
        return out;
    }

    /** Photos of the employee's active face profile (main photo first), at most 3. */
    @SuppressWarnings("unchecked")
    private List<byte[]> registeredFace(long tenantId, long employeeId) {
        return (List<byte[]>) em.createNativeQuery("""
                        select ph.photo from face_profiles f
                          join face_profile_photos ph on ph.tenant_id = f.tenant_id and ph.profile_id = f.id
                         where f.tenant_id = :t and f.employee_id = :e and f.status = 'active'
                         order by (ph.seq = f.main_photo_seq) desc, ph.seq limit 3""")
                .setParameter("t", tenantId).setParameter("e", employeeId).getResultList();
    }

    private static String faceMessage(String reason) {
        return switch (reason == null ? "" : reason) {
            case "khong-thay-mat" -> "Không thấy khuôn mặt — nhìn thẳng vào camera, đủ sáng rồi thử lại.";
            case "nhieu-nguoi" -> "Có nhiều người trong khung hình — chỉ để một mình bạn.";
            case "mat-qua-nho" -> "Mặt quá nhỏ — đưa camera lại gần hơn.";
            case "nghi-gia" -> "Nghi dùng ảnh thay mặt thật — quét bằng khuôn mặt thật.";
            default -> "Khuôn mặt không khớp với hồ sơ đã đăng ký — nhìn thẳng vào camera rồi thử lại.";
        };
    }

    /** The selfie of a phone punch, as a data URL, for a manager of the punch's club. */
    @Transactional(readOnly = true)
    public AttendanceViews.PunchPhoto punchPhoto(String punchIdText) {
        TenantUserPrincipal p = principal();
        long punchId = parseId(punchIdText, "id", "Lượt chấm công không hợp lệ.");
        Object[] r = photoRow(p.getActiveTenantId(), punchId, null);
        requireMonitor(p, String.valueOf(lng(r[0])));
        return new AttendanceViews.PunchPhoto(dataUrl((byte[]) r[1]));
    }

    /** The selfie of one of the employee's own punches. No permission check: the caller passes the employee. */
    @Transactional(readOnly = true)
    AttendanceViews.PunchPhoto ownPunchPhoto(long tenantId, long employeeId, String punchIdText) {
        long punchId = parseId(punchIdText, "id", "Lượt chấm công không hợp lệ.");
        return new AttendanceViews.PunchPhoto(dataUrl((byte[]) photoRow(tenantId, punchId, employeeId)[1]));
    }

    private Object[] photoRow(long tenantId, long punchId, Long employeeId) {
        List<?> rows = em.createNativeQuery("""
                        select branch_id, photo, employee_id from attendance_punches
                         where tenant_id = :t and id = :id and photo is not null""")
                .setParameter("t", tenantId).setParameter("id", punchId).getResultList();
        Object[] r = rows.isEmpty() ? null : (Object[]) rows.getFirst();
        if (r == null || (employeeId != null && lng(r[2]) != employeeId)) {
            throw new ProblemException(404, "Lượt chấm công này không có ảnh.");
        }
        return r;
    }

    private static String dataUrl(byte[] jpeg) {
        return "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(jpeg);
    }

    /* ════════════════════════ Attendance log ════════════════════════ */

    /**
     * Attendance log of one club: per person per day (club time) only two lines — the first scan (in) and the last
     * one (out), whatever the source; the scans in between are not listed. Newest first. Needs
     * ATTENDANCE_MANAGE, FACE_PERSON_MAP or FACE_DEVICE_MANAGE at the club.
     */
    @Transactional(readOnly = true)
    public Paged<AttendanceViews.LogRow> log(String locationId, String fromText, String toText, String search,
                                            Integer page, Integer pageSize) {
        TenantUserPrincipal p = principal();
        long branchId = parseId(locationId, "locationId", "Chọn CLB.");
        boolean allowed = permissionEvaluator.hasPermission(p, MaQuyenSrs.ATTENDANCE_MANAGE, branchId)
                || permissionEvaluator.hasPermission(p, MaQuyenSrs.FACE_PERSON_MAP, branchId)
                || permissionEvaluator.hasPermission(p, MaQuyenSrs.FACE_DEVICE_MANAGE, branchId);
        if (!allowed) {
            throw new ProblemException(403, "Bạn không có quyền xem chấm công tại CLB này.", null, "PERMISSION_DENIED");
        }
        long tenantId = p.getActiveTenantId();
        ZoneId zone = branchZone(tenantId, branchId);
        LocalDate fromDay = parseDate(fromText, zone);
        LocalDate toDay = toText == null || toText.isBlank() ? fromDay : parseDate(toText, zone);
        if (toDay.isBefore(fromDay)) {
            throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "to", "Đến ngày phải sau từ ngày.");
        }
        OffsetDateTime from = fromDay.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime to = toDay.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        String q = search == null || search.isBlank() ? null : "%" + search.trim().toLowerCase() + "%";
        int pg = Paged.trang(page), size = Paged.co(pageSize);

        // Two lines per session: its first punch (in) and its last punch (out, when it is another punch).
        String tables = """
                 from employee_attendance a
                 join employees e on e.tenant_id = a.tenant_id and e.id = a.employee_id
                 join lateral (
                      select x.id, x.punched_at, x.source, x.device_ref, x.distance_m, x.photo is not null as photo,
                             k.kind
                        from (values (a.first_punch_id, 'in'), (a.last_punch_id, 'out')) k (punch_id, kind)
                        join attendance_punches x on x.tenant_id = a.tenant_id and x.id = k.punch_id
                       where k.kind = 'in' or a.last_punch_id <> a.first_punch_id) p on true
                """;
        String filter = """
                where a.tenant_id = :t and a.branch_id = :b and a.clock_in_at >= :from and a.clock_in_at < :to
                  and (cast(:q as varchar) is null or vfl_fold(e.full_name) like vfl_fold(cast(:q as varchar))
                       or lower(e.employee_code) like cast(:q as varchar))
                """;
        long total = ((Number) em.createNativeQuery("select count(*) " + tables + filter)
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("from", from)
                .setParameter("to", to).setParameter("q", q).getSingleResult()).longValue();
        List<?> rows = em.createNativeQuery("""
                        select p.id, p.kind, p.punched_at, p.source, p.device_ref, e.id, e.employee_code, e.full_name,
                               a.clock_in_at, a.late_minutes, a.early_leave_minutes, p.distance_m, p.photo
                        """ + tables + filter + " order by p.punched_at desc, p.id desc limit :lim offset :off")
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("from", from)
                .setParameter("to", to).setParameter("q", q).setParameter("lim", size)
                .setParameter("off", Paged.boQua(pg, size)).getResultList();
        List<AttendanceViews.LogRow> items = new ArrayList<>();
        for (Object o : rows) {
            Object[] r = (Object[]) o;
            boolean in = "in".equals(r[1]);
            items.add(new AttendanceViews.LogRow(String.valueOf(lng(r[0])), (String) r[1], odt(r[2]), (String) r[3],
                    (String) r[4], String.valueOf(lng(r[5])), (String) r[6], (String) r[7],
                    odt(r[8]).atZoneSameInstant(zone).toLocalDate().toString(), in ? intOrNull(r[9]) : null,
                    in ? null : intOrNull(r[10]), intOrNull(r[11]), Boolean.TRUE.equals(r[12]) ? Boolean.TRUE : null));
        }
        return Paged.of(items, pg, size, total);
    }

    /* ════════════════════════ Shift monitor (UC-NS-27) ════════════════════════ */

    @Transactional(readOnly = true)
    public AttendanceViews.Monitor monitor(String locationId, String dateText) {
        TenantUserPrincipal p = principal();
        long branchId = requireMonitor(p, locationId);
        long tenantId = p.getActiveTenantId();
        ZoneId zone = branchZone(tenantId, branchId);
        LocalDate day = parseDate(dateText, zone);
        OffsetDateTime from = day.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime to = from.plusDays(1);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        // One row per employee with a shift at the club that day; the session is that person's session of the
        // day at any club.
        List<?> shiftRows = em.createNativeQuery("""
                        with s as (
                            select employee_id, min(starts_at) start_at, max(ends_at) end_at
                              from employee_shifts
                             where tenant_id = :t and branch_id = :b and status <> 'cancelled'
                               and starts_at >= :from and starts_at < :to
                             group by employee_id)
                        select e.id, e.employee_code, e.full_name, s.start_at, s.end_at,
                               a.id, a.clock_in_at, a.clock_out_at, a.punch_count, a.late_minutes,
                               a.early_leave_minutes, a.approval_status
                          from s
                          join employees e on e.tenant_id = :t and e.id = s.employee_id
                          left join lateral (
                               select x.* from employee_attendance x
                                where x.tenant_id = :t and x.employee_id = e.id
                                  and x.clock_in_at >= :from and x.clock_in_at < :to
                                order by x.clock_in_at, x.id limit 1) a on true
                         order by s.start_at, e.full_name, e.id""")
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("from", from)
                .setParameter("to", to).getResultList();
        List<AttendanceViews.MonitorRow> onShift = new ArrayList<>();
        Set<Long> withShift = new HashSet<>();
        int onTime = 0, late = 0, leftEarly = 0, missing = 0, notStarted = 0;
        for (Object o : shiftRows) {
            Object[] r = (Object[]) o;
            withShift.add(lng(r[0]));
            OffsetDateTime start = odt(r[3]);
            OffsetDateTime end = odt(r[4]);
            boolean hasSession = r[5] != null;
            Integer lateMinutes = hasSession ? intOrNull(r[9]) : null;
            String status;
            if (!hasSession) status = now.isBefore(start) ? "not_started" : "missing";
            else status = lateMinutes != null && lateMinutes > 0 ? "late" : "on_time";
            // Early leave is only final once the shift is over (the person may still punch again).
            Integer earlyMinutes = hasSession && r[7] != null && !now.isBefore(end) ? intOrNull(r[10]) : null;
            boolean missingClockOut = hasSession && r[7] == null && !now.isBefore(end);
            switch (status) {
                case "not_started" -> notStarted++;
                case "missing" -> missing++;
                case "late" -> late++;
                default -> onTime++;
            }
            if (earlyMinutes != null && earlyMinutes > 0) leftEarly++;
            onShift.add(row(r, start, end, lateMinutes, earlyMinutes, status, missingClockOut));
        }

        // Off shift: a session that started at this club that day without a shift at this club.
        List<?> sessionRows = em.createNativeQuery("""
                        select e.id, e.employee_code, e.full_name, null, null,
                               a.id, a.clock_in_at, a.clock_out_at, a.punch_count, a.late_minutes,
                               a.early_leave_minutes, a.approval_status
                          from employee_attendance a
                          join employees e on e.tenant_id = a.tenant_id and e.id = a.employee_id
                         where a.tenant_id = :t and a.branch_id = :b and a.clock_in_at >= :from and a.clock_in_at < :to
                         order by a.clock_in_at, a.id""")
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("from", from)
                .setParameter("to", to).getResultList();
        List<AttendanceViews.MonitorRow> offShift = new ArrayList<>();
        for (Object o : sessionRows) {
            Object[] r = (Object[]) o;
            if (withShift.contains(lng(r[0]))) continue;
            offShift.add(row(r, null, null, null, null, "off_shift", false));
        }
        return new AttendanceViews.Monitor(day.toString(), String.valueOf(branchId), onShift.size(), onTime, late,
                leftEarly, missing, notStarted, onShift, offShift);
    }

    private static AttendanceViews.MonitorRow row(Object[] r, OffsetDateTime start, OffsetDateTime end,
                                                  Integer lateMinutes, Integer earlyMinutes, String status,
                                                  boolean missingClockOut) {
        boolean hasSession = r[5] != null;
        return new AttendanceViews.MonitorRow(String.valueOf(lng(r[0])), (String) r[1], (String) r[2], start, end,
                hasSession ? String.valueOf(lng(r[5])) : null, odt(r[6]), odt(r[7]),
                hasSession ? intOrNull(r[8]) : null, lateMinutes, earlyMinutes, status, missingClockOut,
                (String) r[11]);
    }

    /** An employee's punches on a day (every club, every source), oldest first. */
    @Transactional(readOnly = true)
    public List<AttendanceViews.Punch> punchesOfDay(String locationId, String employeeIdText, String dateText) {
        TenantUserPrincipal p = principal();
        long branchId = requireMonitor(p, locationId);
        long employeeId = parseId(employeeIdText, "employeeId", "Chọn nhân viên.");
        long tenantId = p.getActiveTenantId();
        ZoneId zone = branchZone(tenantId, branchId);
        OffsetDateTime from = parseDate(dateText, zone).atStartOfDay(zone).toOffsetDateTime();
        return punches(tenantId, employeeId, from);
    }

    private List<AttendanceViews.Punch> punches(long tenantId, long employeeId, OffsetDateTime from) {
        List<?> rows = em.createNativeQuery("""
                        select x.id, x.punched_at, x.source, x.device_ref, x.branch_id, b.name, x.distance_m,
                               x.photo is not null
                          from attendance_punches x
                          left join branches b on b.tenant_id = x.tenant_id and b.id = x.branch_id
                         where x.tenant_id = :t and x.employee_id = :e and x.punched_at >= :from and x.punched_at < :to
                         order by x.punched_at, x.id""")
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("from", from)
                .setParameter("to", from.plusDays(1)).getResultList();
        List<AttendanceViews.Punch> out = new ArrayList<>();
        for (Object o : rows) {
            Object[] r = (Object[]) o;
            out.add(new AttendanceViews.Punch(String.valueOf(lng(r[0])), odt(r[1]), (String) r[2], (String) r[3],
                    String.valueOf(lng(r[4])), (String) r[5], intOrNull(r[6]),
                    Boolean.TRUE.equals(r[7]) ? Boolean.TRUE : null));
        }
        return out;
    }

    /**
     * The employee's own day for "Của tôi" (S-08): shift span, the session folded from every source and the
     * punches. No permission check: the caller passes the signed-in employee only.
     */
    MeViews.MyAttendanceDay dayOf(long tenantId, long employeeId, long homeBranchId, String dateText) {
        ZoneId zone = branchZone(tenantId, homeBranchId);
        LocalDate day = parseDate(dateText, zone);
        OffsetDateTime from = day.atStartOfDay(zone).toOffsetDateTime();
        List<?> shift = em.createNativeQuery("""
                        select min(starts_at), max(ends_at) from employee_shifts
                         where tenant_id = :t and employee_id = :e and status <> 'cancelled'
                           and starts_at >= :from and starts_at < :to""")
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("from", from)
                .setParameter("to", from.plusDays(1)).getResultList();
        Object[] sh = (Object[]) shift.getFirst();
        List<?> session = em.createNativeQuery("""
                        select id, clock_in_at, clock_out_at, late_minutes, early_leave_minutes, approval_status
                          from employee_attendance
                         where tenant_id = :t and employee_id = :e and clock_in_at >= :from and clock_in_at < :to
                         order by clock_in_at, id limit 1""")
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("from", from)
                .setParameter("to", from.plusDays(1)).getResultList();
        Object[] se = session.isEmpty() ? null : (Object[]) session.getFirst();
        return new MeViews.MyAttendanceDay(day.toString(), odt(sh[0]), odt(sh[1]),
                se == null ? null : String.valueOf(lng(se[0])), se == null ? null : odt(se[1]),
                se == null ? null : odt(se[2]), se == null ? null : intOrNull(se[3]),
                se == null ? null : intOrNull(se[4]), se == null ? null : (String) se[5],
                punches(tenantId, employeeId, from));
    }

    private long requireMonitor(TenantUserPrincipal p, String locationId) {
        long branchId = parseId(locationId, "locationId", "Chọn CLB.");
        boolean allowed = permissionEvaluator.hasPermission(p, MaQuyenSrs.ATTENDANCE_MANAGE, branchId);
        if (!allowed) {
            throw new ProblemException(403, "Bạn không có quyền xem chấm công tại CLB này.", null, "PERMISSION_DENIED");
        }
        return branchId;
    }

    /* ════════════════════════ Helpers ════════════════════════ */

    private static TenantUserPrincipal principal() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        return p;
    }

    private static long parseId(String text, String field, String message) {
        if (text == null || text.isBlank()) throw ProblemException.field(400, message, field, message);
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            throw ProblemException.field(400, message, field, message);
        }
    }

    private static LocalDate parseDate(String text, ZoneId zone) {
        if (text == null || text.isBlank()) return LocalDate.now(zone);
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", "date", "Ngày dạng yyyy-MM-dd.");
        }
    }

    private static OffsetDateTime startOfDay(OffsetDateTime at, ZoneId zone) {
        return at.atZoneSameInstant(zone).toLocalDate().atStartOfDay(zone).toOffsetDateTime();
    }

    private ZoneId branchZone(long tenantId, long branchId) {
        List<?> rows = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branchId).getResultList();
        try {
            return rows.isEmpty() || rows.getFirst() == null ? VN : ZoneId.of((String) rows.getFirst());
        } catch (RuntimeException e) {
            return VN;
        }
    }

    private static long lng(Object o) {
        return ((Number) o).longValue();
    }

    private static Long lngOrNull(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static Integer intOrNull(Object o) {
        return o == null ? null : ((Number) o).intValue();
    }

    static OffsetDateTime odt(Object o) {
        if (o == null) return null;
        if (o instanceof OffsetDateTime t) return t;
        if (o instanceof java.time.Instant i) return i.atOffset(ZoneOffset.UTC);
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(ZoneOffset.UTC);
        if (o instanceof java.time.ZonedDateTime z) return z.toOffsetDateTime();
        throw new IllegalStateException("Unexpected time type: " + o.getClass());
    }
}
