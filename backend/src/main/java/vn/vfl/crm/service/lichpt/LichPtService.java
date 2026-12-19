package vn.vfl.crm.service.lichpt;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.service.hr.ProSkillService;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import vn.vfl.crm.service.khuonmat.FaceMatchClient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cụm Lịch PT (SRS PTB-01..09, PTP-01/04): lịch HLV, đặt / đổi / huỷ buổi, check-in, hoàn thành,
 * no-show, override có lý do, và gói PT còn bao nhiêu buổi.
 *
 * <h2>Dữ liệu</h2>
 * Một buổi PT = một {@code sessions} (session_kind = 'pt', capacity 1) + một {@code session_staff}
 * (HLV, staff_role = 'instructor') + một {@code bookings} gắn {@code membership_entitlements}
 * (usage_kind = 'pt') và {@code membership_participants}. Luật thời gian (cần xác nhận, mở check-in,
 * ân hạn, hạn đổi lịch) đọc từ {@code pt_booking_policies} (V29): dòng của CLB đè dòng chung,
 * chưa có dòng nào thì dùng {@link LuatPt#MAC_DINH}.
 *
 * <h2>Vòng đời một buổi (SRS 03_Status Flow)</h2>
 * Đặt → {@code pending} (hoặc {@code confirmed} ngay nếu luật không cần xác nhận) → Xác nhận →
 * {@code confirmed} → Check-in (từ "mở check-in" trước giờ tập tới hết ân hạn) → {@code checked_in}
 * → Hoàn thành → {@code completed}. Đã xác nhận mà quá ân hạn chưa tới → Vắng ({@code no_show}).
 * Hoàn thành CHỈ từ {@code checked_in} (PTB-07); sửa sai đi qua Override.
 *
 * <h2>Trừ buổi</h2>
 * Số buổi KHÔNG lưu ở đâu cả: luôn bằng tổng {@code usage_ledger} (BR-09, BR-13 — không sửa tay
 * số buổi). Đặt lịch giữ chỗ bằng {@code bookings.reserved_units}; hoàn thành, vắng (nếu gói có
 * {@code deduct_no_show_snapshot}) và huỷ muộn (nếu có {@code deduct_late_cancel_snapshot}, quá
 * {@code cancel_cutoff_minutes_snapshot}) ghi một dòng {@code consume}. Override "hoàn buổi" ghi
 * một dòng {@code reversal} rồi tăng {@code consumption_cycle} để lượt sau trừ lại được
 * ({@code uq_usage_booking_cycle}).
 *
 * <h2>Chống trùng</h2>
 * Kiểm trước trong SQL để báo rõ ai trùng; trigger {@code schedule_overlap_guard} (V28) vẫn là
 * chốt cuối — lỗi {@code SLOT_CONFLICT} của nó đổi thành 409. Ca làm ({@code employee_shifts}):
 * nếu HLV có ca trong ngày đó thì giờ đặt phải nằm trong ca; chưa xếp ca thì không chặn. Lịch chặn
 * ({@code employee_busy_blocks}, khai ở Xếp ca / Lịch làm của tôi) là giờ bận: không đặt vào được.
 *
 * <h2>Quyền</h2>
 * <ul>
 *   <li>Xem: {@code MEMBER_VIEW} tại CLB.</li>
 *   <li>Đặt / đổi / huỷ / check-in: {@code ACCESS_CHECKIN} hoặc {@code MEMBER_MANAGE} tại CLB (lễ tân, quản lý).</li>
 *   <li>Xác nhận / hoàn thành / vắng: như trên, hoặc chính HLV của buổi.</li>
 *   <li>Đổi lịch quá hạn đổi lịch: chỉ Quản lý trở lên (ghi rõ trong lý do).</li>
 *   <li>Sửa luật thời gian: CLB — Quản lý trở lên tại CLB; luật chung — ADMIN / DIRECTOR.</li>
 *   <li>Override: vai trò ADMIN / DIRECTOR / MANAGER — có lý do, ghi booking_events (override) và audit_logs.</li>
 * </ul>
 * Không dùng {@code @PreAuthorize}: quyền phụ thuộc CLB của từng buổi.
 *
 * <p>SQL viết native, mốc thời gian lấy ra dạng epoch ms; không bind null (chuỗi rỗng / 0 thay null).
 */
@Service
public class LichPtService {

    /* Mã quyền theo SRS v1.0 (GĐ 1). Vai trò giữ mã cũ (MEMBER_VIEW, ACCESS_CHECKIN, MEMBER_MANAGE)
       vẫn được tính là giữ các mã này — xem MaQuyenSrs — nên không ai mất việc đang làm được. */
    static final String QUYEN_XEM = MaQuyenSrs.BOOKING_VIEW;
    static final String QUYEN_DAT = MaQuyenSrs.BOOKING_CREATE;
    static final String QUYEN_XAC_NHAN = MaQuyenSrs.BOOKING_CONFIRM;
    static final String QUYEN_DOI = MaQuyenSrs.BOOKING_RESCHEDULE;
    static final String QUYEN_HUY = MaQuyenSrs.BOOKING_CANCEL;
    static final String QUYEN_CHECKIN = MaQuyenSrs.CHECKIN_PERFORM;
    static final String QUYEN_OVERRIDE = MaQuyenSrs.PT_SESSION_OVERRIDE;
    static final String QUYEN_LUAT_CHUNG = MaQuyenSrs.SETTINGS_MANAGE;
    /** Trong thời gian chuyển: DB chưa chạy tools/srs_vai_tro_quyen.sql vẫn mở override theo tên vai trò như cũ. */
    static final Set<String> VAI_TRO_OVERRIDE = Set.of("ADMIN", "DIRECTOR", "MANAGER");
    static final Set<String> VAI_TRO_LUAT_CHUNG = Set.of("ADMIN", "DIRECTOR");

    static final Set<String> GIU_CHO = Set.of("pending", "confirmed", "checked_in");
    static final Set<String> TRANG_THAI_OVERRIDE = Set.of("confirmed", "checked_in", "completed", "no_show", "cancelled");

    private static final int LICH_TOI_DA_NGAY = 42;
    private static final int THOI_LUONG_MAC_DINH = 60;
    private static final int THOI_LUONG_TOI_THIEU = 15;

    /**
     * Luật thời gian của buổi PT tại một CLB (bảng {@code pt_booking_policies}).
     *
     * @param canXacNhan  đặt xong ở {@code pending}, cần bấm Xác nhận (PTB-02/03)
     * @param moCheckIn   mở check-in trước giờ tập, phút (PTB-06)
     * @param anHan       ân hạn sau giờ bắt đầu, phút: trong ân hạn còn check-in; quá thì ghi Vắng (PTB-06/08)
     * @param hanDoiLich  hạn đổi lịch trước giờ tập, phút; null = theo hạn huỷ của gói (PTB-04)
     * @param rieng       là dòng riêng của CLB (không phải luật chung / mặc định)
     * @param datTruocNgay RV-T10: đặt lịch xa nhất bao nhiêu ngày tới (PTB-02), mặc định 14
     * @param buoiMoiNgay  RV-T36: tối đa bao nhiêu buổi / ngày / khách (PTB-02), mặc định 5
     * @param truHuyMuon   huỷ muộn có trừ buổi không (V65); null = theo thiết lập của gói
     * @param hanHuy       khi bật trừ: huỷ sát giờ hơn số phút này là huỷ muộn
     * @param minSession   shortest session, minutes (S-12)
     * @param sessionGap   break between two sessions of a coach, minutes (S-12)
     * @param allowOtherCoach false = only the assigned coach, unless the user may override (S-12)
     */
    record LuatPt(boolean canXacNhan, int moCheckIn, int anHan, Integer hanDoiLich, boolean rieng,
                  int datTruocNgay, int buoiMoiNgay, Boolean truHuyMuon, Integer hanHuy,
                  int minSession, int sessionGap, boolean allowOtherCoach) {
        static final int DAT_TRUOC_MAC_DINH = 14;
        static final int BUOI_MOI_NGAY_MAC_DINH = 5;

        /* QĐ12 (họp 15/10): mở check-in 30 phút trước giờ tập, ân hạn 15 phút — theo SRS PTB-06. */
        static final LuatPt MAC_DINH = new LuatPt(true, 30, 15, null, false);

        LuatPt(boolean canXacNhan, int moCheckIn, int anHan, Integer hanDoiLich, boolean rieng) {
            this(canXacNhan, moCheckIn, anHan, hanDoiLich, rieng, DAT_TRUOC_MAC_DINH, BUOI_MOI_NGAY_MAC_DINH,
                    null, null, THOI_LUONG_TOI_THIEU, 0, true);
        }

        /** Length used when the caller gives none: 60 minutes, or the club minimum if longer. */
        int defaultMinutes() {
            return Math.max(THOI_LUONG_MAC_DINH, minSession);
        }

        /** Hạn huỷ đang áp dụng (phút): của CLB khi đã bật trừ buổi, không thì của gói. */
        int hanHuyPhut(int cutoffGoiPhut) {
            return Boolean.TRUE.equals(truHuyMuon) && hanHuy != null ? hanHuy : cutoffGoiPhut;
        }

        boolean truKhiHuyMuon(boolean theoGoi) {
            return truHuyMuon != null ? truHuyMuon : theoGoi;
        }

        /** Mốc không đổi lịch được nữa (ms) — theo luật, hoặc theo hạn huỷ đang áp dụng. */
        long hanDoi(long batDau, int cutoffGoiPhut) {
            return batDau - (long) (hanDoiLich != null ? hanDoiLich : hanHuyPhut(cutoffGoiPhut)) * 60_000L;
        }

        long moCheckInLuc(long batDau) {
            return batDau - moCheckIn * 60_000L;
        }

        long hetAnHanLuc(long batDau) {
            return batDau + anHan * 60_000L;
        }
    }

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final ProSkillService proSkill;

    /* PTP-08: đồng bộ trạng thái Hết buổi ngay sau khi trừ / hoàn buổi (AC-066). Field injection để
       không đổi constructor đang dùng. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LichPtTuDong tuDong;

    /* 31/10 — F0 / FA: luật suất tập thử và đồng bộ lead. Field injection như tuDong. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TapThuF0Fa f0Fa;

    @org.springframework.beans.factory.annotation.Autowired
    private vn.vfl.crm.service.crm.lead.ParqGate parqGate;

    /* PT check-in by camera (sổ lỗi #8). Field injection like tuDong. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private FaceMatchClient faceMatch;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private vn.vfl.crm.service.crm.lead.LeadCommandService leadLenh;

    public LichPtService(PermissionEvaluator permissionEvaluator, AuditService auditService,
                         ProSkillService proSkill) {
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
        this.proSkill = proSkill;
    }

    /* ════════════════════════ Người đang thao tác ════════════════════════ */

    /** tenant, user, nhân viên gắn với user; CLB xem được / đặt được tính theo grant thật. */
    final class Nguoi {
        final TenantUserPrincipal principal;
        final long tenantId;
        final long userId;
        final Long employeeId;
        final Map<Long, String> clbXem = new LinkedHashMap<>();
        private final Map<String, Boolean> quyenCache = new LinkedHashMap<>();

        Nguoi() {
            principal = TenantContext.getCurrentPrincipal();
            if (principal == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
            tenantId = principal.getActiveTenantId();
            userId = principal.getUserId();
            Object emp = em.createNativeQuery("select employee_id from users where tenant_id = :t and id = :u")
                    .setParameter("t", tenantId).setParameter("u", userId)
                    .getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            employeeId = emp == null ? null : ((Number) emp).longValue();
            for (Object row : em.createNativeQuery(
                            "select id, name from branches where tenant_id = :t and is_active order by id")
                    .setParameter("t", tenantId).getResultList()) {
                Object[] r = (Object[]) row;
                long b = ((Number) r[0]).longValue();
                if (permissionEvaluator.hasPermission(principal, QUYEN_XEM, b)) clbXem.put(b, (String) r[1]);
            }
        }

        /** Có mã quyền {@code ma} tại CLB {@code branchId} (đã cache trong một request). */
        boolean co(long branchId, String ma) {
            return quyenCache.computeIfAbsent(branchId + ":" + ma,
                    k -> permissionEvaluator.hasPermission(principal, ma, branchId));
        }

        /** Đặt lịch / điều phối buổi ở CLB (lễ tân, quản lý). */
        boolean datDuoc(long branchId) {
            return co(branchId, QUYEN_DAT);
        }

        boolean overrideDuoc(long branchId) {
            return clbXem.containsKey(branchId)
                    && (co(branchId, QUYEN_OVERRIDE) || VAI_TRO_OVERRIDE.stream().anyMatch(TenantContext::hasRole));
        }

        boolean suaLuatChung() {
            return TenantContext.hasPermission(QUYEN_LUAT_CHUNG)
                    || VAI_TRO_LUAT_CHUNG.stream().anyMatch(TenantContext::hasRole);
        }

        /** Luật theo CLB: dòng của CLB, không có thì dòng chung (key 0), không có nữa thì mặc định. */
        private Map<Long, LuatPt> luatDoc;

        LuatPt luat(long branchId) {
            if (luatDoc == null) luatDoc = docLuat(tenantId);
            LuatPt r = luatDoc.get(branchId);
            return r != null ? r : luatChung();
        }

        LuatPt luatChung() {
            if (luatDoc == null) luatDoc = docLuat(tenantId);
            return luatDoc.getOrDefault(0L, LuatPt.MAC_DINH);
        }

        /** CLB lọc: trống = mọi CLB xem được; CLB không xem được = 404 (không lộ là có). */
        List<Long> clbLoc(String locationId) {
            String s = LeadFlow.trimToNull(locationId);
            if (s == null) {
                if (clbXem.isEmpty()) throw new ProblemException(403, "Bạn chưa có quyền xem lịch PT ở CLB nào.");
                return List.copyOf(clbXem.keySet());
            }
            Long id = LeadFlow.parseIdOrNull(s);
            if (id == null || !clbXem.containsKey(id)) throw ProblemException.notFound("Không tìm thấy CLB.");
            return List.of(id);
        }
    }

    /** Clubs where the current user manages PT (may read customer reviews), and their own employee id. */
    public record ReviewAccess(long tenantId, Set<Long> managedBranchIds, Long employeeId) {}

    @Transactional(readOnly = true)
    public ReviewAccess reviewAccess() {
        Nguoi n = new Nguoi();
        Set<Long> managed = n.clbXem.keySet().stream().filter(n::overrideDuoc)
                .collect(java.util.stream.Collectors.toSet());
        return new ReviewAccess(n.tenantId, managed, n.employeeId);
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    @Transactional(readOnly = true)
    public LichPtViews.DanhMuc danhMuc(String locationId) {
        Nguoi n = new Nguoi();
        List<Long> clb = n.clbLoc(locationId);
        List<LichPtViews.Clb> dsClb = new ArrayList<>();
        clb.forEach(b -> dsClb.add(new LichPtViews.Clb(String.valueOf(b), n.clbXem.get(b))));
        boolean dat = clb.stream().anyMatch(n::datDuoc);
        boolean ovr = clb.stream().anyMatch(n::overrideDuoc);
        boolean motClb = LeadFlow.trimToNull(locationId) != null;
        long b = motClb ? clb.getFirst() : 0L;
        boolean suaLuat = motClb ? n.overrideDuoc(b) : n.suaLuatChung();
        return new LichPtViews.DanhMuc(dsClb, hlv(n.tenantId, clb),
                new LichPtViews.Quyen(dat, ovr, n.employeeId == null ? null : String.valueOf(n.employeeId), suaLuat),
                cauHinhView(motClb ? String.valueOf(b) : null, motClb ? n.luat(b) : n.luatChung()));
    }

    /**
     * Coach card while booking (S-26, GĐ-16): anyone who sees PT bookings at a club where the coach works.
     * Coach outside those clubs → 404, same as an unknown id.
     */
    @Transactional(readOnly = true)
    public LichPtViews.CoachCard coachCard(String coachId) {
        Nguoi n = new Nguoi();
        Long id = LeadFlow.parseIdOrNull(coachId);
        boolean visible = id != null && hlv(n.tenantId, n.clbLoc(null)).stream()
                .anyMatch(h -> h.id().equals(String.valueOf(id)));
        if (!visible) throw ProblemException.notFound("Không tìm thấy HLV.");
        return proSkill.coachCard(n.tenantId, id);
    }

    private static LichPtViews.CauHinh cauHinhView(String locationId, LuatPt l) {
        return new LichPtViews.CauHinh(locationId, locationId != null && l.rieng(), l.canXacNhan(),
                l.moCheckIn(), l.anHan(), l.hanDoiLich(), l.truHuyMuon(), l.hanHuy(),
                l.datTruocNgay(), l.buoiMoiNgay(), l.minSession(), l.sessionGap(), l.allowOtherCoach());
    }

    /**
     * Khung check-in buổi PT tại một CLB, cho màn vào cửa (CHK-10, PTB-06): cùng luật mà
     * {@link #checkIn(String)} dùng, nên quầy không cho vào theo một khung khác màn Lịch PT.
     *
     * @param moTruocPhut mở check-in trước giờ bắt đầu, phút
     * @param anHanPhut   ân hạn sau giờ bắt đầu, phút — trong ân hạn lịch còn chuyển "Khách đã vào"
     */
    public record KhungCheckIn(int moTruocPhut, int anHanPhut) {}

    public KhungCheckIn khungCheckIn(long tenantId, long branchId) {
        Map<Long, LuatPt> luat = docLuat(tenantId);
        LuatPt l = luat.getOrDefault(branchId, luat.getOrDefault(0L, LuatPt.MAC_DINH));
        return new KhungCheckIn(l.moCheckIn(), l.anHan());
    }

    /** Mọi dòng luật của tenant: key = branch_id, 0 = luật chung. */
    private Map<Long, LuatPt> docLuat(long tenantId) {
        Map<Long, LuatPt> out = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select coalesce(branch_id, 0) as clb, require_confirmation, checkin_open_minutes, grace_minutes,
                               coalesce(reschedule_cutoff_minutes, -1) as han_doi, max_advance_days, max_daily_sessions,
                               deduct_late_cancel, late_cancel_cutoff_minutes,
                               coalesce(min_session_minutes, 15), session_gap_minutes, allow_other_coach
                          from pt_booking_policies
                         where tenant_id = :t
                        """)
                .setParameter("t", tenantId).getResultList()) {
            Object[] r = (Object[]) row;
            long b = lng(r[0]);
            int han = ((Number) r[4]).intValue();
            out.put(b, new LuatPt(Boolean.TRUE.equals(r[1]), ((Number) r[2]).intValue(), ((Number) r[3]).intValue(),
                    han < 0 ? null : han, b != 0, ((Number) r[5]).intValue(), ((Number) r[6]).intValue(),
                    (Boolean) r[7], r[8] == null ? null : ((Number) r[8]).intValue(),
                    ((Number) r[9]).intValue(), ((Number) r[10]).intValue(), Boolean.TRUE.equals(r[11])));
        }
        return out;
    }

    private List<LichPtViews.Hlv> hlv(long tenantId, List<Long> clb) {
        Map<Long, String> ten = new LinkedHashMap<>();
        Map<Long, Set<String>> noi = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery(SQL_HLV)
                .setParameter("t", tenantId).setParameter("clb", clb).getResultList()) {
            Object[] r = (Object[]) row;
            long id = ((Number) r[0]).longValue();
            ten.put(id, (String) r[1]);
            noi.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(String.valueOf(((Number) r[2]).longValue()));
        }
        List<LichPtViews.Hlv> out = new ArrayList<>();
        ten.forEach((id, t) -> out.add(new LichPtViews.Hlv(String.valueOf(id), t, List.copyOf(noi.get(id)))));
        out.sort(Comparator.comparing(LichPtViews.Hlv::hoTen, Comparator.nullsLast(String::compareTo)));
        return out;
    }

    /**
     * HLV: vị trí PT / Giáo viên còn hiệu lực, hoặc vai trò COACH tại CLB (hay cả đơn vị → CLB nhà).
     * Cột: id, full_name, branch_id. Tham số :t, :clb. Lớp nhóm dùng chung định nghĩa này.
     */
    public static final String SQL_HLV = """
            select e.id, e.full_name, x.branch_id
              from employees e
              join (
                    select ejr.employee_id, ejr.branch_id
                      from employee_job_roles ejr
                      join job_roles jr on jr.id = ejr.job_role_id
                     where ejr.tenant_id = :t and jr.code in ('PT', 'GIAO_VIEN')
                       and ejr.valid_from <= current_date
                       and (ejr.valid_to is null or ejr.valid_to >= current_date)
                    union
                    select u.employee_id, ubr.branch_id
                      from user_branch_roles ubr
                      join users u on u.id = ubr.user_id
                      join app_roles r on r.id = ubr.role_id
                     where ubr.tenant_id = :t and r.code = 'COACH' and u.is_active and u.employee_id is not null
                    union
                    select u.employee_id, e2.home_branch_id
                      from tenant_user_roles tur
                      join users u on u.id = tur.user_id
                      join app_roles r on r.id = tur.role_id
                      join employees e2 on e2.id = u.employee_id
                     where tur.tenant_id = :t and r.code = 'COACH' and u.is_active
                   ) x on x.employee_id = e.id
             where e.tenant_id = :t
               and e.employment_status in ('active', 'on_leave')
               and x.branch_id in (:clb)
             order by e.full_name, e.id
            """;

    /* ════════════════════════ Khung trống (PTB-01) ════════════════════════ */

    private static final int KHUNG_TOI_DA_NGAY = 14;
    private static final int KHUNG_TOI_DA = 1000;
    private static final long BUOC_MS = 30 * 60_000L;

    /**
     * Khung giờ trống của HLV ở một CLB (SRS PTB-01 / STF-03 "các khung giờ trống"): lấy ca làm của
     * HLV ở CLB (Xếp ca / Lịch làm của tôi), cắt theo giờ hoạt động CLB, trừ mọi việc bận (buổi tập
     * khác, hẹn tư vấn, nghỉ phép đã duyệt, lịch chặn) và giờ đã qua; trả các khung dài
     * {@code thoiLuong} phút, bắt đầu theo bước 30 phút. Ngày HLV chưa có ca ở CLB không tính khung
     * (liệt kê ở {@code chuaXepCa}). Không có khung nào → {@code ma = NO_AVAILABLE_SLOT}.
     */
    @Transactional(readOnly = true)
    public LichPtViews.KetQuaKhungTrong khungTrong(String locationId, String hlvId, String tuNgay, String denNgay,
                                                   Integer thoiLuong) {
        Nguoi n = new Nguoi();
        Long b = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(locationId));
        if (b == null) throw ProblemException.field(400, "Chọn một CLB.", "locationId", "Chọn một CLB để tìm khung trống.");
        if (!n.clbXem.containsKey(b)) throw new ProblemException(404, "Không tìm thấy CLB.", null, "INVALID_CLUB");
        ZoneId z = zoneCua(n.tenantId, b);
        LocalDate homNay = LocalDate.now(z);
        LocalDate tu = ngay(tuNgay, "tuNgay", homNay);
        LocalDate den = ngay(denNgay, "denNgay", tu.plusDays(6));
        if (tu.isAfter(den)) throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "denNgay", "Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        if (ChronoUnit.DAYS.between(tu, den) >= KHUNG_TOI_DA_NGAY) {
            throw ProblemException.field(400, "Khoảng ngày quá dài.", "denNgay", "Tìm tối đa " + KHUNG_TOI_DA_NGAY + " ngày một lần.");
        }
        LuatPt luat = n.luat(b);
        int tl = thoiLuong == null ? luat.defaultMinutes() : thoiLuong;
        if (tl < 15 || tl > 240) throw ProblemException.field(400, "Thời lượng không hợp lệ.", "thoiLuong", "Từ 15 đến 240 phút.");
        long tlMs = tl * 60_000L;

        long loc = idLoc(hlvId);
        List<LichPtViews.Hlv> ds = new ArrayList<>();
        for (LichPtViews.Hlv h : hlv(n.tenantId, List.of(b))) {
            if (loc == 0 || Long.parseLong(h.id()) == loc) ds.add(h);
        }
        if (loc != 0 && ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy HLV ở CLB này.");
        if (ds.isEmpty()) return new LichPtViews.KetQuaKhungTrong(String.valueOf(b), tl, List.of(), List.of(), "NO_AVAILABLE_SLOT");
        List<Long> ids = ds.stream().map(h -> Long.valueOf(h.id())).toList();
        OffsetDateTime tuLuc = tu.atStartOfDay(z).toOffsetDateTime();
        OffsetDateTime denLuc = den.plusDays(1).atStartOfDay(z).toOffsetDateTime();

        Map<Long, List<long[]>> ca = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select es.employee_id,
                               cast(floor(extract(epoch from es.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from es.ends_at) * 1000) as bigint)
                          from employee_shifts es
                         where es.tenant_id = :t and es.branch_id = :b and es.status <> 'cancelled'
                           and es.starts_at < :den and es.ends_at > :tu and es.employee_id in (:ids)
                         order by es.starts_at
                        """)
                .setParameter("t", n.tenantId).setParameter("b", b).setParameter("tu", tuLuc).setParameter("den", denLuc)
                .setParameter("ids", ids).getResultList()) {
            Object[] r = (Object[]) row;
            ca.computeIfAbsent(lng(r[0]), k -> new ArrayList<>()).add(new long[]{lng(r[1]), lng(r[2])});
        }
        Map<Long, List<long[]>> ban = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select ss.employee_id, cast(floor(extract(epoch from s.starts_at) * 1000) as bigint) - :gapMs,
                               cast(floor(extract(epoch from s.ends_at) * 1000) as bigint) + :gapMs
                          from session_staff ss join sessions s on s.id = ss.session_id
                         where ss.tenant_id = :t and s.status <> 'cancelled' and s.starts_at < :den and s.ends_at > :tu
                           and ss.employee_id in (:ids)
                        union all
                        select a.employee_id, cast(floor(extract(epoch from a.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from a.ends_at) * 1000) as bigint)
                          from consultation_appointments a
                         where a.tenant_id = :t and a.status in ('scheduled', 'arrived') and a.starts_at < :den and a.ends_at > :tu
                           and a.employee_id in (:ids)
                        union all
                        select l.employee_id, cast(floor(extract(epoch from l.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from l.ends_at) * 1000) as bigint)
                          from leave_requests l
                         where l.tenant_id = :t and l.status = 'approved' and l.starts_at < :den and l.ends_at > :tu
                           and l.employee_id in (:ids)
                        union all
                        select k.employee_id, cast(floor(extract(epoch from k.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from k.ends_at) * 1000) as bigint)
                          from employee_busy_blocks k
                         where k.tenant_id = :t and k.status = 'active' and k.starts_at < :den and k.ends_at > :tu
                           and k.employee_id in (:ids)
                        """)
                .setParameter("t", n.tenantId).setParameter("tu", tuLuc).setParameter("den", denLuc)
                .setParameter("ids", ids).setParameter("gapMs", luat.sessionGap() * 60_000L).getResultList()) {
            Object[] r = (Object[]) row;
            ban.computeIfAbsent(lng(r[0]), k -> new ArrayList<>()).add(new long[]{lng(r[1]), lng(r[2])});
        }
        Map<Integer, Object[]> gioCua = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select day_of_week, is_closed, cast(opens_at as varchar), cast(closes_at as varchar), closes_next_day
                          from branch_operating_hours where tenant_id = :t and branch_id = :b
                        """)
                .setParameter("t", n.tenantId).setParameter("b", b).getResultList()) {
            Object[] r = (Object[]) row;
            gioCua.put(((Number) r[0]).intValue(), r);
        }

        long bayGio = System.currentTimeMillis();
        List<LichPtViews.KhungTrong> khung = new ArrayList<>();
        List<LichPtViews.NgayChuaCa> chuaCa = new ArrayList<>();
        for (LichPtViews.Hlv h : ds) {
            long e = Long.parseLong(h.id());
            List<long[]> banH = new ArrayList<>(ban.getOrDefault(e, List.of()));
            banH.sort(Comparator.comparingLong(x -> x[0]));
            for (LocalDate d = tu; !d.isAfter(den); d = d.plusDays(1)) {
                long dau = d.atStartOfDay(z).toInstant().toEpochMilli();
                long cuoi = d.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli();
                List<long[]> caNgay = new ArrayList<>();
                for (long[] c : ca.getOrDefault(e, List.of())) if (c[0] >= dau && c[0] < cuoi) caNgay.add(c);
                if (caNgay.isEmpty()) {
                    chuaCa.add(new LichPtViews.NgayChuaCa(h.id(), d.toString()));
                    continue;
                }
                long[] mo = khungGioCua(gioCua.get(d.getDayOfWeek().getValue()), d, z);
                for (long[] c : caNgay) {
                    long a = c[0], bEnd = c[1];
                    if (mo != null) {
                        a = Math.max(a, mo[0]);
                        bEnd = Math.min(bEnd, mo[1]);
                    }
                    a = Math.max(a, bayGio);
                    for (long[] tr : tru(a, bEnd, banH)) {
                        /* Bắt đầu theo lưới 30 phút tính từ nửa đêm giờ CLB. */
                        long s = dau + ((tr[0] - dau + BUOC_MS - 1) / BUOC_MS) * BUOC_MS;
                        for (; s + tlMs <= tr[1] && khung.size() < KHUNG_TOI_DA; s += BUOC_MS) {
                            khung.add(new LichPtViews.KhungTrong(h.id(), h.hoTen(), d.toString(), isoMs(s), isoMs(s + tlMs)));
                        }
                    }
                }
            }
        }
        return new LichPtViews.KetQuaKhungTrong(String.valueOf(b), tl, khung, chuaCa, khung.isEmpty() ? "NO_AVAILABLE_SLOT" : null);
    }

    /** Giờ mở cửa của ngày (ms) theo branch_operating_hours; null = chưa khai (không cắt); [0,0] = CLB nghỉ. */
    private static long[] khungGioCua(Object[] r, LocalDate d, ZoneId z) {
        if (r == null) return null;
        if (Boolean.TRUE.equals(r[1]) || r[2] == null || r[3] == null) return new long[]{0L, 0L};
        long mo = d.atTime(LocalTime.parse((String) r[2])).atZone(z).toInstant().toEpochMilli();
        long dong = (Boolean.TRUE.equals(r[4]) ? d.plusDays(1) : d).atTime(LocalTime.parse((String) r[3])).atZone(z).toInstant().toEpochMilli();
        return new long[]{mo, dong};
    }

    /** [a, b) trừ các khoảng bận (đã sắp theo đầu). */
    static List<long[]> tru(long a, long b, List<long[]> ban) {
        List<long[]> out = new ArrayList<>();
        long cur = a;
        for (long[] x : ban) {
            if (x[1] <= cur) continue;
            if (x[0] >= b) break;
            if (x[0] > cur) out.add(new long[]{cur, Math.min(x[0], b)});
            cur = Math.max(cur, x[1]);
            if (cur >= b) break;
        }
        if (cur < b) out.add(new long[]{cur, b});
        return out;
    }

    /** Lịch trong [tuNgay, denNgay] (hai đầu tính cả, giờ CLB): buổi PT, ca làm, việc bận khác. */
    @Transactional(readOnly = true)
    public LichPtViews.Lich lich(String tuNgay, String denNgay, String locationId, String hlvId) {
        Nguoi n = new Nguoi();
        List<Long> clb = n.clbLoc(locationId);
        ZoneId zone = zoneCua(n.tenantId, clb.size() == 1 ? clb.getFirst() : 0L);
        LocalDate homNay = LocalDate.now(zone);
        LocalDate tu = ngay(tuNgay, "tuNgay", homNay);
        LocalDate den = ngay(denNgay, "denNgay", tu.plusDays(6));
        if (tu.isAfter(den)) {
            throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "denNgay", "Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        }
        if (ChronoUnit.DAYS.between(tu, den) >= LICH_TOI_DA_NGAY) {
            throw ProblemException.field(400, "Khoảng ngày quá dài.", "denNgay", "Xem tối đa " + LICH_TOI_DA_NGAY + " ngày một lần.");
        }
        OffsetDateTime tuLuc = tu.atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime denLuc = den.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
        long hlv = idLoc(hlvId);

        List<LichPtViews.BuoiPt> buoi = buoi(n, " and s.starts_at >= :tu and s.starts_at < :den and s.branch_id in (:clb)"
                        + " and (:hlv = 0 or hlv.id = :hlv)",
                Map.of("tu", tuLuc, "den", denLuc, "clb", clb, "hlv", hlv));

        Set<Long> hlvClb = new LinkedHashSet<>();
        hlv(n.tenantId, clb).forEach(h -> hlvClb.add(Long.valueOf(h.id())));

        List<LichPtViews.Khoang> ca = new ArrayList<>();
        for (Object row : em.createNativeQuery(SQL_CA)
                .setParameter("t", n.tenantId).setParameter("tu", tuLuc).setParameter("den", denLuc)
                .setParameter("clb", clb).setParameter("hlv", hlv).getResultList()) {
            Object[] r = (Object[]) row;
            ca.add(new LichPtViews.Khoang(String.valueOf(lng(r[0])), "ca", isoMs(r[1]), isoMs(r[2]),
                    String.valueOf(lng(r[3])), null));
        }
        List<LichPtViews.Khoang> ban = new ArrayList<>();
        for (Object row : em.createNativeQuery(SQL_BAN)
                .setParameter("t", n.tenantId).setParameter("tu", tuLuc).setParameter("den", denLuc)
                .setParameter("hlv", hlv).getResultList()) {
            Object[] r = (Object[]) row;
            Long e = lng(r[0]);
            if (!hlvClb.contains(e)) continue;
            ban.add(new LichPtViews.Khoang(String.valueOf(e), (String) r[1], isoMs(r[2]), isoMs(r[3]),
                    r[4] == null ? null : String.valueOf(lng(r[4])), (String) r[5]));
        }
        return new LichPtViews.Lich(buoi, ca, ban, openingHours(n.tenantId, clb, tu, den));
    }

    /** Opening hours of each club for each day in [from, to] (club time zone); clubs without hours are left out. */
    private List<LichPtViews.OpeningHours> openingHours(long tenantId, List<Long> clubs, LocalDate from, LocalDate to) {
        Map<Long, Map<Integer, Object[]>> byClub = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select branch_id, day_of_week, is_closed, cast(opens_at as varchar), cast(closes_at as varchar),
                               closes_next_day
                          from branch_operating_hours where tenant_id = :t and branch_id in (:clb)
                        """)
                .setParameter("t", tenantId).setParameter("clb", clubs).getResultList()) {
            Object[] r = (Object[]) row;
            byClub.computeIfAbsent(lng(r[0]), k -> new LinkedHashMap<>())
                    .put(((Number) r[1]).intValue(), Arrays.copyOfRange(r, 1, r.length));
        }
        List<LichPtViews.OpeningHours> out = new ArrayList<>();
        byClub.forEach((club, days) -> {
            ZoneId z = zoneCua(tenantId, club);
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                long[] open = khungGioCua(days.get(d.getDayOfWeek().getValue()), d, z);
                if (open == null) continue;
                boolean closed = open[0] == 0L && open[1] == 0L;
                out.add(new LichPtViews.OpeningHours(String.valueOf(club), d.toString(),
                        closed ? null : isoMs(open[0]), closed ? null : isoMs(open[1]), closed));
            }
        });
        return out;
    }

    private static final String SQL_CA = """
            select es.employee_id,
                   cast(floor(extract(epoch from es.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from es.ends_at) * 1000) as bigint) as ket_thuc,
                   es.branch_id
              from employee_shifts es
             where es.tenant_id = :t and es.status <> 'cancelled'
               and es.starts_at < :den and es.ends_at > :tu
               and es.branch_id in (:clb)
               and (:hlv = 0 or es.employee_id = :hlv)
             order by es.starts_at
            """;

    /** Việc bận khác của nhân viên: hẹn tư vấn, nghỉ phép đã duyệt, buổi không phải PT (lớp…), lịch chặn. */
    private static final String SQL_BAN = """
            select a.employee_id, 'tu-van' as loai,
                   cast(floor(extract(epoch from a.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from a.ends_at) * 1000) as bigint) as ket_thuc,
                   a.branch_id, cast(null as varchar) as ghi_chu
              from consultation_appointments a
             where a.tenant_id = :t and a.status in ('scheduled', 'arrived')
               and a.starts_at < :den and a.ends_at > :tu
               and (:hlv = 0 or a.employee_id = :hlv)
            union all
            select l.employee_id, 'nghi',
                   cast(floor(extract(epoch from l.starts_at) * 1000) as bigint),
                   cast(floor(extract(epoch from l.ends_at) * 1000) as bigint),
                   cast(null as bigint), l.leave_type
              from leave_requests l
             where l.tenant_id = :t and l.status = 'approved'
               and l.starts_at < :den and l.ends_at > :tu
               and (:hlv = 0 or l.employee_id = :hlv)
            union all
            select ss.employee_id, 'lop',
                   cast(floor(extract(epoch from s.starts_at) * 1000) as bigint),
                   cast(floor(extract(epoch from s.ends_at) * 1000) as bigint),
                   s.branch_id, s.name
              from sessions s
              join session_staff ss on ss.session_id = s.id
             where s.tenant_id = :t and s.session_kind <> 'pt' and s.status <> 'cancelled'
               and s.starts_at < :den and s.ends_at > :tu
               and (:hlv = 0 or ss.employee_id = :hlv)
            union all
            select k.employee_id, 'chan',
                   cast(floor(extract(epoch from k.starts_at) * 1000) as bigint),
                   cast(floor(extract(epoch from k.ends_at) * 1000) as bigint),
                   k.branch_id, case when k.is_private then cast(null as varchar) else cast(k.reason as varchar) end
              from employee_busy_blocks k
             where k.tenant_id = :t and k.status = 'active'
               and k.starts_at < :den and k.ends_at > :tu
               and (:hlv = 0 or k.employee_id = :hlv)
            """;

    /** Buổi PT theo điều kiện thêm ({@code where} bắt đầu bằng " and ..."). */
    private List<LichPtViews.BuoiPt> buoi(Nguoi n, String where, Map<String, Object> params) {
        Query q = em.createNativeQuery(SQL_BUOI + where + " order by s.starts_at, b.id");
        q.setParameter("t", n.tenantId);
        params.forEach(q::setParameter);
        long bayGio = System.currentTimeMillis();
        List<LichPtViews.BuoiPt> out = new ArrayList<>();
        Map<Long, ZoneId> zones = new HashMap<>();
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            long branch = lng(r[12]);
            if (!n.clbXem.containsKey(branch)) continue;
            boolean dat = n.datDuoc(branch);
            boolean laTapThu = Boolean.TRUE.equals(r[17]);
            boolean khongGioiHan = Boolean.TRUE.equals(r[20]);
            Long hlv = lng(r[2]);
            Integer conLai = r[9] == null || khongGioiHan ? null : (int) (lng(r[21]) - lng(r[22]));
            String trangThai = (String) r[16];
            long batDau = lng(r[14]);
            long ketThuc = lng(r[15]);
            boolean laHlv = n.employeeId != null && n.employeeId.equals(hlv);
            LuatPt luat = n.luat(branch);
            int cutoffGoi = r[25] == null ? 0 : ((Number) r[25]).intValue();
            boolean cho = "pending".equals(trangThai) || "confirmed".equals(trangThai);
            long hetNgay = endOfDay(batDau, zones.computeIfAbsent(branch, br -> zoneCua(n.tenantId, br)));
            out.add(new LichPtViews.BuoiPt(
                    String.valueOf(lng(r[0])), String.valueOf(lng(r[1])),
                    hlv == null ? null : String.valueOf(hlv), (String) r[3],
                    String.valueOf(lng(r[4])), (String) r[5], dat ? (String) r[6] : null, (String) r[7],
                    r[8] == null ? null : String.valueOf(lng(r[8])), (String) r[10],
                    r[9] == null ? null : String.valueOf(lng(r[9])), (String) r[11],
                    String.valueOf(branch), (String) r[13],
                    isoMs(batDau), isoMs(ketThuc),
                    trangThai, laTapThu, (String) r[18],
                    Boolean.TRUE.equals(r[19]), conLai,
                    isoMs(r[23]), isoMs(r[24]),
                    /* 31/10: buổi tập thử F0 / FA thao tác ngay ở Lịch PT như buổi trong gói (không trừ buổi). */
                    thaoTac(trangThai, batDau, ketThuc, bayGio, dat, laHlv,
                            n.overrideDuoc(branch), luat, luat.hanDoi(batDau, cutoffGoi), hetNgay),
                    cho ? isoMs(hetNgay) : null,
                    cho ? isoMs(luat.hanDoi(batDau, cutoffGoi)) : null,
                    laTapThu ? (r[27] != null && ((Number) r[27]).intValue() == 2 ? "fa" : "f0")
                            : "tang".equals(r[26]) || "foc".equals(r[26]) ? (String) r[26] : "goi",
                    r[28] == null ? null : String.valueOf(lng(r[28])),
                    laTapThu ? (r[29] != null ? "hoi-vien" : r[28] != null ? "lead" : null) : null,
                    (String) r[30], isoMs(r[31])));
        }
        return out;
    }

    /**
     * Nút được phép — cùng luật với các lệnh ghi bên dưới. {@code hanDoi}: mốc hết hạn đổi lịch (ms).
     * {@code endOfDay}: hết ngày của buổi theo giờ CLB — lễ tân check-in tay được tới mốc này (sổ lỗi #8).
     */
    static List<String> thaoTac(String tt, long batDau, long ketThuc, long bayGio,
                                boolean dat, boolean laHlv, boolean override, LuatPt luat, long hanDoi, long endOfDay) {
        List<String> out = new ArrayList<>();
        boolean choXacNhan = "pending".equals(tt);
        boolean daXacNhan = "confirmed".equals(tt);
        boolean cho = choXacNhan || daXacNhan;
        if ((dat || laHlv) && choXacNhan && bayGio < ketThuc) out.add("xac-nhan");
        if (dat && cho && batDau > bayGio && (bayGio < hanDoi || override)) out.add("doi-lich");
        if (dat && (choXacNhan || (daXacNhan && batDau > bayGio))) out.add("huy");
        if (dat && daXacNhan && bayGio >= luat.moCheckInLuc(batDau) && bayGio < endOfDay) {
            out.add("check-in");
        }
        /* Phản hồi 30/10: buổi 60' mà mới vào vài phút đã bấm Hoàn thành được (trước đây mở từ 15' TRƯỚC
           giờ bắt đầu). Nay chỉ mở khi buổi đã hết giờ (ends_at) — trừ buổi khi buổi tập thật sự xong.
           Kết thúc sớm vì lý do đặc biệt thì Quản lý dùng override (có lý do + audit). */
        if ((dat || laHlv) && "checked_in".equals(tt) && bayGio >= ketThuc) {
            out.add("hoan-thanh");
        }
        if ((dat || laHlv) && daXacNhan && bayGio > luat.hetAnHanLuc(batDau)) out.add("vang");
        if (override) out.add("override");
        return out;
    }

    private static final String SQL_BUOI = """
            select b.id, s.id as session_id, hlv.id as hlv_id, hlv.full_name as hlv_ten,
                   c.id as khach_id, c.full_name as khach_ten, c.phone, c.customer_code,
                   m.id as membership_id, e.id as entitlement_id, m.membership_no, st.name as dich_vu,
                   s.branch_id, br.name as branch_name,
                   cast(floor(extract(epoch from s.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from s.ends_at) * 1000) as bigint) as ket_thuc,
                   b.status, b.is_trial, coalesce(b.cancel_reason, b.notes) as ghi_chu,
                   exists (select 1 from usage_ledger u
                            where u.booking_id = b.id and u.entry_type = 'consume'
                              and u.booking_cycle = b.consumption_cycle
                              and not exists (select 1 from usage_ledger r where r.reverses_entry_id = u.id)) as da_tru,
                   coalesce(e.is_unlimited, false) as khong_gioi_han,
                   (select coalesce(sum(u.delta_units), 0) from usage_ledger u where u.entitlement_id = e.id) as so_du,
                   (select coalesce(sum(b2.reserved_units), 0) from bookings b2
                     where b2.entitlement_id = e.id and b2.status in ('pending', 'confirmed', 'checked_in')) as dang_giu,
                   cast(floor(extract(epoch from b.checked_in_at) * 1000) as bigint) as check_in_luc,
                   cast(floor(extract(epoch from b.completed_at) * 1000) as bigint) as xong_luc,
                   coalesce(m.cancel_cutoff_minutes_snapshot, 0) as cancel_cutoff,
                   b.loai_buoi, b.trial_session_no, b.lead_id, b.trial_customer_type, b.trial_code,
                   (select cast(floor(extract(epoch from r.confirmed_at) * 1000) as bigint) from pt_session_reviews r
                     where r.booking_id = b.id) as customer_confirmed_at
              from bookings b
              join sessions s on s.id = b.session_id
              join customers c on c.id = b.customer_id
              join branches br on br.id = s.branch_id
              left join membership_entitlements e on e.id = b.entitlement_id
              left join memberships m on m.id = e.membership_id
              left join service_types st on st.id = s.service_type_id
              left join lateral (
                    select e2.id, e2.full_name
                      from session_staff ss
                      join employees e2 on e2.id = ss.employee_id
                     where ss.session_id = s.id
                     order by ss.id
                     limit 1) hlv on true
             where b.tenant_id = :t and s.session_kind = 'pt'
            """;

    /** Gói PT: quyền lợi usage_kind = 'pt' của các gói còn dùng (hoặc mọi gói khi tatCa). */
    @Transactional(readOnly = true)
    public List<LichPtViews.GoiPt> goiPt(String locationId, String search, String hlvId, boolean tatCa) {
        Nguoi n = new Nguoi();
        List<Long> clb = n.clbLoc(locationId);
        String q = LeadFlow.trimToNull(search);
        return goi(n, " and (:hlv = 0 or tr.employee_id = :hlv)"
                        + " and (:tatCa = 1 or m.status in ('active', 'frozen', 'scheduled'))"
                        + " and (:q = '' or vfl_fold(c.full_name) like vfl_fold(:qa) or c.phone like :qa"
                        + "      or lower(c.customer_code) like :qa or lower(m.membership_no) like :qa)"
                        + " and (o.branch_id in (:clb) or exists (select 1 from membership_branch_access mba"
                        + "      where mba.membership_id = m.id and mba.branch_id in (:clb)))",
                Map.of("hlv", idLoc(hlvId), "tatCa", tatCa ? 1 : 0, "q", q == null ? "" : q,
                        "qa", "%" + (q == null ? "" : q.toLowerCase()) + "%", "clb", clb));
    }

    private List<LichPtViews.GoiPt> goi(Nguoi n, String where, Map<String, Object> params) {
        Query query = em.createNativeQuery(SQL_GOI + where + " order by m.valid_until nulls last, c.full_name, e.id limit 500");
        query.setParameter("t", n.tenantId);
        params.forEach(query::setParameter);
        long bayGio = System.currentTimeMillis();
        List<LichPtViews.GoiPt> out = new ArrayList<>();
        for (Object row : query.getResultList()) {
            Object[] r = (Object[]) row;
            long branch = lng(r[20]);
            boolean khongGioiHan = Boolean.TRUE.equals(r[10]);
            int soDu = lng(r[13]).intValue();
            int daDung = lng(r[14]).intValue();
            int dangGiu = lng(r[15]).intValue();
            int moiBuoi = lng(r[12]).intValue();
            Long hetHan = lng(r[17]);
            Integer khaDung = khongGioiHan ? null : soDu - dangGiu;
            boolean datDuoc = "active".equals(r[3]) && (hetHan == null || hetHan > bayGio)
                    && (khongGioiHan || khaDung >= moiBuoi);
            boolean xemSo = n.datDuoc(branch);
            out.add(new LichPtViews.GoiPt(
                    String.valueOf(lng(r[0])), String.valueOf(lng(r[1])), (String) r[2], (String) r[3],
                    String.valueOf(lng(r[4])), (String) r[5], xemSo ? (String) r[6] : null, (String) r[7],
                    String.valueOf(lng(r[8])), (String) r[9],
                    khongGioiHan, r[11] == null ? null : ((Number) r[11]).intValue(),
                    daDung, dangGiu, khongGioiHan ? null : soDu, khaDung, moiBuoi,
                    isoMs(r[16]), isoMs(hetHan),
                    r[18] == null ? null : String.valueOf(lng(r[18])), (String) r[19],
                    String.valueOf(branch), (String) r[21],
                    lng(r[22]).intValue(), datDuoc,
                    lng(r[23]).intValue() > 0 ? lng(r[23]).intValue() : null,
                    lng(r[23]).intValue() > 0 ? Math.max(0, lng(r[23]).intValue() - lng(r[24]).intValue()) : null,
                    (String) r[25]));
        }
        return out;
    }

    /**
     * Buổi tặng đã dùng / đang giữ của quyền lợi {@code e.id}: buổi tặng đang chờ giữ chỗ + buổi tặng đã trừ
     * (chưa hoàn). SRS v2.2 — loại hình "buổi tặng" trừ vào số buổi tặng (bonus) của gói.
     */
    private static final String SQL_TANG_DA_DUNG = """
            (coalesce((select sum(b.reserved_units) from bookings b where b.entitlement_id = e.id and b.loai_buoi = 'tang'
                         and b.status in ('pending', 'confirmed', 'checked_in')), 0)
             + coalesce((select -sum(u.delta_units) from usage_ledger u join bookings b on b.id = u.booking_id
                          where b.entitlement_id = e.id and b.loai_buoi = 'tang' and u.entry_type = 'consume'
                            and not exists (select 1 from usage_ledger r where r.reverses_entry_id = u.id)), 0))""";

    /** Mỗi dòng = (quyền lợi PT, người sử dụng). Quyền lợi chia chung (participant_id null) ra một dòng mỗi người. */
    private static final String SQL_GOI = """
            select e.id as entitlement_id, m.id as membership_id, m.membership_no, m.status,
                   c.id as khach_id, c.full_name, c.phone, c.customer_code,
                   p.id as participant_id, st.name as dich_vu,
                   e.is_unlimited, e.initial_units_snapshot, e.units_per_use,
                   coalesce(led.so_du, 0) as so_du, coalesce(led.da_dung, 0) as da_dung,
                   coalesce(giu.n, 0) as dang_giu,
                   cast(floor(extract(epoch from m.valid_from) * 1000) as bigint) as hieu_luc_tu,
                   cast(floor(extract(epoch from m.valid_until) * 1000) as bigint) as het_han,
                   tr.employee_id as hlv_id, tr.full_name as hlv_ten,
                   o.branch_id, br.name as branch_name,
                   coalesce(sap.n, 0) as buoi_sap_toi,
                   coalesce(tg.tang, 0) as buoi_tang, coalesce(tg.da_dung, 0) as buoi_tang_da_dung,
                   oi.description_snapshot as ten_goi
              from membership_entitlements e
              join memberships m on m.id = e.membership_id
              join order_items oi on oi.id = m.order_item_id
              join orders o on o.id = oi.order_id
              join branches br on br.id = o.branch_id
              join membership_participants p on p.membership_id = m.id
                   and (e.participant_id is null or p.id = e.participant_id)
                   and (p.valid_until is null or p.valid_until > now())
              join customers c on c.id = coalesce(p.customer_id, o.customer_id)
              join service_types st on st.id = e.service_type_id
              left join lateral (
                    select sum(u.delta_units) as so_du,
                           coalesce(-sum(u.delta_units) filter (where u.entry_type = 'consume'), 0)
                         - coalesce(sum(u.delta_units) filter (where u.entry_type = 'reversal' and r.entry_type = 'consume'), 0) as da_dung
                      from usage_ledger u
                      left join usage_ledger r on r.id = u.reverses_entry_id
                     where u.entitlement_id = e.id) led on true
              left join lateral (
                    select sum(b.reserved_units) as n from bookings b
                     where b.entitlement_id = e.id and b.status in ('pending', 'confirmed', 'checked_in')) giu on true
              left join lateral (
                    select count(*) as n from bookings b join sessions s on s.id = b.session_id
                     where b.entitlement_id = e.id and b.customer_id = c.id
                       and b.status in ('pending', 'confirmed') and s.starts_at > now()) sap on true
              left join lateral (
                    select msa.employee_id, emp.full_name
                      from membership_staff_assignments msa
                      join employees emp on emp.id = msa.employee_id
                     where msa.membership_id = m.id and msa.assignment_role = 'trainer'
                       and msa.valid_from <= now() and (msa.valid_until is null or msa.valid_until > now())
                     order by msa.valid_from desc, msa.id desc
                     limit 1) tr on true
              left join lateral (
                    select (select coalesce(sum(u.delta_units), 0) from usage_ledger u
                             where u.entitlement_id = e.id and u.entry_type = 'bonus') as tang,
                           """ + SQL_TANG_DA_DUNG + """
                           as da_dung) tg on true
             where e.tenant_id = :t and e.usage_kind = 'pt'
            """;


    /** Mini App: gói PT còn dùng của MỘT khách, trong các CLB người gọi xem được. Lọc trong SQL (không dính trần 500 dòng). */
    @Transactional(readOnly = true)
    public List<LichPtViews.GoiPt> goiCuaKhach(long khachId) {
        Nguoi n = new Nguoi();
        return goi(n, " and c.id = :c and m.status in ('active', 'frozen', 'scheduled')", Map.of("c", khachId));
    }

    /** Mini App: buổi PT của MỘT khách từ mốc {@code tu} trở đi. */
    @Transactional(readOnly = true)
    public List<LichPtViews.BuoiPt> buoiCuaKhach(long khachId, OffsetDateTime tu) {
        Nguoi n = new Nguoi();
        return buoi(n, " and b.customer_id = :c and s.starts_at >= :tu", Map.of("c", khachId, "tu", tu));
    }

    /** Một quyền lợi PT: thông tin gói, sổ trừ buổi (mới nhất trước), các buổi đã đặt. */
    @Transactional(readOnly = true)
    public LichPtViews.LichSuGoi lichSuGoi(String entitlementId, String participantId) {
        Nguoi n = new Nguoi();
        long ent = LeadFlow.parseId(entitlementId, "gói PT");
        List<Long> clb = n.clbLoc(null);
        List<LichPtViews.GoiPt> goi = goi(n, " and e.id = :ent and (:p = 0 or p.id = :p)"
                        + " and (o.branch_id in (:clb) or exists (select 1 from membership_branch_access mba"
                        + "      where mba.membership_id = m.id and mba.branch_id in (:clb)))",
                Map.of("ent", ent, "p", idLoc(participantId), "clb", clb));
        if (goi.isEmpty()) throw ProblemException.notFound("Không tìm thấy gói PT.");

        List<LichPtViews.DongSoCai> so = new ArrayList<>();
        for (Object row : em.createNativeQuery(SQL_SO_CAI)
                .setParameter("t", n.tenantId).setParameter("ent", ent).getResultList()) {
            Object[] r = (Object[]) row;
            so.add(new LichPtViews.DongSoCai(String.valueOf(lng(r[0])), (String) r[1], ((Number) r[2]).intValue(),
                    isoMs(r[3]), (String) r[4], (String) r[5], r[6] == null ? null : String.valueOf(lng(r[6]))));
        }
        List<LichPtViews.BuoiPt> buoi = buoi(n, " and b.entitlement_id = :ent", Map.of("ent", ent));
        return new LichPtViews.LichSuGoi(goi.getFirst(), so, buoi);
    }

    private static final String SQL_SO_CAI = """
            select u.id, u.entry_type, u.delta_units,
                   cast(floor(extract(epoch from u.occurred_at) * 1000) as bigint) as luc,
                   u.reason, coalesce(emp.full_name, us.login) as nguoi, u.booking_id
              from usage_ledger u
              join users us on us.id = u.created_by
              left join employees emp on emp.id = us.employee_id
             where u.tenant_id = :t and u.entitlement_id = :ent
             order by u.occurred_at desc, u.id desc
             limit 300
            """;

    /* ════════════════════════ Ghi ════════════════════════ */

    /** Đặt một buổi PT cho hội viên (PTB-02). Giữ chỗ {@code units_per_use} buổi tới khi xong / huỷ. */
    @Transactional
    public LichPtViews.BuoiPt datLich(LichPtViews.DatLich in) {
        Nguoi n = new Nguoi();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin đặt lịch.");
        long ent = LeadFlow.parseId(in.entitlementId(), "gói PT");

        Object[] g = motDong(em.createNativeQuery(SQL_KHOA_GOI)
                .setParameter("t", n.tenantId).setParameter("ent", ent), "Không tìm thấy gói PT.");
        long membershipId = lng(g[1]);
        String trangThaiGoi = (String) g[2];
        Long hieuLucTu = lng(g[3]);
        Long hetHan = lng(g[4]);
        boolean khongGioiHan = Boolean.TRUE.equals(g[5]);
        int moiBuoi = ((Number) g[6]).intValue();
        long serviceType = lng(g[7]);
        Long participantCoDinh = lng(g[8]);
        long clbBan = lng(g[9]);
        if (!"pt".equals(g[10])) throw ProblemException.badRequest("Quyền lợi này không phải buổi PT.");

        long branch = in.locationId() == null || in.locationId().isBlank() ? clbBan
                : LeadFlow.parseId(in.locationId(), "CLB");
        if (!n.clbXem.containsKey(branch)) throw ProblemException.notFound("Không tìm thấy CLB.");
        if (!n.datDuoc(branch)) throw new ProblemException(403, "Bạn không có quyền đặt lịch PT ở CLB này.");
        if (branch != clbBan) {
            Number ok = (Number) em.createNativeQuery("select count(*) from membership_branch_access "
                            + "where tenant_id = :t and membership_id = :m and branch_id = :b")
                    .setParameter("t", n.tenantId).setParameter("m", membershipId).setParameter("b", branch)
                    .getSingleResult();
            if (ok.longValue() == 0) {
                throw ProblemException.field(400, "Gói không dùng được ở CLB này.", "locationId", "Gói không dùng được ở CLB này.");
            }
        }

        ProblemException.Errors errors = new ProblemException.Errors();
        ZoneId zone = zoneCua(n.tenantId, branch);
        OffsetDateTime batDau = LeadFlow.parseTime(in.batDau(), "batDau", zone);
        int thoiLuong = in.thoiLuongPhut() == null ? n.luat(branch).defaultMinutes() : in.thoiLuongPhut();
        if (batDau == null) errors.add("batDau", "Chọn giờ tập.");
        else if (batDau.isBefore(LeadFlow.now().minusMinutes(5))) errors.add("batDau", "Giờ tập đã qua.");
        if (thoiLuong < 15 || thoiLuong > 240) errors.add("thoiLuongPhut", "Thời lượng từ 15 đến 240 phút.");
        Long hlv = LeadFlow.parseIdOrNull(in.hlvId());
        if (hlv == null) errors.add("hlvId", "Chọn HLV.");
        errors.throwIfAny("Lịch PT chưa hợp lệ.");
        OffsetDateTime ketThuc = batDau.plusMinutes(thoiLuong);

        if ("frozen".equals(trangThaiGoi)) throw ProblemException.conflict("Gói đang bảo lưu, không đặt lịch được.");
        if (!"active".equals(trangThaiGoi)) throw ProblemException.conflict("Gói chưa kích hoạt hoặc đã kết thúc.");
        long bd = batDau.toInstant().toEpochMilli();
        if ((hieuLucTu != null && bd < hieuLucTu) || (hetHan != null && bd >= hetHan)) {
            throw ProblemException.field(400, "Ngoài thời hạn gói.", "batDau", "Giờ tập nằm ngoài thời hạn của gói.");
        }

        Object[] p = motDong(em.createNativeQuery(SQL_NGUOI_DUNG)
                .setParameter("t", n.tenantId).setParameter("m", membershipId)
                .setParameter("p", participantCoDinh != null ? participantCoDinh : idLoc(in.participantId())),
                "Gói chưa có người sử dụng.");
        if (participantCoDinh == null && LeadFlow.trimToNull(in.participantId()) == null && ((Number) p[2]).longValue() > 1) {
            throw ProblemException.field(400, "Chọn người tập.", "participantId", "Gói có nhiều người dùng — chọn người tập.");
        }
        long participant = lng(p[0]);
        long khach = lng(p[1]);

        kiemHlv(n.tenantId, hlv, branch);
        if (!khongGioiHan) {
            int kha = khaDung(n.tenantId, ent);
            if (kha < moiBuoi) throw ProblemException.conflict("Gói không còn buổi để đặt (khả dụng " + kha + ").");
        }
        /* Bug log #11: staff only pick "a session of the package"; gift sessions are used up first,
           then paid ones. The requested loaiBuoi is ignored. */
        Object[] tg = (Object[]) em.createNativeQuery("""
                        select (select coalesce(sum(u.delta_units), 0) from usage_ledger u
                                 where u.entitlement_id = e.id and u.entry_type = 'bonus'),
                               """ + SQL_TANG_DA_DUNG + """
                          from membership_entitlements e where e.tenant_id = :t and e.id = :ent
                        """).setParameter("t", n.tenantId).setParameter("ent", ent).getSingleResult();
        String loaiBuoi = lng(tg[0]) - lng(tg[1]) >= moiBuoi ? "tang" : "goi";
        // A company-gifted FOC package (V90): every session on it is a FOC session.
        if (((Number) em.createNativeQuery("select count(*) from pt_foc_grants where tenant_id = :t and membership_id = :m")
                .setParameter("t", n.tenantId).setParameter("m", membershipId).getSingleResult()).longValue() > 0) {
            loaiBuoi = "foc";
        }
        kiemGioMoCua(n.tenantId, branch, batDau, ketThuc, zone);
        kiemTrung(n.tenantId, hlv, khach, branch, batDau, ketThuc, 0L, zone);
        kiemLuatDat(n, branch, khach, ent, batDau, zone, 0L);
        checkSessionRules(n, branch, hlv, batDau, ketThuc, 0L);
        checkAssignedCoach(n, branch, ent, hlv);

        /* PTB-02/03: luật CLB cần xác nhận thì buổi mới ở "Chờ xác nhận" (vẫn giữ chỗ và giữ buổi). */
        boolean canXacNhan = n.luat(branch).canXacNhan();
        String trangThai = canXacNhan ? "pending" : "confirmed";
        long session = taoBuoi(n, branch, serviceType, hlv, batDau, ketThuc, (String) p[3]);
        long booking = soMoi("bookings");
        chay(em.createNativeQuery("""
                        insert into bookings (id, tenant_id, session_id, customer_id, participant_id, entitlement_id,
                                              is_trial, status, reserved_units, consumption_cycle, booked_at,
                                              confirmed_by, created_by, notes, loai_buoi)
                        values (:id, :t, :s, :c, :p, :e, false, :tt, :r, 1, now(), nullif(:xn, 0), :u,
                                nullif(cast(:ghi as text), ''), :loai)
                        """)
                .setParameter("id", booking).setParameter("t", n.tenantId).setParameter("s", session)
                .setParameter("c", khach).setParameter("p", participant).setParameter("e", ent)
                .setParameter("tt", trangThai).setParameter("xn", canXacNhan ? 0L : n.userId)
                .setParameter("r", khongGioiHan ? 0 : moiBuoi).setParameter("u", n.userId)
                .setParameter("ghi", chuoi(in.ghiChu())).setParameter("loai", loaiBuoi));
        suKien(n, booking, "", trangThai, canXacNhan ? "Đặt lịch PT — chờ xác nhận" : "Đặt lịch PT",
                "status", 0, 0, null, null);
        return motBuoi(n, booking);
    }

    /* ════════════════════════ Tập thử PT F0 / FA (31/10) ════════════════════════ */

    /**
     * Đặt buổi tập thử PT F0 / FA từ Lịch PT.
     *
     * <ul>
     *   <li><b>Hội viên</b> (khách đang có gói hiệu lực, mọi loại gói): 1 F0 + 1 FA mỗi chu kỳ 3 tháng
     *       ({@link TapThuF0Fa}). Buổi gắn lead đang mở nhu cầu PT của khách tại CLB; chưa có thì tự mở lead
     *       "Bán thêm" để theo dõi bán PT.</li>
     *   <li><b>Khách tiềm năng</b>: chọn lead đang mở; mỗi lead một F0 rồi một FA như màn Lead.</li>
     * </ul>
     * Không gói nên không giữ / trừ buổi. Luật đặt (giờ CLB, trùng lịch, đặt trước, buổi / ngày, cần xác nhận)
     * như buổi PT thường.
     */
    @Transactional
    public LichPtViews.BuoiPt datTapThu(LichPtViews.DatTapThu in) {
        Nguoi n = new Nguoi();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin đặt buổi tập thử.");
        if (f0Fa == null || leadLenh == null) throw ProblemException.conflict("Chức năng tập thử chưa sẵn sàng.");
        String loai = LeadFlow.trimToNull(in.loai());
        short muon = TapThuF0Fa.soCua(loai);
        Long leadId = LeadFlow.parseIdOrNull(in.leadId());
        Long khachId = LeadFlow.parseIdOrNull(in.khachId());
        if (leadId == null && khachId == null) {
            throw ProblemException.field(400, "Chọn hội viên hoặc khách tiềm năng.", "khachId",
                    "Chọn hội viên hoặc khách tiềm năng.");
        }
        Object[] ld = leadId == null ? null : motDong(em.createNativeQuery(
                        "select customer_id, branch_id, stage from leads where tenant_id = :t and id = :l")
                .setParameter("t", n.tenantId).setParameter("l", leadId), "Không tìm thấy lead.");
        long khach = khachId != null ? khachId : lng(ld[0]);
        if (ld != null && lng(ld[0]) != khach) throw ProblemException.badRequest("Lead không thuộc khách này.");
        Object[] kh = motDong(em.createNativeQuery("""
                        select c.full_name,
                               (select mb.home_branch_id from members mb where mb.tenant_id = c.tenant_id
                                 and mb.customer_id = c.id order by mb.id limit 1)
                          from customers c where c.tenant_id = :t and c.id = :c and c.archived_at is null
                        """).setParameter("t", n.tenantId).setParameter("c", khach), "Không tìm thấy khách.");
        String khachTen = (String) kh[0];

        Long loc = LeadFlow.parseIdOrNull(in.locationId());
        Long branchObj = loc != null ? loc : ld != null && ld[1] != null ? lng(ld[1]) : lng(kh[1]);
        if (branchObj == null) throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
        long branch = branchObj;
        if (!n.clbXem.containsKey(branch)) throw ProblemException.notFound("Không tìm thấy CLB.");
        if (!n.datDuoc(branch)) throw new ProblemException(403, "Bạn không có quyền đặt lịch PT ở CLB này.");

        ProblemException.Errors errors = new ProblemException.Errors();
        ZoneId zone = zoneCua(n.tenantId, branch);
        OffsetDateTime batDau = LeadFlow.parseTime(in.batDau(), "batDau", zone);
        int thoiLuong = in.thoiLuongPhut() == null ? n.luat(branch).defaultMinutes() : in.thoiLuongPhut();
        if (batDau == null) errors.add("batDau", "Chọn giờ tập.");
        else if (batDau.isBefore(LeadFlow.now().minusMinutes(5))) errors.add("batDau", "Giờ tập đã qua.");
        if (thoiLuong < 15 || thoiLuong > 240) errors.add("thoiLuongPhut", "Thời lượng từ 15 đến 240 phút.");
        Long hlv = LeadFlow.parseIdOrNull(in.hlvId());
        if (hlv == null) errors.add("hlvId", "Chọn HLV.");
        errors.throwIfAny("Buổi tập thử chưa hợp lệ.");
        OffsetDateTime ketThuc = batDau.plusMinutes(thoiLuong);

        /* Suất: hội viên theo chu kỳ 3 tháng; khách tiềm năng theo lead. */
        OffsetDateTime moc = f0Fa.mocHoiVien(n.tenantId, khach);
        short so;
        String loaiKhach = null;
        boolean leadMo = ld != null && LeadFlow.dangMo((String) ld[2]);
        if (moc != null) {
            var kq = f0Fa.kiemHoiVien(n.tenantId, khach, moc, loai, batDau, zone, 0L);
            so = kq.soBuoi();
            loaiKhach = kq.loaiKhach();
        } else {
            if (ld == null) {
                throw new ProblemException(409, "Khách không có gói hội viên đang hiệu lực — đặt F0 / FA theo lead "
                        + "của khách (chọn ở mục Khách tiềm năng).", null, "NOT_ACTIVE_MEMBER");
            }
            if (!leadMo) throw ProblemException.conflict("Lead đã đóng, không đặt buổi tập thử được nữa.");
            parqGate.requireValid(n.tenantId, khach);
            Short s2 = f0Fa.kiemLead(n.tenantId, leadId, loai, 0L);
            so = s2 == null ? muon : s2;
        }

        kiemHlv(n.tenantId, hlv, branch);
        kiemGioMoCua(n.tenantId, branch, batDau, ketThuc, zone);
        kiemTrung(n.tenantId, hlv, khach, branch, batDau, ketThuc, 0L, zone);
        kiemLuatDat(n, branch, khach, 0L, batDau, zone, 0L);
        checkSessionRules(n, branch, hlv, batDau, ketThuc, 0L);

        long leadDung = moc != null && !leadMo ? leadLenh.leadPtChoHoiVien(khach, branch, hlv).getId() : leadId;
        em.flush();

        Object st = em.createNativeQuery("""
                        select id from service_types where tenant_id = :t and is_active
                         order by case when upper(code) = 'PT' then 0 else 1 end, id limit 1
                        """).setParameter("t", n.tenantId).getResultList().stream().findFirst().orElse(null);
        if (st == null) throw ProblemException.conflict("Chưa khai báo loại dịch vụ PT.");

        boolean canXacNhan = n.luat(branch).canXacNhan();
        String trangThai = canXacNhan ? "pending" : "confirmed";
        String nhan = so == 2 ? "FA" : "F0";
        long session = taoBuoi(n, branch, lng(st), hlv, batDau, ketThuc, "Tập thử " + nhan + " · " + khachTen);
        long booking = soMoi("bookings");
        String ma = String.format("TRY-%04d", booking);
        chay(em.createNativeQuery("""
                        insert into bookings (id, tenant_id, session_id, customer_id, lead_id, is_trial, trial_session_no,
                                              trial_customer_type, trial_code, status, reserved_units, consumption_cycle,
                                              booked_at, confirmed_by, created_by, notes)
                        values (:id, :t, :s, :c, :l, true, :so, nullif(cast(:lk as varchar), ''), :ma, :tt, 0, 1, now(),
                                nullif(:xn, 0), :u, nullif(cast(:ghi as text), ''))
                        """)
                .setParameter("id", booking).setParameter("t", n.tenantId).setParameter("s", session)
                .setParameter("c", khach).setParameter("l", leadDung).setParameter("so", so)
                .setParameter("lk", loaiKhach == null ? "" : loaiKhach).setParameter("ma", ma).setParameter("tt", trangThai)
                .setParameter("xn", canXacNhan ? 0L : n.userId).setParameter("u", n.userId)
                .setParameter("ghi", chuoi(in.ghiChu())));
        suKien(n, booking, "", trangThai, "Đặt buổi tập thử " + nhan + (loaiKhach != null ? " (hội viên)" : "")
                + (canXacNhan ? " — chờ xác nhận" : ""), "status", 0, 0, null, null);
        leadLenh.daDatTapThuTuLichPt(leadDung, ma, n.clbXem.get(branch), batDau);
        return motBuoi(n, booking);
    }

    /**
     * Hội viên (khách đang có gói hiệu lực) và suất F0 / FA của chu kỳ 3 tháng hiện tại. {@code chuaDung}:
     * chỉ hội viên còn suất chưa đặt — danh sách cảnh báo "chưa dùng buổi tập thử miễn phí".
     */
    @Transactional(readOnly = true)
    public List<LichPtViews.HoiVienTapThu> hoiVienTapThu(String locationId, String search, boolean chuaDung) {
        Nguoi n = new Nguoi();
        List<Long> clb = n.clbLoc(locationId);
        if (f0Fa == null) return List.of();
        String q = LeadFlow.trimToNull(search);
        List<?> rows = em.createNativeQuery("""
                        select distinct on (c.id) c.id, c.full_name, c.phone, c.customer_code, mb.member_code,
                               coalesce(mb.home_branch_id, o.branch_id) as branch_id,
                               cast(floor(extract(epoch from coalesce(mb.joined_at, m.valid_from)) * 1000) as bigint) as moc
                          from membership_participants p
                          join memberships m on m.tenant_id = p.tenant_id and m.id = p.membership_id
                          join order_items oi on oi.tenant_id = m.tenant_id and oi.id = m.order_item_id
                          join orders o on o.tenant_id = oi.tenant_id and o.id = oi.order_id
                          join customers c on c.tenant_id = p.tenant_id and c.id = coalesce(p.customer_id, o.customer_id)
                          left join members mb on mb.tenant_id = c.tenant_id and mb.customer_id = c.id
                         where p.tenant_id = :t and m.status = 'active'
                           and (p.valid_until is null or p.valid_until > now())
                           and c.archived_at is null
                           and coalesce(mb.home_branch_id, o.branch_id) in (:clb)
                           and (cast(:q as text) = '' or vfl_fold(c.full_name) like vfl_fold(:like) or c.phone like :like
                                or c.customer_code ilike :like or mb.member_code ilike :like)
                         order by c.id, m.valid_from
                        """)
                .setParameter("t", n.tenantId).setParameter("clb", clb).setParameter("q", q == null ? "" : q)
                .setParameter("like", q == null ? "%" : "%" + q.replace("%", "").replace("_", "") + "%")
                .getResultList();
        if (rows.isEmpty()) return List.of();
        List<Long> ids = new ArrayList<>();
        for (Object row : rows) ids.add(lng(((Object[]) row)[0]));

        /* Buổi F0 / FA của các khách quanh hiện tại (một truy vấn), rồi chia theo chu kỳ của từng người. */
        Map<Long, List<Object[]>> thu = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select b.customer_id, b.id, b.trial_session_no, b.status,
                               cast(floor(extract(epoch from s.starts_at) * 1000) as bigint)
                          from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                         where b.tenant_id = :t and b.customer_id in (:ids) and b.is_trial and s.session_kind = 'pt'
                           and b.trial_session_no in (1, 2) and b.status not in ('cancelled', 'no_show')
                           and s.starts_at >= now() - interval '4 months' and s.starts_at < now() + interval '4 months'
                         order by s.starts_at, b.id
                        """).setParameter("t", n.tenantId).setParameter("ids", ids).getResultList()) {
            Object[] r = (Object[]) row;
            thu.computeIfAbsent(lng(r[0]), k -> new ArrayList<>()).add(r);
        }
        Map<Long, Long> leadPt = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select l.customer_id, l.branch_id, max(l.id) from leads l
                          join service_types st on st.id = l.interested_service_id and upper(st.code) = 'PT'
                         where l.tenant_id = :t and l.customer_id in (:ids) and l.stage not in ('won', 'lost')
                         group by l.customer_id, l.branch_id
                        """).setParameter("t", n.tenantId).setParameter("ids", ids).getResultList()) {
            Object[] r = (Object[]) row;
            leadPt.put(lng(r[0]) * 1_000_003L + lng(r[1]), lng(r[2]));
        }

        Map<Long, ZoneId> zones = new LinkedHashMap<>();
        OffsetDateTime bayGio = LeadFlow.now();
        List<LichPtViews.HoiVienTapThu> out = new ArrayList<>();
        for (Object row : rows) {
            Object[] r = (Object[]) row;
            long kh = lng(r[0]);
            long br = lng(r[5]);
            ZoneId zone = zones.computeIfAbsent(br, b -> zoneCua(n.tenantId, b));
            OffsetDateTime moc = r[6] == null ? bayGio : Instant.ofEpochMilli(lng(r[6])).atZone(zone).toOffsetDateTime();
            TapThuF0Fa.ChuKy ck = TapThuF0Fa.chuKy(moc, bayGio, zone);
            LichPtViews.BuoiThuHoiVien f0 = null;
            LichPtViews.BuoiThuHoiVien fa = null;
            for (Object[] b : thu.getOrDefault(kh, List.of())) {
                long bd = lng(b[4]);
                if (bd < ck.tu().toInstant().toEpochMilli() || bd >= ck.den().toInstant().toEpochMilli()) continue;
                var v = new LichPtViews.BuoiThuHoiVien(String.valueOf(lng(b[1])), (String) b[3], isoMs(bd));
                if (((Number) b[2]).intValue() == 1 && f0 == null) f0 = v;
                if (((Number) b[2]).intValue() == 2 && fa == null) fa = v;
            }
            String datDuoc = f0 == null ? "f0" : fa == null ? "fa" : null;
            if (chuaDung && datDuoc == null) continue;
            boolean dat = n.datDuoc(br);
            Long lead = leadPt.get(kh * 1_000_003L + br);
            out.add(new LichPtViews.HoiVienTapThu(
                    String.valueOf(kh), (String) r[1], dat ? (String) r[2] : null, (String) r[3], (String) r[4],
                    String.valueOf(br), n.clbXem.get(br), ck.so() + 1,
                    ck.tu().atZoneSameInstant(zone).toLocalDate().toString(),
                    ck.den().atZoneSameInstant(zone).toLocalDate().minusDays(1).toString(),
                    (int) Math.max(0, ChronoUnit.DAYS.between(bayGio.atZoneSameInstant(zone).toLocalDate(),
                            ck.den().atZoneSameInstant(zone).toLocalDate())),
                    f0, fa, datDuoc, lead == null ? null : String.valueOf(lead)));
            if (out.size() >= 300) break;
        }
        out.sort(Comparator.comparing(LichPtViews.HoiVienTapThu::khachTen, Comparator.nullsLast(String::compareTo)));
        return out;
    }

    /** Xác nhận lịch PT (PTB-03): {@code pending → confirmed}. Lễ tân, quản lý hoặc HLV của buổi. */
    @Transactional
    public LichPtViews.BuoiPt xacNhan(String bookingId) {
        Nguoi n = new Nguoi();
        Buoi b = khoaBuoi(n, bookingId);
        if (!n.co(b.branch, QUYEN_XAC_NHAN) && !b.laHlv(n)) {
            throw new ProblemException(403, "Chỉ lễ tân, quản lý hoặc HLV của buổi được xác nhận lịch.");
        }
        if (!"pending".equals(b.trangThai)) throw ProblemException.conflict("Buổi không ở trạng thái chờ xác nhận.");
        if (System.currentTimeMillis() >= b.ketThuc) {
            throw ProblemException.conflict("Buổi đã qua giờ kết thúc — huỷ lịch hoặc nhờ Quản lý override.");
        }
        chay(em.createNativeQuery("update bookings set status = 'confirmed', confirmed_by = :u, updated_at = now() "
                        + "where tenant_id = :t and id = :b")
                .setParameter("u", n.userId).setParameter("t", n.tenantId).setParameter("b", b.id));
        suKien(n, b.id, "pending", "confirmed", "Xác nhận lịch PT", "status", 0, 0, null, null);
        dongBoHetBuoi(n, b);
        return motBuoi(n, b.id);
    }

    /** Đổi giờ / đổi HLV (PTB-04): buổi cũ huỷ, buổi mới tạo, booking chuyển sang — booking_events 'reschedule'. */
    @Transactional
    public LichPtViews.BuoiPt doiLich(String bookingId, LichPtViews.DoiLich in) {
        Nguoi n = new Nguoi();
        Buoi b = khoaBuoi(n, bookingId);
        if (!n.co(b.branch, QUYEN_DOI)) throw new ProblemException(403, "Bạn không có quyền đổi lịch ở CLB này.");
        if (!b.cho()) throw ProblemException.conflict("Chỉ đổi được buổi đang chờ.");
        if (b.batDau <= System.currentTimeMillis()) throw ProblemException.conflict("Buổi đã bắt đầu — dùng Override nếu cần.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin đổi lịch.");
        String lyDo = LeadFlow.trimToNull(in.lyDo());

        ZoneId zone = zoneCua(n.tenantId, b.branch);
        /* PTB-04: quá hạn đổi lịch thì chỉ Quản lý trở lên đổi được, và lý do ghi rõ việc đó. */
        LuatPt luat = n.luat(b.branch);
        long hanDoi = luat.hanDoi(b.batDau, b.cancelCutoffPhut);
        boolean quaHan = System.currentTimeMillis() >= hanDoi;
        if (quaHan && !n.overrideDuoc(b.branch)) {
            throw ProblemException.conflict("Đã quá hạn đổi lịch (trước " + gio(hanDoi, zone)
                    + "). Huỷ lịch (có thể bị trừ buổi theo gói) hoặc nhờ Quản lý đổi.");
        }
        OffsetDateTime batDau = LeadFlow.parseTime(in.batDau(), "batDau", zone);
        ProblemException.Errors errors = new ProblemException.Errors();
        int thoiLuong = in.thoiLuongPhut() == null ? (int) ((b.ketThuc - b.batDau) / 60_000L) : in.thoiLuongPhut();
        if (batDau == null) errors.add("batDau", "Chọn giờ mới.");
        else if (batDau.isBefore(LeadFlow.now().minusMinutes(5))) errors.add("batDau", "Giờ mới đã qua.");
        if (thoiLuong < 15 || thoiLuong > 240) errors.add("thoiLuongPhut", "Thời lượng từ 15 đến 240 phút.");
        if (lyDo == null) errors.add("lyDo", "Nhập lý do đổi lịch.");
        errors.throwIfAny("Đổi lịch chưa hợp lệ.");
        long hlv = LeadFlow.trimToNull(in.hlvId()) == null ? b.hlv : LeadFlow.parseId(in.hlvId(), "HLV");
        OffsetDateTime ketThuc = batDau.plusMinutes(thoiLuong);
        if (hlv == b.hlv && batDau.toInstant().toEpochMilli() == b.batDau && thoiLuong * 60_000L == b.ketThuc - b.batDau) {
            throw ProblemException.field(400, "Lịch mới trùng lịch cũ.", "batDau", "Chọn giờ hoặc HLV khác.");
        }
        long bdMs = batDau.toInstant().toEpochMilli();
        if ((b.hieuLucTu != null && bdMs < b.hieuLucTu) || (b.hetHan != null && bdMs >= b.hetHan)) {
            throw ProblemException.field(400, "Ngoài thời hạn gói.", "batDau", "Giờ tập nằm ngoài thời hạn của gói.");
        }

        kiemHlv(n.tenantId, hlv, b.branch);
        kiemGioMoCua(n.tenantId, b.branch, batDau, ketThuc, zone);
        kiemTrung(n.tenantId, hlv, b.khach, b.branch, batDau, ketThuc, b.session, zone);
        kiemLuatDat(n, b.branch, b.khach, b.entitlement, batDau, zone, b.id);
        checkSessionRules(n, b.branch, hlv, batDau, ketThuc, b.session);
        if (hlv != b.hlv) checkAssignedCoach(n, b.branch, b.entitlement, hlv);
        /* F0 / FA của hội viên: giờ mới có thể rơi sang chu kỳ khác — kiểm lại suất (bỏ qua chính buổi này). */
        if (b.laThu && b.loaiKhach != null && b.soThu != null && f0Fa != null) {
            OffsetDateTime moc = f0Fa.mocHoiVien(n.tenantId, b.khach);
            if (moc != null) {
                var kq = f0Fa.kiemHoiVien(n.tenantId, b.khach, moc, b.soThu == 2 ? "fa" : "f0", batDau, zone, b.id);
                chay(em.createNativeQuery("update bookings set trial_customer_type = :k where tenant_id = :t and id = :b")
                        .setParameter("k", kq.loaiKhach()).setParameter("t", n.tenantId).setParameter("b", b.id));
            }
        }
        if (quaHan) lyDo = lyDo + " (quá hạn đổi lịch — Quản lý đổi)";

        // Huỷ buổi cũ TRƯỚC: trigger chống trùng sẽ thấy buổi cũ của chính HLV này nếu giờ mới chồng giờ cũ.
        chay(em.createNativeQuery("update sessions set status = 'cancelled', cancellation_reason = :ly, updated_at = now() "
                        + "where tenant_id = :t and id = :s")
                .setParameter("ly", "Đổi lịch: " + lyDo).setParameter("t", n.tenantId).setParameter("s", b.session));
        long moi = taoBuoi(n, b.branch, b.serviceType, hlv, batDau, ketThuc, b.khachTen);
        chay(em.createNativeQuery("update bookings set session_id = :s, updated_at = now() where tenant_id = :t and id = :b")
                .setParameter("s", moi).setParameter("t", n.tenantId).setParameter("b", b.id));
        suKien(n, b.id, b.trangThai, b.trangThai, lyDo, "reschedule", b.session, moi, null, null);
        dongBoLead(b, "reschedule");
        dongBoHetBuoi(n, b);
        return motBuoi(n, b.id);
    }

    /**
     * Huỷ buổi (PTB-05). Trừ buổi khi đủ cả: huỷ muộn, đang bật trừ (cấu hình Lịch PT, chưa đặt thì theo gói)
     * và người huỷ không phải bên CLB / HLV ({@code clbHuy}).
     */
    @Transactional
    public LichPtViews.BuoiPt huy(String bookingId, LichPtViews.GhiChu in) {
        Nguoi n = new Nguoi();
        Buoi b = khoaBuoi(n, bookingId);
        if (!n.co(b.branch, QUYEN_HUY)) throw new ProblemException(403, "Bạn không có quyền huỷ lịch ở CLB này.");
        if (!b.cho()) throw ProblemException.conflict("Chỉ huỷ được buổi đang chờ.");
        /* Buổi chưa xác nhận thì huỷ lúc nào cũng được và không tính huỷ muộn: lịch chưa chốt với khách. */
        boolean chuaXacNhan = "pending".equals(b.trangThai);
        if (!chuaXacNhan && b.batDau <= System.currentTimeMillis()) {
            throw ProblemException.conflict("Buổi đã bắt đầu — ghi Vắng hoặc dùng Override.");
        }
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.ghiChu());
        if (lyDo == null) throw ProblemException.field(400, "Nhập lý do huỷ.", "ghiChu", "Nhập lý do huỷ.");

        LuatPt luat = n.luat(b.branch);
        boolean clbHuy = Boolean.TRUE.equals(in.clbHuy());
        boolean muon = !chuaXacNhan
                && System.currentTimeMillis() > b.batDau - luat.hanHuyPhut(b.cancelCutoffPhut) * 60_000L;
        boolean tru = muon && !clbHuy && luat.truKhiHuyMuon(b.truHuyMuon) && !b.khongGioiHan;
        if (tru) tru(n, b, "Huỷ muộn: " + lyDo);
        chay(em.createNativeQuery("""
                        update bookings set status = 'cancelled', reserved_units = 0, cancelled_at = now(),
                               cancel_reason = :ly, updated_at = now()
                         where tenant_id = :t and id = :b
                        """)
                .setParameter("ly", lyDo).setParameter("t", n.tenantId).setParameter("b", b.id));
        chay(em.createNativeQuery("update sessions set status = 'cancelled', cancellation_reason = :ly, updated_at = now() "
                        + "where tenant_id = :t and id = :s")
                .setParameter("ly", lyDo).setParameter("t", n.tenantId).setParameter("s", b.session));
        suKien(n, b.id, b.trangThai, "cancelled", (clbHuy ? "(CLB/HLV huỷ) " : "") + (muon ? "Huỷ muộn" + (tru ? " (đã trừ buổi)" : "") + ": " : "") + lyDo,
                "status", 0, 0, null, null);
        dongBoLead(b, "cancelled");
        dongBoHetBuoi(n, b);
        return motBuoi(n, b.id);
    }

    /**
     * Lễ tân check-in buổi PT bằng tay (PTB-06, sổ lỗi #8): bắt buộc lý do, ghi vào lịch sử buổi kèm người bấm.
     * Mở từ giờ mở check-in tới hết ngày của buổi (giờ CLB); qua ngày lịch tự huỷ, sửa sai thì Quản lý override.
     */
    @Transactional
    public LichPtViews.BuoiPt checkIn(String bookingId, LichPtViews.CheckInInput in) {
        Nguoi n = new Nguoi();
        Buoi b = checkInMo(n, bookingId);
        String lyDo = in == null ? null : LeadFlow.trimToNull(in.lyDo());
        if (lyDo == null || lyDo.length() < 5) {
            throw ProblemException.field(400, "Nhập lý do check-in.", "lyDo",
                    "Nhập lý do lễ tân xác nhận thay khách (ít nhất 5 ký tự), vd. khách quên quét mặt.");
        }
        return ghiCheckIn(n, b, "Lễ tân xác nhận check-in: " + lyDo);
    }

    /** Locks the booking and checks the staff may check it in now (shared by manual and Face ID check-in). */
    private Buoi checkInMo(Nguoi n, String bookingId) {
        Buoi b = khoaBuoi(n, bookingId);
        // Lễ tân check-in (CHECKIN_PERFORM); người điều phối buổi vẫn check-in được như trước.
        if (!n.co(b.branch, QUYEN_CHECKIN) && !n.datDuoc(b.branch)) {
            throw new ProblemException(403, "Bạn không có quyền check-in ở CLB này.");
        }
        if ("pending".equals(b.trangThai)) {
            throw ProblemException.conflict("Buổi chưa được xác nhận — bấm Xác nhận trước khi check-in.");
        }
        if (!"confirmed".equals(b.trangThai)) throw ProblemException.conflict("Buổi không ở trạng thái đã xác nhận.");
        LuatPt luat = n.luat(b.branch);
        ZoneId zone = zoneCua(n.tenantId, b.branch);
        long bayGio = System.currentTimeMillis();
        if (bayGio < luat.moCheckInLuc(b.batDau)) {
            throw ProblemException.conflict("Chưa tới giờ check-in (mở từ " + gio(luat.moCheckInLuc(b.batDau), zone)
                    + ", trước giờ tập " + luat.moCheckIn() + " phút).");
        }
        if (bayGio >= endOfDay(b.batDau, zone)) {
            throw ProblemException.conflict("Đã qua ngày của buổi — không check-in được nữa. Sửa sai thì nhờ Quản lý override.");
        }
        return b;
    }

    private LichPtViews.BuoiPt ghiCheckIn(Nguoi n, Buoi b, String lyDo) {
        chay(em.createNativeQuery("update bookings set status = 'checked_in', checked_in_at = now(), updated_at = now() "
                        + "where tenant_id = :t and id = :b")
                .setParameter("t", n.tenantId).setParameter("b", b.id));
        chay(em.createNativeQuery("""
                        update sessions set status = 'in_progress', actual_started_at = coalesce(actual_started_at, now()),
                               reception_employee_id = coalesce(reception_employee_id, nullif(:nv, 0)), updated_at = now()
                         where tenant_id = :t and id = :s
                        """)
                .setParameter("nv", n.employeeId == null ? 0L : n.employeeId)
                .setParameter("t", n.tenantId).setParameter("s", b.session));
        suKien(n, b.id, b.trangThai, "checked_in", lyDo, "status", 0, 0, null, null);
        dongBoHetBuoi(n, b);
        return motBuoi(n, b.id);
    }

    /* ─────────── PT check-in by Face ID (sổ lỗi #8, separate from door entry scans) ─────────── */

    /** How far back a device scan may be when the front desk starts waiting (clock skew, a scan just before). */
    private static final long FACE_WAIT_LOOKBACK_MS = 10 * 60_000L;
    private static final int FACE_MAX_FRAMES = 5;
    private static final int FACE_MAX_BYTES = 400 * 1024;

    /**
     * What the front desk can use to check this booking in by face: the club's member face devices (none = camera
     * only), whether the camera face service is on, and whether the customer has a registered face profile.
     * {@code since} is the server time to pass back while waiting for a device scan.
     */
    @Transactional
    public LichPtViews.FaceCheckInOptions faceCheckInOptions(String bookingId) {
        Nguoi n = new Nguoi();
        Buoi b = checkInMo(n, bookingId);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select id, coalesce(name, device_sn) from face_devices
                         where tenant_id = :t and branch_id = :br and is_active and purpose in ('member_checkin', 'both')
                         order by id
                        """)
                .setParameter("t", n.tenantId).setParameter("br", b.branch).getResultList();
        List<LichPtViews.FaceDevice> devices = rows.stream()
                .map(r -> new LichPtViews.FaceDevice(String.valueOf(lng(r[0])), (String) r[1])).toList();
        return new LichPtViews.FaceCheckInOptions(devices, faceMatch != null && faceMatch.enabled(),
                !customerFace(n.tenantId, b.khach).isEmpty(), isoMs(System.currentTimeMillis()));
    }

    /** Camera check-in: webcam frames must match the customer's registered face profile. */
    @Transactional
    public LichPtViews.BuoiPt faceCheckInByCamera(String bookingId, LichPtViews.FaceCameraInput in) {
        Nguoi n = new Nguoi();
        Buoi b = checkInMo(n, bookingId);
        if (faceMatch == null || !faceMatch.enabled()) {
            throw new ProblemException(503, "Chưa bật nhận diện khuôn mặt bằng camera — liên hệ quản trị hệ thống.");
        }
        List<byte[]> frames = FaceMatchClient.decodeFrames(in == null ? null : in.photos(), FACE_MAX_FRAMES, FACE_MAX_BYTES);
        List<byte[]> samples = customerFace(n.tenantId, b.khach);
        if (samples.isEmpty()) {
            throw ProblemException.conflict("Khách chưa đăng ký khuôn mặt — đăng ký ở màn Check-in › Khuôn mặt, "
                    + "hoặc check-in tay có lý do.");
        }
        FaceMatchClient.Result face = faceMatch.compare(samples, frames);
        if (!face.match()) {
            throw ProblemException.field(400, "Khuôn mặt chưa khớp với khách của buổi.", "photos",
                    FaceMatchClient.message(face.reason()));
        }
        return ghiCheckIn(n, b, "Check-in bằng Face ID (camera)");
    }

    /**
     * Device check-in, polled while the front desk waits: has the customer been recognised by a member face device
     * of the booking's club since {@code since}? Yes → the booking is checked in now ({@code done}).
     */
    @Transactional
    public LichPtViews.FaceDeviceWait faceCheckInByDevice(String bookingId, String since) {
        Nguoi n = new Nguoi();
        Buoi b = checkInMo(n, bookingId);
        long now = System.currentTimeMillis();
        long from;
        try {
            from = OffsetDateTime.parse(since).toInstant().toEpochMilli();
        } catch (Exception e) {
            throw ProblemException.badRequest("Mốc bắt đầu chờ không hợp lệ.");
        }
        from = Math.max(from, now - FACE_WAIT_LOOKBACK_MS);
        @SuppressWarnings("unchecked")
        List<Object> found = em.createNativeQuery("""
                        select coalesce(d.name, d.device_sn) from face_device_events e
                          join face_devices d on d.tenant_id = e.tenant_id and d.id = e.device_id
                         where e.tenant_id = :t and e.branch_id = :br and e.customer_id = :kh
                           and e.event_time >= :tu and d.purpose in ('member_checkin', 'both')
                         order by e.event_time desc limit 1
                        """)
                .setParameter("t", n.tenantId).setParameter("br", b.branch).setParameter("kh", b.khach)
                .setParameter("tu", OffsetDateTime.ofInstant(Instant.ofEpochMilli(from), ZoneOffset.UTC))
                .getResultList();
        if (found.isEmpty()) return new LichPtViews.FaceDeviceWait(false, null);
        return new LichPtViews.FaceDeviceWait(true, ghiCheckIn(n, b, "Check-in bằng Face ID (máy " + found.getFirst() + ")"));
    }

    /** Photos of the customer's active face profile (main photo first), at most 3. */
    @SuppressWarnings("unchecked")
    private List<byte[]> customerFace(long tenantId, long customerId) {
        return (List<byte[]>) em.createNativeQuery("""
                        select ph.photo from face_profiles f
                          join face_profile_photos ph on ph.tenant_id = f.tenant_id and ph.profile_id = f.id
                         where f.tenant_id = :t and f.customer_id = :c and f.status = 'active'
                         order by (ph.seq = f.main_photo_seq) desc, ph.seq limit 3""")
                .setParameter("t", tenantId).setParameter("c", customerId).getResultList();
    }

    /** End of the session's local day (ms) — a confirmed booking can be checked in until then. */
    static long endOfDay(long startMs, ZoneId zone) {
        return Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate().plusDays(1)
                .atStartOfDay(zone).toInstant().toEpochMilli();
    }

    /**
     * PTB-06 từ màn check-in tại quầy: khách vào cửa trong khung check-in của buổi PT đã xác nhận →
     * lịch chuyển "Khách đã vào cửa" (xác nhận thứ nhất trong ba).
     *
     * <p>Bên gọi ({@code CheckInQuayService}) đã kiểm CHECKIN_PERFORM tại CLB của buổi và đã đối
     * chiếu khung theo {@link #khungCheckIn(long, long)}. Ở đây chỉ chuyển trạng thái, có điều kiện
     * {@code status = 'confirmed'}: hai lễ tân bấm cùng lúc thì một người chuyển, người kia không làm gì.
     * Buổi tập thử của lead (is_trial) không đi qua đây — màn Khách tiềm năng ghi nhận buổi đó.
     *
     * @param lyDo ghi vào lịch sử buổi (vd. "Vào cửa tại quầy")
     * @return true khi đã chuyển
     */
    @Transactional
    public boolean ghiNhanVaoCuaTaiQuay(long tenantId, long userId, long bookingId, String lyDo) {
        Object emp = em.createNativeQuery("select employee_id from users where tenant_id = :t and id = :u")
                .setParameter("t", tenantId).setParameter("u", userId)
                .getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        int doi = em.createNativeQuery("""
                        update bookings set status = 'checked_in', checked_in_at = now(), updated_at = now()
                         where tenant_id = :t and id = :b and status = 'confirmed' and not is_trial
                        """)
                .setParameter("t", tenantId).setParameter("b", bookingId).executeUpdate();
        if (doi == 0) return false;
        em.createNativeQuery("""
                        update sessions set status = 'in_progress', actual_started_at = coalesce(actual_started_at, now()),
                               reception_employee_id = coalesce(reception_employee_id, nullif(:nv, 0)), updated_at = now()
                         where tenant_id = :t and id = (select session_id from bookings where tenant_id = :t and id = :b)
                        """)
                .setParameter("nv", emp == null ? 0L : ((Number) emp).longValue())
                .setParameter("t", tenantId).setParameter("b", bookingId).executeUpdate();
        em.createNativeQuery("""
                        insert into booking_events (tenant_id, booking_id, from_status, to_status, actor_user_id, reason, event_type)
                        values (:t, :b, 'confirmed', 'checked_in', :u, :ly, 'status')
                        """)
                .setParameter("t", tenantId).setParameter("b", bookingId).setParameter("u", userId)
                .setParameter("ly", lyDo).executeUpdate();
        return true;
    }

    /** Hoàn thành buổi (PTB-07): trừ buổi qua usage_ledger, nhả phần giữ chỗ. */
    @Transactional
    public LichPtViews.BuoiPt hoanThanh(String bookingId, LichPtViews.GhiChu in) {
        Nguoi n = new Nguoi();
        Buoi b = khoaBuoi(n, bookingId);
        if (!n.datDuoc(b.branch) && !b.laHlv(n)) throw new ProblemException(403, "Chỉ lễ tân, quản lý hoặc HLV của buổi được ghi hoàn thành.");
        /* PTB-07: chỉ từ checked_in. Quên check-in / sửa sai → Quản lý override (có lý do + audit). */
        if (!"checked_in".equals(b.trangThai)) {
            throw ProblemException.conflict(b.cho()
                    ? "Khách chưa check-in — check-in trước rồi mới ghi Hoàn thành (sửa sai thì nhờ Quản lý override)."
                    : "Buổi không ở trạng thái đã check-in.");
        }
        /* Cùng luật với thaoTac(): chỉ ghi Hoàn thành khi buổi đã hết giờ. */
        if (System.currentTimeMillis() < b.ketThuc) {
            throw ProblemException.conflict("Buổi chưa kết thúc — ghi Hoàn thành được từ "
                    + gio(b.ketThuc, zoneCua(n.tenantId, b.branch))
                    + ". Kết thúc sớm vì lý do đặc biệt thì nhờ Quản lý override.");
        }
        String ghi = in == null ? null : LeadFlow.trimToNull(in.ghiChu());

        if (!b.khongGioiHan && !b.daTru) tru(n, b, "Hoàn thành buổi PT");
        chay(em.createNativeQuery("""
                        update bookings set status = 'completed', reserved_units = 0, completed_at = now(),
                               checked_in_at = coalesce(checked_in_at, now()),
                               notes = coalesce(nullif(cast(:ghi as text), ''), notes), updated_at = now()
                         where tenant_id = :t and id = :b
                        """)
                .setParameter("ghi", chuoi(ghi)).setParameter("t", n.tenantId).setParameter("b", b.id));
        ketThucBuoi(n, b, "completed", "");
        suKien(n, b.id, b.trangThai, "completed", ghi == null ? "Hoàn thành" : ghi, "status", 0, 0, null, null);
        dongBoLead(b, "completed");
        dongBoHetBuoi(n, b);
        return motBuoi(n, b.id);
    }

    /** Vắng (PTB-08): gói có deduct_no_show_snapshot thì trừ buổi. */
    @Transactional
    public LichPtViews.BuoiPt vang(String bookingId, LichPtViews.GhiChu in) {
        Nguoi n = new Nguoi();
        Buoi b = khoaBuoi(n, bookingId);
        if (!n.datDuoc(b.branch) && !b.laHlv(n)) throw new ProblemException(403, "Chỉ lễ tân, quản lý hoặc HLV của buổi được ghi vắng.");
        if ("pending".equals(b.trangThai)) {
            throw ProblemException.conflict("Buổi chưa được xác nhận — huỷ lịch thay vì ghi vắng.");
        }
        if (!"confirmed".equals(b.trangThai)) {
            throw ProblemException.conflict("Chỉ ghi vắng cho buổi đã xác nhận mà khách chưa check-in (đã check-in thì ghi Hoàn thành).");
        }
        LuatPt luat = n.luat(b.branch);
        if (System.currentTimeMillis() <= luat.hetAnHanLuc(b.batDau)) {
            throw ProblemException.conflict("Chưa hết " + luat.anHan() + " phút ân hạn — ghi vắng được sau "
                    + gio(luat.hetAnHanLuc(b.batDau), zoneCua(n.tenantId, b.branch)) + ".");
        }
        String ghi = in == null ? null : LeadFlow.trimToNull(in.ghiChu());

        boolean tru = b.truVang && !b.khongGioiHan && !b.daTru;
        if (tru) tru(n, b, "Vắng mặt" + (ghi == null ? "" : ": " + ghi));
        chay(em.createNativeQuery("""
                        update bookings set status = 'no_show', reserved_units = 0,
                               notes = coalesce(nullif(cast(:ghi as text), ''), notes), updated_at = now()
                         where tenant_id = :t and id = :b
                        """)
                .setParameter("ghi", chuoi(ghi)).setParameter("t", n.tenantId).setParameter("b", b.id));
        ketThucBuoi(n, b, "completed", "no_show");
        suKien(n, b.id, b.trangThai, "no_show", "Vắng" + (tru ? " (đã trừ buổi)" : " (không trừ buổi)")
                + (ghi == null ? "" : ": " + ghi), "status", 0, 0, null, null);
        dongBoLead(b, "no_show");
        dongBoHetBuoi(n, b);
        return motBuoi(n, b.id);
    }

    /**
     * Override đặc biệt (PTB-09): đặt thẳng trạng thái, tuỳ chọn trừ / hoàn buổi. Bắt buộc lý do;
     * ghi booking_events (event_type 'override', before/after) và audit_logs.
     */
    @Transactional
    public LichPtViews.BuoiPt override(String bookingId, LichPtViews.Override in) {
        Nguoi n = new Nguoi();
        Buoi b = khoaBuoi(n, bookingId);
        if (!n.overrideDuoc(b.branch)) throw new ProblemException(403, "Chỉ Quản lý / Giám đốc được override.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin override.");
        String tt = LeadFlow.trimToNull(in.trangThai());
        String buoi = LeadFlow.trimToNull(in.buoi()) == null ? "giu" : in.buoi().trim();
        String lyDo = LeadFlow.trimToNull(in.lyDo());
        ProblemException.Errors errors = new ProblemException.Errors();
        if (tt == null || !TRANG_THAI_OVERRIDE.contains(tt)) errors.add("trangThai", "Chọn trạng thái.");
        if (!Set.of("giu", "tru", "hoan").contains(buoi)) errors.add("buoi", "Chọn cách xử lý buổi.");
        if (lyDo == null || lyDo.length() < 5) errors.add("lyDo", "Nhập lý do (ít nhất 5 ký tự).");
        errors.throwIfAny("Override chưa hợp lệ.");
        if (tt.equals(b.trangThai) && "giu".equals(buoi)) {
            throw ProblemException.field(400, "Không có gì thay đổi.", "trangThai", "Chọn trạng thái khác hoặc trừ / hoàn buổi.");
        }
        if (!"giu".equals(buoi) && b.khongGioiHan) {
            throw ProblemException.conflict(b.laThu ? "Buổi tập thử F0 / FA không trừ / hoàn buổi — chọn \"Giữ nguyên\"."
                    : "Gói không giới hạn — không có buổi để trừ / hoàn.");
        }
        if ("tru".equals(buoi) && b.daTru) throw ProblemException.conflict("Lượt này đã trừ buổi rồi.");
        if ("hoan".equals(buoi) && !b.daTru) throw ProblemException.conflict("Lượt này chưa trừ buổi nên không có gì để hoàn.");

        String truoc = "{\"trangThai\":\"" + b.trangThai + "\",\"daTruBuoi\":" + b.daTru + ",\"luot\":" + b.luot + "}";
        int luot = b.luot;
        if ("tru".equals(buoi)) tru(n, b, "Override: " + lyDo);
        if ("hoan".equals(buoi)) {
            hoan(n, b, "Override: " + lyDo);
            luot = b.luot + 1;
        }

        int giu = GIU_CHO.contains(tt) && !b.khongGioiHan ? b.moiBuoi : 0;
        if (giu > 0 && !GIU_CHO.contains(b.trangThai)) {
            int kha = khaDung(n.tenantId, b.entitlement);
            if (kha < giu) throw ProblemException.conflict("Gói không còn buổi để mở lại lịch (khả dụng " + kha + ").");
        }
        chay(em.createNativeQuery("""
                        update bookings set status = :tt, reserved_units = :giu, consumption_cycle = :luot,
                               checked_in_at = case when :tt in ('checked_in', 'completed') then coalesce(checked_in_at, now()) else checked_in_at end,
                               completed_at = case when :tt = 'completed' then coalesce(completed_at, now()) else completed_at end,
                               cancelled_at = case when :tt = 'cancelled' then coalesce(cancelled_at, now()) else cancelled_at end,
                               cancel_reason = case when :tt = 'cancelled' then :ly else cancel_reason end,
                               foc_teaching_fee = case when :tt = 'completed' then foc_teaching_fee end,
                               updated_at = now()
                         where tenant_id = :t and id = :b
                        """)
                .setParameter("tt", tt).setParameter("giu", giu).setParameter("luot", luot)
                .setParameter("ly", lyDo).setParameter("t", n.tenantId).setParameter("b", b.id));
        switch (tt) {
            case "completed" -> ketThucBuoi(n, b, "completed", "");
            case "no_show" -> ketThucBuoi(n, b, "completed", "no_show");
            case "cancelled" -> chay(em.createNativeQuery("update sessions set status = 'cancelled', "
                            + "cancellation_reason = :ly, updated_at = now() where tenant_id = :t and id = :s")
                    .setParameter("ly", "Override: " + lyDo).setParameter("t", n.tenantId).setParameter("s", b.session));
            default -> chay(em.createNativeQuery("update sessions set status = :st, operation_outcome = null, "
                            + "cancellation_reason = null, updated_at = now() where tenant_id = :t and id = :s")
                    .setParameter("st", "checked_in".equals(tt) ? "in_progress" : "scheduled")
                    .setParameter("t", n.tenantId).setParameter("s", b.session));
        }
        boolean daTruSau = "tru".equals(buoi) || ("giu".equals(buoi) && b.daTru);
        String sau = "{\"trangThai\":\"" + tt + "\",\"daTruBuoi\":" + daTruSau + ",\"luot\":" + luot + "}";
        suKien(n, b.id, b.trangThai, tt, lyDo, "override", 0, 0, truoc, sau);
        auditService.log("Booking", b.id, "PT_OVERRIDE",
                Map.of("trangThai", b.trangThai, "daTruBuoi", b.daTru),
                Map.of("trangThai", tt, "buoi", buoi, "lyDo", lyDo), b.branch);
        dongBoLead(b, tt);
        dongBoHetBuoi(n, b);
        return motBuoi(n, b.id);
    }

    /* ════════════════════════ Luật thời gian ════════════════════════ */

    /**
     * Sửa luật thời gian Lịch PT. {@code locationId} trống = luật chung (ADMIN / DIRECTOR);
     * có CLB = luật riêng CLB đó (Quản lý trở lên tại CLB). Ghi audit trước / sau.
     */
    @Transactional
    public LichPtViews.CauHinh datCauHinh(LichPtViews.DatCauHinh in) {
        Nguoi n = new Nguoi();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin cấu hình.");
        String loc = LeadFlow.trimToNull(in.locationId());
        long branch = 0L;
        if (loc != null) {
            Long id = LeadFlow.parseIdOrNull(loc);
            if (id == null || !n.clbXem.containsKey(id)) throw ProblemException.notFound("Không tìm thấy CLB.");
            if (!n.overrideDuoc(id)) throw new ProblemException(403, "Chỉ Quản lý / Giám đốc sửa luật Lịch PT của CLB.");
            branch = id;
        } else if (!n.suaLuatChung()) {
            throw new ProblemException(403, "Chỉ Quản trị / Giám đốc sửa luật Lịch PT chung.");
        }
        ProblemException.Errors errors = new ProblemException.Errors();
        if (in.canXacNhan() == null) errors.add("canXacNhan", "Chọn có cần xác nhận lịch hay không.");
        Integer mo = in.moCheckInTruocPhut();
        Integer anHan = in.anHanPhut();
        Integer han = in.hanDoiLichPhut();
        if (mo == null || mo < 0 || mo > 1440) errors.add("moCheckInTruocPhut", "Từ 0 đến 1440 phút.");
        if (anHan == null || anHan < 0 || anHan > 240) errors.add("anHanPhut", "Từ 0 đến 240 phút.");
        if (han != null && (han < 0 || han > 10080)) errors.add("hanDoiLichPhut", "Từ 0 đến 10080 phút (7 ngày).");
        Boolean truMuon = in.huyMuonTruBuoi();
        Integer hanHuy = in.hanHuyPhut();
        if (Boolean.TRUE.equals(truMuon) && hanHuy == null) errors.add("hanHuyPhut", "Nhập hạn huỷ.");
        else if (hanHuy != null && (hanHuy < 1 || hanHuy > 10080)) errors.add("hanHuyPhut", "Từ 1 đến 10080 phút (7 ngày).");
        Integer maxAdvance = in.maxAdvanceDays();
        Integer maxDaily = in.maxDailySessions();
        Integer minSession = in.minSessionMinutes();
        Integer gap = in.sessionGapMinutes();
        if (maxAdvance != null && (maxAdvance < 1 || maxAdvance > 365)) errors.add("maxAdvanceDays", "Từ 1 đến 365 ngày.");
        if (maxDaily != null && (maxDaily < 1 || maxDaily > 20)) errors.add("maxDailySessions", "Từ 1 đến 20 buổi.");
        if (minSession != null && (minSession < THOI_LUONG_TOI_THIEU || minSession > 240)) {
            errors.add("minSessionMinutes", "Từ 15 đến 240 phút.");
        }
        if (gap != null && (gap < 0 || gap > 240)) errors.add("sessionGapMinutes", "Từ 0 đến 240 phút.");
        errors.throwIfAny("Cấu hình chưa hợp lệ.");

        LuatPt truoc = branch == 0L ? n.luatChung() : n.luat(branch);
        /* A field left out keeps the value in effect — for a new club row, the general one. */
        int newMaxAdvance = maxAdvance != null ? maxAdvance : truoc.datTruocNgay();
        int newMaxDaily = maxDaily != null ? maxDaily : truoc.buoiMoiNgay();
        int newMinSession = minSession != null ? minSession : truoc.minSession();
        int newGap = gap != null ? gap : truoc.sessionGap();
        boolean newAllowOtherCoach = in.allowOtherCoach() != null ? in.allowOtherCoach() : truoc.allowOtherCoach();
        Object co = em.createNativeQuery("select id from pt_booking_policies where tenant_id = :t and coalesce(branch_id, 0) = :b")
                .setParameter("t", n.tenantId).setParameter("b", branch)
                .getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        long id = co == null ? soMoi("pt_booking_policies") : ((Number) co).longValue();
        if (co == null) {
            chay(em.createNativeQuery("""
                            insert into pt_booking_policies (id, tenant_id, branch_id, require_confirmation,
                                                             checkin_open_minutes, grace_minutes,
                                                             reschedule_cutoff_minutes, deduct_late_cancel,
                                                             late_cancel_cutoff_minutes, updated_by,
                                                             max_advance_days, max_daily_sessions,
                                                             min_session_minutes, session_gap_minutes,
                                                             allow_other_coach)
                            values (:id, :t, nullif(:b, 0), :xn, :mo, :an, nullif(:han, -1),
                                    cast(nullif(:tru, '') as boolean), nullif(:hanHuy, -1), :u,
                                    :maxAdvance, :maxDaily, :minSession, :gap, :otherCoach)
                            """)
                    .setParameter("id", id).setParameter("t", n.tenantId).setParameter("b", branch)
                    .setParameter("xn", in.canXacNhan()).setParameter("mo", mo).setParameter("an", anHan)
                    .setParameter("han", han == null ? -1 : han).setParameter("u", n.userId)
                    .setParameter("tru", truMuon == null ? "" : truMuon.toString())
                    .setParameter("hanHuy", hanHuy == null ? -1 : hanHuy)
                    .setParameter("maxAdvance", newMaxAdvance).setParameter("maxDaily", newMaxDaily)
                    .setParameter("minSession", newMinSession).setParameter("gap", newGap)
                    .setParameter("otherCoach", newAllowOtherCoach));
        } else {
            chay(em.createNativeQuery("""
                            update pt_booking_policies
                               set require_confirmation = :xn, checkin_open_minutes = :mo, grace_minutes = :an,
                                   reschedule_cutoff_minutes = nullif(:han, -1),
                                   deduct_late_cancel = cast(nullif(:tru, '') as boolean),
                                   late_cancel_cutoff_minutes = nullif(:hanHuy, -1), updated_by = :u, updated_at = now(),
                                   max_advance_days = :maxAdvance, max_daily_sessions = :maxDaily,
                                   min_session_minutes = :minSession, session_gap_minutes = :gap,
                                   allow_other_coach = :otherCoach
                             where tenant_id = :t and id = :id
                            """)
                    .setParameter("xn", in.canXacNhan()).setParameter("mo", mo).setParameter("an", anHan)
                    .setParameter("han", han == null ? -1 : han).setParameter("u", n.userId)
                    .setParameter("tru", truMuon == null ? "" : truMuon.toString())
                    .setParameter("hanHuy", hanHuy == null ? -1 : hanHuy)
                    .setParameter("t", n.tenantId).setParameter("id", id)
                    .setParameter("maxAdvance", newMaxAdvance).setParameter("maxDaily", newMaxDaily)
                    .setParameter("minSession", newMinSession).setParameter("gap", newGap)
                    .setParameter("otherCoach", newAllowOtherCoach));
        }
        LuatPt sau = new LuatPt(in.canXacNhan(), mo, anHan, han, branch != 0L,
                newMaxAdvance, newMaxDaily, truMuon, hanHuy, newMinSession, newGap, newAllowOtherCoach);
        auditService.log("PtBookingPolicy", id, "UPDATE", luatMap(truoc), luatMap(sau), branch == 0L ? null : branch);
        return cauHinhView(branch == 0L ? null : String.valueOf(branch), sau);
    }

    private static Map<String, Object> luatMap(LuatPt l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("canXacNhan", l.canXacNhan());
        m.put("moCheckInTruocPhut", l.moCheckIn());
        m.put("anHanPhut", l.anHan());
        m.put("hanDoiLichPhut", l.hanDoiLich() == null ? "theo gói" : l.hanDoiLich());
        m.put("huyMuonTruBuoi", l.truHuyMuon() == null ? "theo gói" : l.truHuyMuon());
        m.put("hanHuyPhut", l.hanHuy());
        m.put("maxAdvanceDays", l.datTruocNgay());
        m.put("maxDailySessions", l.buoiMoiNgay());
        m.put("minSessionMinutes", l.minSession());
        m.put("sessionGapMinutes", l.sessionGap());
        m.put("allowOtherCoach", l.allowOtherCoach());
        m.put("rieng", l.rieng());
        return m;
    }

    /* ════════════════════════ Phần dùng chung khi ghi ════════════════════════ */

    /** Buổi PT đã khoá dòng booking, kèm các snapshot luật của gói. */
    private final class Buoi {
        long id, session, branch, khach, entitlement, serviceType, hlv;
        long batDau, ketThuc;
        Long hieuLucTu, hetHan;
        String trangThai, khachTen;
        int moiBuoi, luot, cancelCutoffPhut;
        boolean khongGioiHan, truVang, truHuyMuon, daTru;
        /* 31/10 — buổi tập thử F0 / FA: không gói, không trừ buổi (khongGioiHan = true). */
        boolean laThu;
        Long lead;
        Short soThu;
        String loaiKhach;

        boolean cho() {
            return "pending".equals(trangThai) || "confirmed".equals(trangThai);
        }

        boolean laHlv(Nguoi n) {
            return n.employeeId != null && n.employeeId == hlv;
        }
    }

    private Buoi khoaBuoi(Nguoi n, String bookingId) {
        long id = LeadFlow.parseId(bookingId, "buổi PT");
        Object[] r = motDong(em.createNativeQuery(SQL_KHOA_BUOI)
                .setParameter("t", n.tenantId).setParameter("b", id), "Không tìm thấy buổi PT.");
        Buoi b = new Buoi();
        b.id = id;
        b.session = lng(r[0]);
        b.branch = lng(r[1]);
        if (!n.clbXem.containsKey(b.branch)) throw ProblemException.notFound("Không tìm thấy buổi PT.");
        b.laThu = Boolean.TRUE.equals(r[2]);
        if (!b.laThu && r[4] == null) throw ProblemException.conflict("Buổi PT không gắn gói.");
        b.khach = lng(r[3]);
        b.entitlement = r[4] == null ? 0L : lng(r[4]);
        b.lead = lng(r[20]);
        b.soThu = r[21] == null ? null : ((Number) r[21]).shortValue();
        b.loaiKhach = (String) r[22];
        b.trangThai = (String) r[5];
        b.luot = ((Number) r[6]).intValue();
        b.batDau = lng(r[7]);
        b.ketThuc = lng(r[8]);
        b.serviceType = lng(r[9]);
        b.hlv = r[10] == null ? 0L : lng(r[10]);
        b.moiBuoi = ((Number) r[11]).intValue();
        b.khongGioiHan = Boolean.TRUE.equals(r[12]);
        b.truVang = Boolean.TRUE.equals(r[13]);
        b.truHuyMuon = Boolean.TRUE.equals(r[14]);
        b.cancelCutoffPhut = ((Number) r[15]).intValue();
        b.hieuLucTu = lng(r[16]);
        b.hetHan = lng(r[17]);
        b.daTru = Boolean.TRUE.equals(r[18]);
        b.khachTen = (String) r[19];
        if (b.laThu) b.khongGioiHan = true;
        return b;
    }

    private static final String SQL_KHOA_BUOI = """
            select s.id as session_id, s.branch_id, b.is_trial, b.customer_id, b.entitlement_id, b.status,
                   b.consumption_cycle,
                   cast(floor(extract(epoch from s.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from s.ends_at) * 1000) as bigint) as ket_thuc,
                   s.service_type_id,
                   (select ss.employee_id from session_staff ss where ss.session_id = s.id order by ss.id limit 1) as hlv_id,
                   coalesce(e.units_per_use, 1) as moi_buoi, coalesce(e.is_unlimited, false) as khong_gioi_han,
                   coalesce(m.deduct_no_show_snapshot, false) as tru_vang,
                   coalesce(m.deduct_late_cancel_snapshot, false) as tru_huy_muon,
                   coalesce(m.cancel_cutoff_minutes_snapshot, 0) as cancel_cutoff,
                   cast(floor(extract(epoch from m.valid_from) * 1000) as bigint) as hieu_luc_tu,
                   cast(floor(extract(epoch from m.valid_until) * 1000) as bigint) as het_han,
                   exists (select 1 from usage_ledger u
                            where u.booking_id = b.id and u.entry_type = 'consume'
                              and u.booking_cycle = b.consumption_cycle
                              and not exists (select 1 from usage_ledger r where r.reverses_entry_id = u.id)) as da_tru,
                   c.full_name, b.lead_id, b.trial_session_no, b.trial_customer_type
              from bookings b
              join sessions s on s.id = b.session_id
              join customers c on c.id = b.customer_id
              left join membership_entitlements e on e.id = b.entitlement_id
              left join memberships m on m.id = e.membership_id
             where b.tenant_id = :t and b.id = :b and s.session_kind = 'pt'
               for update of b
            """;

    /** Khoá dòng quyền lợi (nối tiếp mọi lệnh đặt / trừ trên cùng gói) và đọc thông tin gói. */
    private static final String SQL_KHOA_GOI = """
            select e.id, m.id as membership_id, m.status,
                   cast(floor(extract(epoch from m.valid_from) * 1000) as bigint) as hieu_luc_tu,
                   cast(floor(extract(epoch from m.valid_until) * 1000) as bigint) as het_han,
                   e.is_unlimited, e.units_per_use, e.service_type_id, e.participant_id, o.branch_id, e.usage_kind
              from membership_entitlements e
              join memberships m on m.id = e.membership_id
              join order_items oi on oi.id = m.order_item_id
              join orders o on o.id = oi.order_id
             where e.tenant_id = :t and e.id = :ent
               for update of e
            """;

    /** Người sử dụng gói còn hiệu lực (:p = 0 → người đầu tiên) + tổng số người. */
    private static final String SQL_NGUOI_DUNG = """
            select p.id, coalesce(p.customer_id, o.customer_id) as customer_id,
                   count(*) over () as so_nguoi, c.full_name
              from membership_participants p
              join memberships m on m.id = p.membership_id
              join order_items oi on oi.id = m.order_item_id
              join orders o on o.id = oi.order_id
              join customers c on c.id = coalesce(p.customer_id, o.customer_id)
             where p.tenant_id = :t and p.membership_id = :m
               and (p.valid_until is null or p.valid_until > now())
               and (:p = 0 or p.id = :p)
             order by p.is_bearer desc, p.id
            """;

    private int khaDung(long tenantId, long ent) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select (select coalesce(sum(u.delta_units), 0) from usage_ledger u
                                 where u.tenant_id = :t and u.entitlement_id = :e) as so_du,
                               (select coalesce(sum(b.reserved_units), 0) from bookings b
                                 where b.tenant_id = :t and b.entitlement_id = :e
                                   and b.status in ('pending', 'confirmed', 'checked_in')) as dang_giu
                        """)
                .setParameter("t", tenantId).setParameter("e", ent).getSingleResult();
        return (int) (lng(r[0]) - lng(r[1]));
    }

    /** HLV phải là nhân viên còn làm của tenant; nếu có vị trí PT thì phải ở CLB này. */
    private void kiemHlv(long tenantId, long hlv, long branch) {
        Object[] r = motDong(em.createNativeQuery("""
                        select e.employment_status,
                               exists (select 1 from employee_job_roles ejr join job_roles jr on jr.id = ejr.job_role_id
                                        where ejr.employee_id = e.id and jr.code in ('PT', 'GIAO_VIEN')
                                          and ejr.valid_from <= current_date
                                          and (ejr.valid_to is null or ejr.valid_to >= current_date)) as co_vi_tri,
                               exists (select 1 from employee_job_roles ejr join job_roles jr on jr.id = ejr.job_role_id
                                        where ejr.employee_id = e.id and jr.code in ('PT', 'GIAO_VIEN') and ejr.branch_id = :b
                                          and ejr.valid_from <= current_date
                                          and (ejr.valid_to is null or ejr.valid_to >= current_date)) as o_clb
                          from employees e
                         where e.tenant_id = :t and e.id = :e
                        """)
                .setParameter("t", tenantId).setParameter("e", hlv).setParameter("b", branch), "Không tìm thấy HLV.");
        if ("terminated".equals(r[0])) throw ProblemException.field(400, "HLV đã nghỉ việc.", "hlvId", "HLV đã nghỉ việc.");
        if (Boolean.TRUE.equals(r[1]) && !Boolean.TRUE.equals(r[2])) {
            throw ProblemException.field(400, "HLV không làm ở CLB này.", "hlvId", "HLV không có vị trí PT ở CLB này.");
        }
    }

    /**
     * Giờ hoạt động CLB (PTB-01, bảng {@code branch_operating_hours} V28): CLB đã khai giờ cho thứ đó
     * thì buổi phải nằm trọn trong giờ mở cửa; ngày nghỉ thì không đặt được. Chưa khai thì không chặn.
     */
    private void kiemGioMoCua(long tenantId, long branch, OffsetDateTime bd, OffsetDateTime kt, ZoneId zone) {
        LocalDate ngay = bd.atZoneSameInstant(zone).toLocalDate();
        Object row = em.createNativeQuery("""
                        select is_closed, cast(opens_at as varchar) as mo, cast(closes_at as varchar) as dong, closes_next_day
                          from branch_operating_hours
                         where tenant_id = :t and branch_id = :b and day_of_week = :d
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).setParameter("d", ngay.getDayOfWeek().getValue())
                .getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (row == null) return;
        Object[] r = (Object[]) row;
        if (Boolean.TRUE.equals(r[0])) throw ProblemException.conflict("CLB nghỉ vào ngày này (theo giờ hoạt động).");
        LocalTime mo = LocalTime.parse((String) r[1]);
        LocalTime dong = LocalTime.parse((String) r[2]);
        Instant moLuc = ngay.atTime(mo).atZone(zone).toInstant();
        Instant dongLuc = (Boolean.TRUE.equals(r[3]) ? ngay.plusDays(1) : ngay).atTime(dong).atZone(zone).toInstant();
        if (bd.toInstant().isBefore(moLuc) || kt.toInstant().isAfter(dongLuc)) {
            throw ProblemException.conflict("Ngoài giờ hoạt động của CLB (" + hhmm(mo) + "–" + hhmm(dong) + ").");
        }
    }

    private static String hhmm(LocalTime t) {
        return String.format("%02d:%02d", t.getHour(), t.getMinute());
    }

    /** "HH:mm dd/MM" theo giờ CLB — dùng trong thông báo lỗi. */
    private static String gio(long epochMs, ZoneId zone) {
        java.time.ZonedDateTime z = Instant.ofEpochMilli(epochMs).atZone(zone);
        return String.format("%02d:%02d %02d/%02d", z.getHour(), z.getMinute(), z.getDayOfMonth(), z.getMonthValue());
    }

    /**
     * Trùng lịch: HLV (buổi khác, hẹn tư vấn, nghỉ phép), khách (buổi đang giữ chỗ khác), và ca làm
     * (HLV có ca trong ngày đó thì phải nằm trong ca). {@code boQuaSession} = buổi đang được đổi.
     */
    private void kiemTrung(long tenantId, long hlv, long khach, long branch, OffsetDateTime bd, OffsetDateTime kt,
                           long boQuaSession, ZoneId zone) {
        Object[] r = (Object[]) em.createNativeQuery(SQL_TRUNG)
                .setParameter("t", tenantId).setParameter("hlv", hlv).setParameter("khach", khach)
                .setParameter("b", branch).setParameter("bd", bd).setParameter("kt", kt)
                .setParameter("bo", boQuaSession)
                .setParameter("ngayTu", bd.atZoneSameInstant(zone).toLocalDate().atStartOfDay(zone).toOffsetDateTime())
                .setParameter("ngayDen", bd.atZoneSameInstant(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toOffsetDateTime())
                .getSingleResult();
        if (Boolean.TRUE.equals(r[0])) throw ProblemException.conflict("HLV đã có buổi khác trùng giờ.");
        if (Boolean.TRUE.equals(r[1])) throw ProblemException.conflict("HLV có lịch hẹn tư vấn trùng giờ.");
        if (Boolean.TRUE.equals(r[2])) throw ProblemException.conflict("HLV nghỉ phép vào giờ này.");
        if (Boolean.TRUE.equals(r[6])) throw ProblemException.conflict("HLV đã chặn giờ này (lịch chặn).");
        if (Boolean.TRUE.equals(r[3])) throw ProblemException.conflict("Khách đã có lịch khác trùng giờ.");
        if (Boolean.TRUE.equals(r[4]) && !Boolean.TRUE.equals(r[5])) {
            throw ProblemException.conflict("Ngoài ca làm của HLV trong ngày này.");
        }
    }

    /**
     * S-12 — shortest session and the break between two sessions of a coach. Runs after the overlap check,
     * so any session found here is closer than the break but not overlapping.
     */
    private void checkSessionRules(Nguoi n, long branch, long coach, OffsetDateTime start, OffsetDateTime end,
                                   long excludedSession) {
        LuatPt rule = n.luat(branch);
        if (ChronoUnit.MINUTES.between(start, end) < rule.minSession()) {
            throw ProblemException.field(400, "Buổi tập quá ngắn: CLB quy định tối thiểu " + rule.minSession() + " phút.",
                    "thoiLuongPhut", "Tối thiểu " + rule.minSession() + " phút.");
        }
        if (rule.sessionGap() == 0) return;
        long tooClose = ((Number) em.createNativeQuery("""
                        select count(*) from session_staff ss join sessions s on s.id = ss.session_id
                         where ss.tenant_id = :t and ss.employee_id = :coach and s.id <> :excluded
                           and s.status <> 'cancelled' and s.starts_at < :until and s.ends_at > :since
                        """)
                .setParameter("t", n.tenantId).setParameter("coach", coach).setParameter("excluded", excludedSession)
                .setParameter("since", start.minusMinutes(rule.sessionGap()))
                .setParameter("until", end.plusMinutes(rule.sessionGap()))
                .getSingleResult()).longValue();
        if (tooClose > 0) {
            throw ProblemException.field(409, "HLV cần nghỉ ít nhất " + rule.sessionGap() + " phút giữa hai buổi.",
                    "batDau", "Chọn giờ cách buổi khác của HLV ít nhất " + rule.sessionGap() + " phút.");
        }
    }

    /** S-12 — when the club forbids other coaches, only users who may override can pick someone else. */
    private void checkAssignedCoach(Nguoi n, long branch, long entitlement, long coach) {
        if (n.luat(branch).allowOtherCoach() || n.overrideDuoc(branch)) return;
        Object assigned = em.createNativeQuery("""
                        select a.employee_id from membership_staff_assignments a
                          join membership_entitlements e on e.tenant_id = a.tenant_id and e.membership_id = a.membership_id
                         where a.tenant_id = :t and e.id = :ent and a.assignment_role = 'trainer'
                           and a.valid_from <= now() and (a.valid_until is null or a.valid_until > now())
                         order by a.valid_from desc, a.id desc
                         limit 1
                        """)
                .setParameter("t", n.tenantId).setParameter("ent", entitlement)
                .getResultList().stream().findFirst().orElse(null);
        if (assigned != null && ((Number) assigned).longValue() != coach) {
            throw ProblemException.field(403, "CLB chỉ cho đặt với HLV phụ trách của gói.", "hlvId",
                    "Chọn HLV phụ trách hoặc nhờ Quản lý đặt.");
        }
    }

    private static final String SQL_TRUNG = """
            select exists (select 1 from session_staff ss join sessions s on s.id = ss.session_id
                            where ss.tenant_id = :t and ss.employee_id = :hlv and s.id <> :bo
                              and s.status <> 'cancelled' and s.starts_at < :kt and s.ends_at > :bd) as hlv_buoi,
                   exists (select 1 from consultation_appointments a
                            where a.tenant_id = :t and a.employee_id = :hlv and a.status in ('scheduled', 'arrived')
                              and a.starts_at < :kt and a.ends_at > :bd) as hlv_tu_van,
                   exists (select 1 from leave_requests l
                            where l.tenant_id = :t and l.employee_id = :hlv and l.status = 'approved'
                              and l.starts_at < :kt and l.ends_at > :bd) as hlv_nghi,
                   exists (select 1 from bookings o join sessions x on x.id = o.session_id
                            where o.tenant_id = :t and o.customer_id = :khach and x.id <> :bo
                              and o.status in ('pending', 'confirmed', 'checked_in') and x.status <> 'cancelled'
                              and x.starts_at < :kt and x.ends_at > :bd) as khach_trung,
                   exists (select 1 from employee_shifts es
                            where es.tenant_id = :t and es.employee_id = :hlv and es.branch_id = :b
                              and es.status <> 'cancelled' and es.starts_at < :ngayDen and es.ends_at > :ngayTu) as co_ca,
                   exists (select 1 from employee_shifts es
                            where es.tenant_id = :t and es.employee_id = :hlv and es.branch_id = :b
                              and es.status <> 'cancelled' and es.starts_at <= :bd and es.ends_at >= :kt) as trong_ca,
                   exists (select 1 from employee_busy_blocks k
                            where k.tenant_id = :t and k.employee_id = :hlv and k.status = 'active'
                              and k.starts_at < :kt and k.ends_at > :bd) as hlv_chan
            """;

    private long taoBuoi(Nguoi n, long branch, long serviceType, long hlv, OffsetDateTime bd, OffsetDateTime kt,
                         String khachTen) {
        long session = soMoi("sessions");
        String ten = "PT · " + (khachTen == null ? "" : khachTen);
        chay(em.createNativeQuery("""
                        insert into sessions (id, tenant_id, branch_id, service_type_id, session_kind, name,
                                              starts_at, ends_at, capacity, status, created_by)
                        values (:id, :t, :b, :st, 'pt', :ten, :bd, :kt, 1, 'scheduled', :u)
                        """)
                .setParameter("id", session).setParameter("t", n.tenantId).setParameter("b", branch)
                .setParameter("st", serviceType).setParameter("ten", ten.length() > 150 ? ten.substring(0, 150) : ten)
                .setParameter("bd", bd).setParameter("kt", kt).setParameter("u", n.userId));
        chay(em.createNativeQuery("insert into session_staff (tenant_id, session_id, employee_id, staff_role) "
                        + "values (:t, :s, :e, 'instructor')")
                .setParameter("t", n.tenantId).setParameter("s", session).setParameter("e", hlv));
        return session;
    }

    /** PTP-08: gói PT của buổi còn 0 buổi và không còn lịch giữ buổi → Hết buổi; có lại buổi → Đang hiệu lực. */
    private void dongBoHetBuoi(Nguoi n, Buoi b) {
        if (tuDong == null || b.entitlement == 0) return;
        em.flush();
        Object m = em.createNativeQuery("select membership_id from membership_entitlements where tenant_id = :t and id = :e")
                .setParameter("t", n.tenantId).setParameter("e", b.entitlement)
                .getResultList().stream().findFirst().orElse(null);
        if (m != null) tuDong.capNhatHetBuoi(n.tenantId, ((Number) m).longValue());
    }

    /** Buổi tập thử: báo Lead (sự kiện, hẹn theo dõi, trừ vé trải nghiệm khi hoàn thành). */
    private void dongBoLead(Buoi b, String suKien) {
        if (!b.laThu || leadLenh == null) return;
        em.flush();
        leadLenh.tapThuDoiTuLichPt(b.id, suKien);
    }

    private void ketThucBuoi(Nguoi n, Buoi b, String trangThai, String ketQua) {
        chay(em.createNativeQuery("""
                        update sessions
                           set status = :st, operation_outcome = nullif(cast(:kq as text), ''),
                               actual_started_at = case when :kq = 'no_show' then actual_started_at
                                                        else coalesce(actual_started_at, least(now(), starts_at)) end,
                               actual_ended_at = case when :kq = 'no_show' then actual_ended_at else now() end,
                               updated_at = now()
                         where tenant_id = :t and id = :s
                        """)
                .setParameter("st", trangThai).setParameter("kq", ketQua)
                .setParameter("t", n.tenantId).setParameter("s", b.session));
        if ("completed".equals(trangThai) && !"no_show".equals(ketQua)) {
            // FOC session taught: snapshot the company's fixed teaching fee for payroll (V90).
            chay(em.createNativeQuery("""
                            update bookings b
                               set foc_teaching_fee = coalesce((select cast(nullif(t.settings #>> '{membership,focTeachingFee}', '') as numeric)
                                                                  from tenants t where t.id = b.tenant_id), 0)
                             where b.tenant_id = :t and b.id = :b and b.loai_buoi = 'foc'
                            """)
                    .setParameter("t", n.tenantId).setParameter("b", b.id));
        }
    }

    /** Trừ buổi cho lượt hiện tại của booking (uq_usage_booking_cycle chặn trừ hai lần). */
    private void tru(Nguoi n, Buoi b, String lyDo) {
        chay(em.createNativeQuery("""
                        insert into usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, booking_id,
                                                  booking_cycle, created_by, reason, idempotency_key)
                        values (:t, :e, 'consume', :d, :b, :luot, :u, :ly, :key)
                        """)
                .setParameter("t", n.tenantId).setParameter("e", b.entitlement).setParameter("d", -b.moiBuoi)
                .setParameter("b", b.id).setParameter("luot", b.luot).setParameter("u", n.userId)
                .setParameter("ly", lyDo).setParameter("key", "pt:consume:" + b.id + ":" + b.luot));
        b.daTru = true;
    }

    /** Hoàn buổi: đảo bút toán trừ của lượt hiện tại. */
    private void hoan(Nguoi n, Buoi b, String lyDo) {
        Object[] r = motDong(em.createNativeQuery("""
                        select u.id, u.delta_units from usage_ledger u
                         where u.tenant_id = :t and u.booking_id = :b and u.entry_type = 'consume' and u.booking_cycle = :luot
                           and not exists (select 1 from usage_ledger x where x.reverses_entry_id = u.id)
                        """)
                .setParameter("t", n.tenantId).setParameter("b", b.id).setParameter("luot", b.luot),
                "Không tìm thấy bút toán trừ buổi để hoàn.");
        long goc = lng(r[0]);
        chay(em.createNativeQuery("""
                        insert into usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, booking_id,
                                                  reverses_entry_id, created_by, reason, idempotency_key)
                        values (:t, :e, 'reversal', :d, :b, :goc, :u, :ly, :key)
                        """)
                .setParameter("t", n.tenantId).setParameter("e", b.entitlement).setParameter("d", -((Number) r[1]).intValue())
                .setParameter("b", b.id).setParameter("goc", goc).setParameter("u", n.userId)
                .setParameter("ly", lyDo).setParameter("key", "pt:reverse:" + goc));
        b.daTru = false;
    }

    private void suKien(Nguoi n, long booking, String tu, String den, String lyDo, String loai,
                        long tuSession, long denSession, String truoc, String sau) {
        chay(em.createNativeQuery("""
                        insert into booking_events (tenant_id, booking_id, from_status, to_status, actor_user_id, reason,
                                                    event_type, from_session_id, to_session_id, before_data, after_data)
                        values (:t, :b, nullif(cast(:tu as text), ''), :den, :u, nullif(cast(:ly as text), ''), :loai,
                                nullif(:tuS, 0), nullif(:denS, 0),
                                cast(nullif(cast(:truoc as text), '') as jsonb), cast(nullif(cast(:sau as text), '') as jsonb))
                        """)
                .setParameter("t", n.tenantId).setParameter("b", booking).setParameter("tu", chuoi(tu))
                .setParameter("den", den).setParameter("u", n.userId).setParameter("ly", chuoi(lyDo))
                .setParameter("loai", loai).setParameter("tuS", tuSession).setParameter("denS", denSession)
                .setParameter("truoc", chuoi(truoc)).setParameter("sau", chuoi(sau)));
    }

    private LichPtViews.BuoiPt motBuoi(Nguoi n, long booking) {
        em.flush();
        List<LichPtViews.BuoiPt> ds = buoi(n, " and b.id = :bk", Map.of("bk", booking));
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy buổi PT.");
        return ds.getFirst();
    }

    /** id kế tiếp của một bảng identity — chèn kèm id để không phụ thuộc INSERT … RETURNING. */
    private long soMoi(String bang) {
        return ((Number) em.createNativeQuery("select nextval(pg_get_serial_sequence('public." + bang + "', 'id'))")
                .getSingleResult()).longValue();
    }

    /**
     * PTB-02 — ba luật đặt / đổi lịch theo SRS (tham số theo CLB, mặc định mục 9):
     * <ul>
     *   <li>RV-T10: không đặt xa quá {@code datTruocNgay} ngày tới → {@code BOOKING_TOO_FAR_AHEAD};</li>
     *   <li>RV-T36: mỗi khách tối đa {@code buoiMoiNgay} buổi PT trong một ngày (giờ CLB) →
     *       {@code DAILY_SESSION_LIMIT};</li>
     *   <li>PAY-16: từ 03/11 kỳ trả góp quá hạn chỉ cảnh báo (check-in, thông báo Sale) — không chặn đặt lịch.</li>
     * </ul>
     *
     * @param boQua booking đang đổi lịch (không tự đếm chính nó); 0 khi đặt mới
     */
    private void kiemLuatDat(Nguoi n, long branch, long khach, long entitlement, OffsetDateTime batDau,
                             ZoneId zone, long boQua) {
        LuatPt luat = n.luat(branch);
        java.time.LocalDate ngay = batDau.atZoneSameInstant(zone).toLocalDate();
        java.time.LocalDate xaNhat = java.time.LocalDate.now(zone).plusDays(luat.datTruocNgay());
        if (ngay.isAfter(xaNhat)) {
            throw new ProblemException(400, "Chỉ đặt lịch PT trong " + luat.datTruocNgay() + " ngày tới (tới hết "
                    + xaNhat.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ").",
                    Map.of("batDau", List.of("Quá " + luat.datTruocNgay() + " ngày tới.")), "BOOKING_TOO_FAR_AHEAD");
        }
        OffsetDateTime dau = ngay.atStartOfDay(zone).toOffsetDateTime();
        long daDat = ((Number) em.createNativeQuery("""
                        select count(*) from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                         where b.tenant_id = :t and b.customer_id = :kh and s.session_kind = 'pt'
                           and b.status not in ('cancelled')
                           and s.starts_at >= :tu and s.starts_at < :den and b.id <> :bo
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khach)
                .setParameter("tu", dau).setParameter("den", dau.plusDays(1)).setParameter("bo", boQua)
                .getSingleResult()).longValue();
        if (daDat >= luat.buoiMoiNgay()) {
            throw new ProblemException(409, "Khách đã có " + daDat + " buổi PT trong ngày "
                    + ngay.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                    + " — tối đa " + luat.buoiMoiNgay() + " buổi / ngày.", null, "DAILY_SESSION_LIMIT");
        }
        /* PAY-16 — 03/11 (chủ repo): kỳ trả góp quá hạn CHỈ CẢNH BÁO, không chặn đặt lịch PT. Lễ tân thấy cảnh báo
           ở check-in, Sale phụ trách nhận thông báo (ThongBaoJobService.traGopQuaHan). */
    }

    /** executeUpdate; lỗi SLOT_CONFLICT của trigger chống trùng → 409. */
    private void chay(Query q) {
        try {
            q.executeUpdate();
        } catch (RuntimeException e) {
            for (Throwable c = e; c != null; c = c.getCause()) {
                String m = c.getMessage();
                if (m != null && m.contains("SLOT_CONFLICT")) {
                    throw ProblemException.conflict(m.contains("khách") ? "Khách đã có lịch khác trùng giờ."
                            : "HLV đã có buổi khác trùng giờ.");
                }
            }
            throw e;
        }
    }

    private static Object[] motDong(Query q, String khongThay) {
        Object r = q.getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        if (r == null) throw ProblemException.notFound(khongThay);
        return (Object[]) r;
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private ZoneId zoneCua(long tenantId, long branch) {
        if (branch <= 0) return ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        Object tz = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branch)
                .getResultList().stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
        try {
            return ZoneId.of(tz == null ? LeadFlow.MUI_GIO_MAC_DINH : tz.toString());
        } catch (Exception e) {
            return ZoneId.of(LeadFlow.MUI_GIO_MAC_DINH);
        }
    }

    private static LocalDate ngay(String v, String field, LocalDate macDinh) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return macDinh;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày phải có dạng YYYY-MM-DD.");
        }
    }

    /** Id lọc: trống = 0 (không lọc); sai định dạng = -1 (không khớp gì). */
    static long idLoc(String v) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return 0L;
        Long id = LeadFlow.parseIdOrNull(s);
        return id == null || id <= 0 ? -1L : id;
    }

    private static String chuoi(String s) {
        return s == null ? "" : s;
    }

    private static Long lng(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static String isoMs(Object epochMs) {
        if (epochMs == null) return null;
        return LeadFlow.iso(Instant.ofEpochMilli(((Number) epochMs).longValue()).atOffset(ZoneOffset.UTC));
    }
}
