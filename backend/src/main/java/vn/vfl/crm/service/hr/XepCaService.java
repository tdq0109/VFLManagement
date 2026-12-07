package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.nhanvien.XepCaViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.auth.UserProfileService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.time.DayOfWeek;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Xếp ca làm việc (SRS STF-03) và giờ hoạt động CLB (SYS-02).
 *
 * <h2>Dữ liệu</h2>
 * Không thêm bảng: {@code employee_shifts} (ca của từng nhân viên; ràng buộc
 * {@code ex_employee_shift_period} cấm hai ca chồng giờ của cùng một người, kể cả khác CLB),
 * {@code shift_templates} (mẫu ca theo CLB), {@code branch_operating_hours} (V28). Lịch PT
 * ({@code LichPtService}) đọc chính các bảng này: HLV có ca trong ngày thì buổi PT phải nằm
 * trong ca; CLB đã khai giờ thì buổi phải nằm trong giờ mở cửa.
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Một lệnh tạo nhiều ca (nhân viên × ngày); ô nào không tạo được thì bỏ qua và báo lý do
 *       (trùng ca khác, đang nghỉ phép / OFF đã duyệt, không làm ở CLB) — các ô còn lại vẫn tạo.</li>
 *   <li>Huỷ = {@code status = 'cancelled'} (không xoá). Không huỷ / thu hẹp được ca đang có buổi
 *       PT chưa diễn ra hoặc đang diễn ra nằm trong ca — phải đổi lịch các buổi đó trước.</li>
 *   <li>Ca ngoài giờ hoạt động CLB vẫn lưu được (ca mở cửa / dọn dẹp); màn tự cảnh báo.</li>
 *   <li>Sửa mẫu ca không đổi các ca đã xếp.</li>
 *   <li>Lịch chặn ({@code employee_busy_blocks}, STF-03 "lịch chặn"): khoảng nhân viên bận trong
 *       ngày (nghỉ giữa ca, việc nội bộ, việc riêng). Không chồng lịch chặn khác, nghỉ phép đã
 *       duyệt hay buổi PT đang giữ chỗ; Lịch PT coi là giờ bận và không cho đặt vào.</li>
 *   <li>Chế độ cá nhân ("Lịch làm của tôi", STF-03 tác nhân PT): nhân viên tự khai ca và lịch
 *       chặn của chính mình ở các CLB mình làm, chỉ cho ngày chưa qua; chỉ sửa / huỷ được ca do
 *       mình tự khai và chưa bắt đầu. Ca quản lý xếp thì chỉ xem.</li>
 *   <li>Mã lỗi: xung đột lịch {@code SCHEDULE_CONFLICT} (409), CLB không hợp lệ {@code INVALID_CLUB}.</li>
 * </ul>
 *
 * <h2>Quyền</h2>
 * Xem: như danh bạ Nhân sự ({@link NhanVienService#READ}). Xếp ca: {@link NhanVienService#WRITE}.
 * Mẫu ca + giờ hoạt động: ADMIN / DIRECTOR / MANAGER hoặc {@code BRANCH_MANAGE}. Luôn trong phạm vi
 * CLB của người thao tác. Chế độ cá nhân: mọi tài khoản đã gắn hồ sơ nhân viên.
 *
 * <p>SQL native, mốc thời gian lấy dạng epoch ms; không bind null.
 */
@Service
public class XepCaService {

    static final Set<String> VAI_TRO_XEP_CA = Set.of("ADMIN", "DIRECTOR", "MANAGER", "LEADER");
    static final Set<String> VAI_TRO_CAU_HINH = Set.of("ADMIN", "DIRECTOR", "MANAGER");
    private static final int TOI_DA_NGAY = 42;
    private static final int TOI_DA_O = 400;
    private static final String MUI_GIO = "Asia/Ho_Chi_Minh";

    @PersistenceContext
    private EntityManager em;

    private final AuditService audit;

    public XepCaService(AuditService audit) {
        this.audit = audit;
    }

    /* ════════════════════════ Ngữ cảnh ════════════════════════ */

    /** scope null = mọi CLB. */
    record Ctx(long tenantId, long userId, Set<Long> scope, boolean xepCa, boolean cauHinh, Long employeeId) {
        boolean thay(long branch) {
            return scope == null || scope.contains(branch);
        }
    }

    Ctx ctx() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        boolean all = UserProfileService.isAllLocations(p.getRoles());
        /* GĐ 1 (SRS v1.0): xếp ca = STAFF_MANAGE, giờ hoạt động CLB = CLUB_MANAGE. Giữ mã cũ
           EMPLOYEE_MANAGE / BRANCH_MANAGE vẫn tính (MaQuyenSrs); tên vai trò giữ cho DB chưa chạy
           tools/srs_vai_tro_quyen.sql. */
        boolean xep = VAI_TRO_XEP_CA.stream().anyMatch(TenantContext::hasRole)
                || TenantContext.hasPermission(MaQuyenSrs.STAFF_MANAGE);
        boolean ch = VAI_TRO_CAU_HINH.stream().anyMatch(TenantContext::hasRole)
                || TenantContext.hasPermission(MaQuyenSrs.CLUB_MANAGE);
        Object emp = em.createNativeQuery("select employee_id from users where tenant_id = :t and id = :u")
                .setParameter("t", p.getActiveTenantId()).setParameter("u", p.getUserId())
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        return new Ctx(p.getActiveTenantId(), p.getUserId(), all ? null : Set.copyOf(p.getBranchRoles().keySet()), xep, ch,
                emp == null ? null : ((Number) emp).longValue());
    }

    /** Lỗi xung đột lịch (SRS STF-03: SCHEDULE_CONFLICT). */
    static ProblemException xungDot(String title) {
        return new ProblemException(409, title, null, "SCHEDULE_CONFLICT");
    }

    private static ProblemException clbSai() {
        return new ProblemException(404, "Không tìm thấy CLB.", null, "INVALID_CLUB");
    }

    /** Chế độ cá nhân: phải có hồ sơ nhân viên gắn với tài khoản. */
    private Ctx ctxCaNhan() {
        Ctx c = ctx();
        if (c.employeeId() == null) {
            throw new ProblemException(403, "Tài khoản chưa gắn hồ sơ nhân viên — nhờ quản trị gắn trong màn Tài khoản.");
        }
        return c;
    }

    /** CLB nhân viên làm: CLB chính + CLB có vị trí còn hiệu lực (từ hôm nay). id → [tên, timezone]. */
    private Map<Long, Object[]> clbCuaNhanVien(long tenantId, long nv) {
        Map<Long, Object[]> out = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select b.id, b.name, b.timezone from branches b
                         where b.tenant_id = :t and b.is_active
                           and (b.id = (select home_branch_id from employees where tenant_id = :t and id = :e)
                                or exists (select 1 from employee_job_roles x where x.employee_id = :e and x.branch_id = b.id
                                              and (x.valid_to is null or x.valid_to >= current_date)))
                         order by b.id
                        """)
                .setParameter("t", tenantId).setParameter("e", nv).getResultList()) {
            Object[] r = (Object[]) row;
            out.put(lng(r[0]), r);
        }
        return out;
    }

    /** CLB trong chế độ cá nhân: phải là CLB mình làm. */
    private Object[] clbCaNhan(Ctx c, String locationId) {
        Long id = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(locationId));
        if (id == null) throw ProblemException.field(400, "Chọn một CLB.", "locationId", "Chọn CLB bạn làm.");
        Object[] r = clbCuaNhanVien(c.tenantId(), c.employeeId()).get(id);
        if (r == null) throw clbSai();
        return r;
    }

    /** CLB đang thao tác: phải có, phải trong phạm vi (không thì 404, không lộ là có). */
    private Object[] clb(Ctx c, String locationId) {
        Long id = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(locationId));
        if (id == null) throw ProblemException.field(400, "Chọn một CLB.", "locationId", "Chọn một CLB để xếp ca.");
        if (!c.thay(id)) throw clbSai();
        Object r = em.createNativeQuery("select id, name, timezone from branches where tenant_id = :t and id = :b and is_active")
                .setParameter("t", c.tenantId()).setParameter("b", id)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (r == null) throw clbSai();
        return (Object[]) r;
    }

    private static ZoneId zone(Object tz) {
        try {
            return ZoneId.of(tz == null ? MUI_GIO : tz.toString());
        } catch (Exception e) {
            return ZoneId.of(MUI_GIO);
        }
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public XepCaViews.BangCa bang(String locationId, String tuNgay, String denNgay) {
        Ctx c = ctx();
        List<XepCaViews.Clb> dsClb = new ArrayList<>();
        for (Object row : em.createNativeQuery("select id, name from branches where tenant_id = :t and is_active order by id")
                .setParameter("t", c.tenantId()).getResultList()) {
            Object[] r = (Object[]) row;
            if (c.thay(lng(r[0]))) dsClb.add(new XepCaViews.Clb(String.valueOf(lng(r[0])), (String) r[1]));
        }
        if (dsClb.isEmpty()) throw new ProblemException(403, "Bạn chưa có quyền ở CLB nào.");
        String loc = LeadFlow.trimToNull(locationId) == null ? dsClb.getFirst().id() : locationId;
        Object[] b = clb(c, loc);
        return dungBang(c, b, dsClb, tuNgay, denNgay, null,
                new XepCaViews.Quyen(c.xepCa(), c.cauHinh(), c.employeeId() != null), "quan-ly");
    }

    /** "Lịch làm của tôi": ca, nghỉ, lịch chặn của chính mình; CLB = các CLB mình làm. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public XepCaViews.BangCa bangCuaToi(String locationId, String tuNgay, String denNgay) {
        Ctx c = ctxCaNhan();
        Map<Long, Object[]> cua = clbCuaNhanVien(c.tenantId(), c.employeeId());
        if (cua.isEmpty()) throw new ProblemException(403, "Bạn chưa được phân công ở CLB nào (CLB chính / vị trí).");
        List<XepCaViews.Clb> dsClb = new ArrayList<>();
        cua.forEach((id, r) -> dsClb.add(new XepCaViews.Clb(String.valueOf(id), (String) r[1])));
        String loc = LeadFlow.trimToNull(locationId) == null ? dsClb.getFirst().id() : locationId;
        Object[] b = clbCaNhan(c, loc);
        return dungBang(c, b, dsClb, tuNgay, denNgay, c.employeeId(), new XepCaViews.Quyen(false, false, true), "ca-nhan");
    }

    /** {@code chiNv} khác null = chỉ một nhân viên (chế độ cá nhân). */
    private XepCaViews.BangCa dungBang(Ctx c, Object[] b, List<XepCaViews.Clb> dsClb, String tuNgay, String denNgay,
                                       Long chiNv, XepCaViews.Quyen quyen, String cheDo) {
        long branch = lng(b[0]);
        ZoneId z = zone(b[2]);

        LocalDate homNay = LocalDate.now(z);
        LocalDate tu = ngay(tuNgay, "tuNgay", homNay.with(DayOfWeek.MONDAY));
        LocalDate den = ngay(denNgay, "denNgay", tu.plusDays(6));
        if (den.isBefore(tu)) throw ProblemException.field(400, "Khoảng ngày không hợp lệ.", "denNgay", "Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        if (ChronoUnit.DAYS.between(tu, den) >= TOI_DA_NGAY) {
            throw ProblemException.field(400, "Khoảng ngày quá dài.", "denNgay", "Xem tối đa " + TOI_DA_NGAY + " ngày một lần.");
        }
        OffsetDateTime tuLuc = tu.atStartOfDay(z).toOffsetDateTime();
        OffsetDateTime denLuc = den.plusDays(1).atStartOfDay(z).toOffsetDateTime();

        /* Nhân viên của CLB (hoặc chỉ mình) */
        List<XepCaViews.NhanVien> nv = new ArrayList<>();
        List<Long> nvIds = new ArrayList<>();
        Query qNv = em.createNativeQuery(chiNv == null ? SQL_NHAN_VIEN : SQL_MOT_NHAN_VIEN)
                .setParameter("t", c.tenantId()).setParameter("b", branch)
                .setParameter("tu", tu.toString()).setParameter("den", den.toString());
        if (chiNv == null) qNv.setParameter("tuLuc", tuLuc).setParameter("denLuc", denLuc);
        else qNv.setParameter("e", chiNv);
        for (Object row : qNv.getResultList()) {
            Object[] r = (Object[]) row;
            long id = lng(r[0]);
            nvIds.add(id);
            String vt = (String) r[4];
            nv.add(new XepCaViews.NhanVien(String.valueOf(id), (String) r[1], (String) r[2],
                    vt == null || vt.isBlank() ? List.of() : Arrays.asList(vt.split(",")), (String) r[3]));
        }

        /* Ca (ở CLB này + ca ở CLB khác của các nhân viên đó, để thấy họ bận) */
        List<XepCaViews.Ca> ca = new ArrayList<>();
        List<XepCaViews.Nghi> nghi = new ArrayList<>();
        List<XepCaViews.Chan> chan = new ArrayList<>();
        if (!nvIds.isEmpty()) {
            for (Object row : em.createNativeQuery(SQL_CA + " and es.employee_id in (:nv) order by es.starts_at")
                    .setParameter("t", c.tenantId()).setParameter("tuLuc", tuLuc).setParameter("denLuc", denLuc)
                    .setParameter("nv", nvIds).getResultList()) {
                ca.add(caView((Object[]) row));
            }
            for (Object row : em.createNativeQuery(SQL_NGHI)
                    .setParameter("t", c.tenantId()).setParameter("tuLuc", tuLuc).setParameter("denLuc", denLuc)
                    .setParameter("nv", nvIds).getResultList()) {
                Object[] r = (Object[]) row;
                nghi.add(new XepCaViews.Nghi(String.valueOf(lng(r[0])), isoMs(r[1]), isoMs(r[2]), (String) r[3], (String) r[4]));
            }
            for (Object row : em.createNativeQuery(SQL_CHAN + " and k.employee_id in (:nv) order by k.starts_at")
                    .setParameter("t", c.tenantId()).setParameter("tuLuc", tuLuc).setParameter("denLuc", denLuc)
                    .setParameter("nv", nvIds).getResultList()) {
                chan.add(chanView((Object[]) row, c, quyen.xepCa()));
            }
        }
        return new XepCaViews.BangCa(new XepCaViews.Clb(String.valueOf(branch), (String) b[1]), dsClb,
                tu.toString(), den.toString(), gioMoCua(c.tenantId(), branch), mau(c.tenantId(), branch),
                nv, ca, nghi, chan, quyen, cheDo, c.employeeId() == null ? null : String.valueOf(c.employeeId()));
    }

    private static final String SQL_NHAN_VIEN = """
            select e.id, e.employee_code, e.full_name, e.employment_status,
                   (select string_agg(distinct jr.code, ',')
                      from employee_job_roles ejr join job_roles jr on jr.id = ejr.job_role_id
                     where ejr.employee_id = e.id and ejr.branch_id = :b
                       and ejr.valid_from <= cast(:den as date)
                       and (ejr.valid_to is null or ejr.valid_to >= cast(:tu as date))) as vi_tri
              from employees e
             where e.tenant_id = :t and e.employment_status <> 'terminated'
               and (e.home_branch_id = :b
                    or exists (select 1 from employee_job_roles x
                                where x.employee_id = e.id and x.branch_id = :b
                                  and x.valid_from <= cast(:den as date)
                                  and (x.valid_to is null or x.valid_to >= cast(:tu as date)))
                    or exists (select 1 from employee_shifts s
                                where s.employee_id = e.id and s.branch_id = :b and s.status <> 'cancelled'
                                  and s.starts_at < :denLuc and s.ends_at > :tuLuc))
             order by e.full_name, e.id
            """;

    private static final String SQL_MOT_NHAN_VIEN = """
            select e.id, e.employee_code, e.full_name, e.employment_status,
                   (select string_agg(distinct jr.code, ',')
                      from employee_job_roles ejr join job_roles jr on jr.id = ejr.job_role_id
                     where ejr.employee_id = e.id and ejr.branch_id = :b
                       and ejr.valid_from <= cast(:den as date)
                       and (ejr.valid_to is null or ejr.valid_to >= cast(:tu as date))) as vi_tri
              from employees e
             where e.tenant_id = :t and e.id = :e
            """;

    private static final String SQL_CHAN = """
            select k.id, k.employee_id, k.branch_id,
                   cast(floor(extract(epoch from k.starts_at) * 1000) as bigint),
                   cast(floor(extract(epoch from k.ends_at) * 1000) as bigint),
                   k.block_kind, k.reason, k.is_private,
                   exists (select 1 from users u where u.id = k.created_by and u.employee_id = k.employee_id) as tu_khai
              from employee_busy_blocks k
             where k.tenant_id = :t and k.status = 'active'
               and k.starts_at < :denLuc and k.ends_at > :tuLuc
            """;

    /** Lý do riêng tư chỉ hiện cho chính nhân viên hoặc người xếp ca. */
    private static XepCaViews.Chan chanView(Object[] r, Ctx c, boolean xemHet) {
        long nv = lng(r[1]);
        boolean rieng = Boolean.TRUE.equals(r[7]);
        boolean xem = !rieng || xemHet || (c.employeeId() != null && c.employeeId() == nv);
        return new XepCaViews.Chan(String.valueOf(lng(r[0])), String.valueOf(nv), r[2] == null ? null : String.valueOf(lng(r[2])),
                isoMs(r[3]), isoMs(r[4]), (String) r[5], xem ? (String) r[6] : null, rieng, Boolean.TRUE.equals(r[8]));
    }

    private static final String SQL_CA = """
            select es.id, es.employee_id, es.branch_id, br.name,
                   cast(floor(extract(epoch from es.starts_at) * 1000) as bigint) as bat_dau,
                   cast(floor(extract(epoch from es.ends_at) * 1000) as bigint) as ket_thuc,
                   es.shift_template_id, st.name as mau_ten, es.expected_break_minutes, es.status,
                   (select count(*) from session_staff ss
                      join sessions s2 on s2.id = ss.session_id
                      join bookings bk on bk.session_id = s2.id
                     where ss.employee_id = es.employee_id and s2.session_kind = 'pt' and s2.status <> 'cancelled'
                       and bk.status in ('pending', 'confirmed', 'checked_in', 'completed')
                       and s2.starts_at >= es.starts_at and s2.ends_at <= es.ends_at) as so_buoi,
                   exists (select 1 from users u where u.id = es.assigned_by and u.employee_id = es.employee_id) as tu_khai
              from employee_shifts es
              join branches br on br.id = es.branch_id
              left join shift_templates st on st.id = es.shift_template_id
             where es.tenant_id = :t and es.status <> 'cancelled'
               and es.starts_at < :denLuc and es.ends_at > :tuLuc
            """;

    private static final String SQL_NGHI = """
            select l.employee_id,
                   cast(floor(extract(epoch from l.starts_at) * 1000) as bigint),
                   cast(floor(extract(epoch from l.ends_at) * 1000) as bigint),
                   l.leave_type, l.status
              from leave_requests l
             where l.tenant_id = :t and l.status in ('approved', 'requested')
               and l.starts_at < :denLuc and l.ends_at > :tuLuc and l.employee_id in (:nv)
             order by l.starts_at
            """;

    private static XepCaViews.Ca caView(Object[] r) {
        return new XepCaViews.Ca(String.valueOf(lng(r[0])), String.valueOf(lng(r[1])), String.valueOf(lng(r[2])),
                (String) r[3], isoMs(r[4]), isoMs(r[5]), r[6] == null ? null : String.valueOf(lng(r[6])),
                (String) r[7], ((Number) r[8]).intValue(), (String) r[9], ((Number) r[10]).intValue(),
                Boolean.TRUE.equals(r[11]));
    }

    private List<XepCaViews.GioMoCua> gioMoCua(long tenantId, long branch) {
        List<XepCaViews.GioMoCua> out = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select day_of_week, is_closed, cast(opens_at as varchar), cast(closes_at as varchar), closes_next_day
                          from branch_operating_hours where tenant_id = :t and branch_id = :b order by day_of_week
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).getResultList()) {
            Object[] r = (Object[]) row;
            out.add(new XepCaViews.GioMoCua(((Number) r[0]).intValue(), Boolean.TRUE.equals(r[1]),
                    hhmm((String) r[2]), hhmm((String) r[3]), Boolean.TRUE.equals(r[4])));
        }
        return out;
    }

    private List<XepCaViews.Mau> mau(long tenantId, long branch) {
        List<XepCaViews.Mau> out = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select st.id, st.code, st.name, cast(st.start_time as varchar), cast(st.end_time as varchar),
                               st.end_day_offset, st.expected_break_minutes,
                               (select count(*) from employee_shifts s where s.shift_template_id = st.id
                                   and s.status = 'scheduled' and s.starts_at > now()) as sap_toi
                          from shift_templates st
                         where st.tenant_id = :t and st.branch_id = :b
                         order by st.start_time, st.code
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).getResultList()) {
            Object[] r = (Object[]) row;
            out.add(new XepCaViews.Mau(String.valueOf(lng(r[0])), (String) r[1], (String) r[2], hhmm((String) r[3]),
                    hhmm((String) r[4]), ((Number) r[5]).intValue() == 1, ((Number) r[6]).intValue(),
                    ((Number) r[7]).intValue()));
        }
        return out;
    }

    /* ════════════════════════ Ca ════════════════════════ */

    /** Giờ một ca trong ngày {@code d} theo mẫu hoặc giờ nhập tay. */
    private record Gio(LocalTime bd, LocalTime kt, boolean quaDem, int nghi, Long mauId) {
        OffsetDateTime batDau(LocalDate d, ZoneId z) {
            return d.atTime(bd).atZone(z).toOffsetDateTime();
        }

        OffsetDateTime ketThuc(LocalDate d, ZoneId z) {
            return (quaDem ? d.plusDays(1) : d).atTime(kt).atZone(z).toOffsetDateTime();
        }
    }

    private Gio gio(Ctx c, long branch, String mauId, String batDau, String ketThuc, Boolean quaDem, Integer nghi) {
        Long mau = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(mauId));
        if (mau != null) {
            Object[] r = motDong(em.createNativeQuery("""
                            select cast(start_time as varchar), cast(end_time as varchar), end_day_offset, expected_break_minutes
                              from shift_templates where tenant_id = :t and id = :m and branch_id = :b
                            """)
                    .setParameter("t", c.tenantId()).setParameter("m", mau).setParameter("b", branch), "Không tìm thấy mẫu ca.");
            return new Gio(LocalTime.parse((String) r[0]), LocalTime.parse((String) r[1]),
                    ((Number) r[2]).intValue() == 1, ((Number) r[3]).intValue(), mau);
        }
        ProblemException.Errors errors = new ProblemException.Errors();
        LocalTime bd = gioPhut(batDau, "batDau", errors);
        LocalTime kt = gioPhut(ketThuc, "ketThuc", errors);
        int n = nghi == null ? 0 : nghi;
        if (n < 0 || n > 240) errors.add("nghiGiuaCaPhut", "Nghỉ giữa ca từ 0 đến 240 phút.");
        errors.throwIfAny("Giờ ca chưa hợp lệ.");
        boolean qd = Boolean.TRUE.equals(quaDem) || !kt.isAfter(bd);
        Gio g = new Gio(bd, kt, qd, n, null);
        kiemThoiLuong(g);
        return g;
    }

    private static void kiemThoiLuong(Gio g) {
        long phut = ChronoUnit.MINUTES.between(g.bd(), g.kt()) + (g.quaDem() ? 24 * 60 : 0);
        if (phut < 30 || phut > 16 * 60) {
            throw ProblemException.field(400, "Thời lượng ca không hợp lệ.", "ketThuc", "Ca dài từ 30 phút đến 16 giờ.");
        }
        if (g.nghi() >= phut) {
            throw ProblemException.field(400, "Nghỉ giữa ca quá dài.", "nghiGiuaCaPhut", "Nghỉ giữa ca phải ngắn hơn ca.");
        }
    }

    /** Tạo ca cho nhiều nhân viên × nhiều ngày. Ô không tạo được thì bỏ qua, báo lý do. */
    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public XepCaViews.KetQua taoCa(XepCaViews.TaoCa in) {
        Ctx c = ctx();
        if (!c.xepCa()) throw new ProblemException(403, "Bạn không có quyền xếp ca.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin ca.");
        Object[] b = clb(c, in.locationId());
        long branch = lng(b[0]);
        return taoCaLoi(c, branch, zone(b[2]), ids(in.nhanVienIds()), in, nhanVienCuaClb(c.tenantId(), branch), false);
    }

    /** Nhân viên tự khai ca của mình (chế độ cá nhân) — chỉ ngày / giờ chưa qua. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public XepCaViews.KetQua taoCaCuaToi(XepCaViews.TaoCa in) {
        Ctx c = ctxCaNhan();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin ca.");
        Object[] b = clbCaNhan(c, in.locationId());
        return taoCaLoi(c, lng(b[0]), zone(b[2]), new LinkedHashSet<>(List.of(c.employeeId())), in, null, true);
    }

    private static Set<Long> ids(List<String> ds) {
        Set<Long> out = new LinkedHashSet<>();
        for (String s : ds == null ? List.<String>of() : ds) {
            Long id = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(s));
            if (id != null) out.add(id);
        }
        return out;
    }

    private Set<LocalDate> ngays(List<String> ds) {
        Set<LocalDate> ngays = new java.util.TreeSet<>();
        for (String s : ds == null ? List.<String>of() : ds) ngays.add(ngay(s, "ngays", null));
        if (ngays.isEmpty()) throw ProblemException.field(400, "Chọn ngày.", "ngays", "Chọn ít nhất một ngày.");
        return ngays;
    }

    private XepCaViews.KetQua taoCaLoi(Ctx c, long branch, ZoneId z, Set<Long> nvIds, XepCaViews.TaoCa in,
                                       Set<Long> cuaClb, boolean caNhan) {
        Set<LocalDate> ngays = ngays(in.ngays());
        if (nvIds.isEmpty()) throw ProblemException.field(400, "Chọn nhân viên.", "nhanVienIds", "Chọn ít nhất một nhân viên.");
        if ((long) nvIds.size() * ngays.size() > TOI_DA_O) {
            throw ProblemException.badRequest("Tối đa " + TOI_DA_O + " ô mỗi lần.");
        }
        Gio g = gio(c, branch, in.mauId(), in.batDau(), in.ketThuc(), in.quaDem(), in.nghiGiuaCaPhut());
        OffsetDateTime bayGio = OffsetDateTime.now();

        int tao = 0;
        long caDau = 0; // audit_logs.entity_id bắt buộc: ca đầu của đợt, cả đợt nằm trong after_data
        List<XepCaViews.BoQua> boQua = new ArrayList<>();
        for (long nv : nvIds) {
            for (LocalDate d : ngays) {
                OffsetDateTime bd = g.batDau(d, z);
                OffsetDateTime kt = g.ketThuc(d, z);
                if (caNhan && !bd.isAfter(bayGio)) {
                    boQua.add(new XepCaViews.BoQua(String.valueOf(nv), d.toString(), "Giờ bắt đầu đã qua."));
                    continue;
                }
                String ly = lyDoKhongTao(c, nv, bd, kt, 0L, cuaClb, z);
                if (ly != null) {
                    boQua.add(new XepCaViews.BoQua(String.valueOf(nv), d.toString(), ly));
                    continue;
                }
                long ca = chen(c, nv, branch, g, bd, kt);
                if (tao++ == 0) caDau = ca;
            }
        }
        if (tao > 0) {
            audit.log("EmployeeShift", caDau, caNhan ? "TU_KHAI_CA" : "XEP_CA",
                    Map.of(), Map.of("clb", branch, "soCa", tao, "nhanVien", nvIds.toString(), "ngay", ngays.toString(),
                            "gio", g.bd() + "-" + g.kt() + (g.quaDem() ? "+1" : "")), branch);
        }
        return new XepCaViews.KetQua(tao, boQua);
    }

    private Set<Long> nhanVienCuaClb(long tenantId, long branch) {
        Set<Long> out = new HashSet<>();
        for (Object o : em.createNativeQuery("""
                        select e.id from employees e
                         where e.tenant_id = :t and e.employment_status <> 'terminated'
                           and (e.home_branch_id = :b
                                or exists (select 1 from employee_job_roles x where x.employee_id = e.id and x.branch_id = :b
                                              and (x.valid_to is null or x.valid_to >= current_date)))
                        """)
                .setParameter("t", tenantId).setParameter("b", branch).getResultList()) {
            out.add(lng(o));
        }
        return out;
    }

    /** Lý do không tạo / không đổi được ca, hoặc null nếu được. {@code boQua} = ca đang sửa. */
    private String lyDoKhongTao(Ctx c, long nv, OffsetDateTime bd, OffsetDateTime kt, long boQua,
                                Set<Long> cuaClb, ZoneId z) {
        if (cuaClb != null && !cuaClb.contains(nv)) return "Nhân viên không làm ở CLB này.";
        Object nghiViec = em.createNativeQuery("""
                        select to_char(end_date, 'DD/MM/YYYY') from employees
                         where tenant_id = :t and id = :e and end_date is not null and end_date < cast(:d as date)
                        """)
                .setParameter("t", c.tenantId()).setParameter("e", nv)
                .setParameter("d", bd.atZoneSameInstant(z).toLocalDate().toString())
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (nghiViec != null) return "Nhân viên nghỉ việc từ sau " + nghiViec + ".";
        Object trung = em.createNativeQuery("""
                        select b.name || ' ' || to_char(es.starts_at at time zone :z, 'HH24:MI') || '–'
                               || to_char(es.ends_at at time zone :z, 'HH24:MI')
                          from employee_shifts es join branches b on b.id = es.branch_id
                         where es.tenant_id = :t and es.employee_id = :e and es.status <> 'cancelled' and es.id <> :bo
                           and es.starts_at < :kt and es.ends_at > :bd
                         order by es.starts_at limit 1
                        """)
                .setParameter("z", z.getId()).setParameter("t", c.tenantId()).setParameter("e", nv)
                .setParameter("bo", boQua).setParameter("kt", kt).setParameter("bd", bd)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (trung != null) return "Trùng ca khác: " + trung + ".";
        Object nghi = em.createNativeQuery("""
                        select leave_type from leave_requests
                         where tenant_id = :t and employee_id = :e and status = 'approved'
                           and starts_at < :kt and ends_at > :bd
                         limit 1
                        """)
                .setParameter("t", c.tenantId()).setParameter("e", nv).setParameter("kt", kt).setParameter("bd", bd)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (nghi != null) return "weekly_off".equals(nghi) ? "Ngày OFF đã duyệt." : "Đang nghỉ phép đã duyệt.";
        return null;
    }

    private long chen(Ctx c, long nv, long branch, Gio g, OffsetDateTime bd, OffsetDateTime kt) {
        long id = soMoi("employee_shifts");
        chay(em.createNativeQuery("""
                        insert into employee_shifts (id, tenant_id, employee_id, branch_id, shift_template_id,
                                                     starts_at, ends_at, expected_break_minutes, status, assigned_by,
                                                     created_at, updated_at)
                        values (:id, :t, :e, :b, nullif(:m, 0), :bd, :kt, :n, 'scheduled', :u, now(), now())
                        """)
                .setParameter("id", id).setParameter("t", c.tenantId()).setParameter("e", nv).setParameter("b", branch)
                .setParameter("m", g.mauId() == null ? 0L : g.mauId()).setParameter("bd", bd).setParameter("kt", kt)
                .setParameter("n", g.nghi()).setParameter("u", c.userId()));
        return id;
    }

    /** Ca đã khoá dòng: id, nhân viên, CLB, bắt đầu, kết thúc (ms), trạng thái, timezone. */
    private Object[] khoaCa(Ctx c, String caId) {
        return khoaCa(c, caId, false);
    }

    /**
     * {@code caNhan}: ca phải của chính mình, do mình tự khai ({@code assigned_by} = mình) và chưa
     * bắt đầu; không xét phạm vi CLB của vai trò.
     */
    private Object[] khoaCa(Ctx c, String caId, boolean caNhan) {
        Long id = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(caId));
        if (id == null) throw ProblemException.notFound("Không tìm thấy ca.");
        Object[] r = motDong(em.createNativeQuery("""
                        select es.id, es.employee_id, es.branch_id,
                               cast(floor(extract(epoch from es.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from es.ends_at) * 1000) as bigint),
                               es.status, b.timezone, es.assigned_by
                          from employee_shifts es join branches b on b.id = es.branch_id
                         where es.tenant_id = :t and es.id = :id
                           for update of es
                        """)
                .setParameter("t", c.tenantId()).setParameter("id", id), "Không tìm thấy ca.");
        if (caNhan) {
            if (!Objects.equals(lng(r[1]), c.employeeId())) throw ProblemException.notFound("Không tìm thấy ca.");
            if (lng(r[7]) != c.userId()) {
                throw new ProblemException(403, "Ca này do quản lý xếp — nhờ quản lý sửa / huỷ.");
            }
            if (lng(r[3]) <= System.currentTimeMillis()) {
                throw xungDot("Ca đã bắt đầu — không tự sửa / huỷ được nữa, nhờ quản lý.");
            }
        } else if (!c.thay(lng(r[2]))) {
            throw ProblemException.notFound("Không tìm thấy ca.");
        }
        if (!"scheduled".equals(r[5])) throw xungDot("Ca đã huỷ hoặc đã chốt, không sửa / huỷ được nữa.");
        return r;
    }

    /** Số buổi PT chưa xong của nhân viên nằm trong [bd, kt) mà KHÔNG nằm trọn trong khoảng mới (0 = huỷ). */
    private int buoiPtBiAnhHuong(long tenantId, long nv, long bdCu, long ktCu, long bdMoi, long ktMoi) {
        Number n = (Number) em.createNativeQuery("""
                        select count(*) from session_staff ss
                          join sessions s on s.id = ss.session_id
                          join bookings bk on bk.session_id = s.id
                         where ss.tenant_id = :t and ss.employee_id = :e and s.session_kind = 'pt' and s.status <> 'cancelled'
                           and bk.status in ('pending', 'confirmed', 'checked_in')
                           and s.starts_at >= to_timestamp(:bdc / 1000.0) and s.ends_at <= to_timestamp(:ktc / 1000.0)
                           and not (s.starts_at >= to_timestamp(:bdm / 1000.0) and s.ends_at <= to_timestamp(:ktm / 1000.0))
                        """)
                .setParameter("t", tenantId).setParameter("e", nv)
                .setParameter("bdc", bdCu).setParameter("ktc", ktCu).setParameter("bdm", bdMoi).setParameter("ktm", ktMoi)
                .getSingleResult();
        return n.intValue();
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public XepCaViews.Ca suaCa(String caId, XepCaViews.SuaCa in) {
        Ctx c = ctx();
        if (!c.xepCa()) throw new ProblemException(403, "Bạn không có quyền xếp ca.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin ca.");
        return suaCaLoi(c, khoaCa(c, caId), in, false);
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    public XepCaViews.Ca suaCaCuaToi(String caId, XepCaViews.SuaCa in) {
        Ctx c = ctxCaNhan();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin ca.");
        return suaCaLoi(c, khoaCa(c, caId, true), in, true);
    }

    private XepCaViews.Ca suaCaLoi(Ctx c, Object[] r, XepCaViews.SuaCa in, boolean caNhan) {
        long id = lng(r[0]), nv = lng(r[1]), branch = lng(r[2]);
        ZoneId z = zone(r[6]);
        LocalDate d = Instant.ofEpochMilli(lng(r[3])).atZone(z).toLocalDate();
        Gio g = gio(c, branch, in.mauId(), in.batDau(), in.ketThuc(), in.quaDem(), in.nghiGiuaCaPhut());
        OffsetDateTime bd = g.batDau(d, z), kt = g.ketThuc(d, z);
        if (caNhan && !bd.isAfter(OffsetDateTime.now())) throw xungDot("Giờ bắt đầu mới đã qua.");
        String ly = lyDoKhongTao(c, nv, bd, kt, id, null, z);
        if (ly != null) throw xungDot(ly);
        int pt = buoiPtBiAnhHuong(c.tenantId(), nv, lng(r[3]), lng(r[4]), bd.toInstant().toEpochMilli(), kt.toInstant().toEpochMilli());
        if (pt > 0) {
            throw xungDot("Có " + pt + " buổi PT sẽ nằm ngoài ca mới — đổi lịch các buổi đó trước.");
        }
        chay(em.createNativeQuery("""
                        update employee_shifts set starts_at = :bd, ends_at = :kt, shift_template_id = nullif(:m, 0),
                               expected_break_minutes = :n, updated_at = now()
                         where tenant_id = :t and id = :id
                        """)
                .setParameter("bd", bd).setParameter("kt", kt).setParameter("m", g.mauId() == null ? 0L : g.mauId())
                .setParameter("n", g.nghi()).setParameter("t", c.tenantId()).setParameter("id", id));
        audit.log("EmployeeShift", id, caNhan ? "TU_SUA_CA" : "SUA_CA", Map.of("batDau", isoMs(r[3]), "ketThuc", isoMs(r[4])),
                Map.of("batDau", isoMs(bd.toInstant().toEpochMilli()), "ketThuc", isoMs(kt.toInstant().toEpochMilli())), branch);
        return motCa(c, id);
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public void huyCa(String caId) {
        Ctx c = ctx();
        if (!c.xepCa()) throw new ProblemException(403, "Bạn không có quyền xếp ca.");
        huyCaLoi(c, khoaCa(c, caId), false);
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    public void huyCaCuaToi(String caId) {
        Ctx c = ctxCaNhan();
        huyCaLoi(c, khoaCa(c, caId, true), true);
    }

    private void huyCaLoi(Ctx c, Object[] r, boolean caNhan) {
        long id = lng(r[0]);
        int pt = buoiPtBiAnhHuong(c.tenantId(), lng(r[1]), lng(r[3]), lng(r[4]), 0L, 0L);
        if (pt > 0) {
            throw xungDot("HLV có " + pt + " buổi PT trong ca này — đổi lịch hoặc huỷ các buổi đó trước.");
        }
        chay(em.createNativeQuery("update employee_shifts set status = 'cancelled', updated_at = now() where tenant_id = :t and id = :id")
                .setParameter("t", c.tenantId()).setParameter("id", id));
        audit.log("EmployeeShift", id, caNhan ? "TU_HUY_CA" : "HUY_CA", Map.of("batDau", isoMs(r[3]), "ketThuc", isoMs(r[4])),
                Map.of("trangThai", "cancelled"), lng(r[2]));
    }

    /** Chép mọi ca của CLB trong tuần {@code tuTuan} sang tuần {@code denTuan} (cùng thứ, cùng giờ). */
    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public XepCaViews.KetQua chepTuan(XepCaViews.ChepTuan in) {
        Ctx c = ctx();
        if (!c.xepCa()) throw new ProblemException(403, "Bạn không có quyền xếp ca.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin.");
        Object[] b = clb(c, in.locationId());
        long branch = lng(b[0]);
        ZoneId z = zone(b[2]);
        LocalDate tu = ngay(in.tuTuan(), "tuTuan", null).with(DayOfWeek.MONDAY);
        LocalDate den = ngay(in.denTuan(), "denTuan", null).with(DayOfWeek.MONDAY);
        if (tu.equals(den)) throw ProblemException.field(400, "Hai tuần trùng nhau.", "denTuan", "Chọn tuần khác tuần nguồn.");
        long lech = ChronoUnit.DAYS.between(tu, den);
        LocalDate homNay = LocalDate.now(z);
        Set<Long> cuaClb = nhanVienCuaClb(c.tenantId(), branch);

        int tao = 0;
        long caDau = 0;
        List<XepCaViews.BoQua> boQua = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select es.employee_id, cast(floor(extract(epoch from es.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from es.ends_at) * 1000) as bigint),
                               coalesce(es.shift_template_id, 0), es.expected_break_minutes
                          from employee_shifts es
                         where es.tenant_id = :t and es.branch_id = :b and es.status <> 'cancelled'
                           and es.starts_at >= :tuLuc and es.starts_at < :denLuc
                         order by es.starts_at
                        """)
                .setParameter("t", c.tenantId()).setParameter("b", branch)
                .setParameter("tuLuc", tu.atStartOfDay(z).toOffsetDateTime())
                .setParameter("denLuc", tu.plusDays(7).atStartOfDay(z).toOffsetDateTime()).getResultList()) {
            Object[] r = (Object[]) row;
            long nv = lng(r[0]);
            /* Giữ giờ đồng hồ theo giờ CLB (không cộng thẳng 7×24h — an toàn cả khi đổi múi giờ). */
            var bdCu = Instant.ofEpochMilli(lng(r[1])).atZone(z);
            var ktCu = Instant.ofEpochMilli(lng(r[2])).atZone(z);
            OffsetDateTime bd = bdCu.plusDays(lech).toOffsetDateTime();
            OffsetDateTime kt = ktCu.plusDays(lech).toOffsetDateTime();
            LocalDate d = bd.atZoneSameInstant(z).toLocalDate();
            if (d.isBefore(homNay)) {
                boQua.add(new XepCaViews.BoQua(String.valueOf(nv), d.toString(), "Ngày đã qua."));
                continue;
            }
            String ly = lyDoKhongTao(c, nv, bd, kt, 0L, cuaClb, z);
            if (ly != null) {
                boQua.add(new XepCaViews.BoQua(String.valueOf(nv), d.toString(), ly));
                continue;
            }
            long mau = lng(r[3]);
            long ca = chen(c, nv, branch, new Gio(bdCu.toLocalTime(), ktCu.toLocalTime(), false, ((Number) r[4]).intValue(),
                    mau == 0 ? null : mau), bd, kt);
            if (tao++ == 0) caDau = ca;
        }
        if (tao > 0) {
            audit.log("EmployeeShift", caDau, "CHEP_TUAN", Map.of("tuTuan", tu.toString()),
                    Map.of("denTuan", den.toString(), "soCa", tao, "clb", branch), branch);
        }
        return new XepCaViews.KetQua(tao, boQua);
    }

    private XepCaViews.Ca motCa(Ctx c, long id) {
        em.flush();
        Object row = em.createNativeQuery(SQL_CA.replace("and es.status <> 'cancelled'", "")
                        .replace("and es.starts_at < :denLuc and es.ends_at > :tuLuc", "and es.id = :id"))
                .setParameter("t", c.tenantId()).setParameter("id", id)
                .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (row == null) throw ProblemException.notFound("Không tìm thấy ca.");
        return caView((Object[]) row);
    }

    /* ════════════════════════ Lịch chặn ════════════════════════ */

    static final Set<String> LOAI_CHAN = Set.of("planned_break", "internal_work", "personal_busy");

    /** Người xếp ca tạo lịch chặn cho nhân viên của CLB (nhiều người × nhiều ngày). */
    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public XepCaViews.KetQua taoChan(XepCaViews.TaoChan in) {
        Ctx c = ctx();
        if (!c.xepCa()) throw new ProblemException(403, "Bạn không có quyền xếp ca.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin lịch chặn.");
        Object[] b = clb(c, in.locationId());
        long branch = lng(b[0]);
        return taoChanLoi(c, branch, zone(b[2]), ids(in.nhanVienIds()), in, nhanVienCuaClb(c.tenantId(), branch), false);
    }

    /** Nhân viên tự chặn giờ của mình. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public XepCaViews.KetQua taoChanCuaToi(XepCaViews.TaoChan in) {
        Ctx c = ctxCaNhan();
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin lịch chặn.");
        Object[] b = clbCaNhan(c, in.locationId());
        return taoChanLoi(c, lng(b[0]), zone(b[2]), new LinkedHashSet<>(List.of(c.employeeId())), in, null, true);
    }

    private XepCaViews.KetQua taoChanLoi(Ctx c, long branch, ZoneId z, Set<Long> nvIds, XepCaViews.TaoChan in,
                                         Set<Long> cuaClb, boolean caNhan) {
        Set<LocalDate> ngays = ngays(in.ngays());
        if (nvIds.isEmpty()) throw ProblemException.field(400, "Chọn nhân viên.", "nhanVienIds", "Chọn ít nhất một nhân viên.");
        if ((long) nvIds.size() * ngays.size() > TOI_DA_O) throw ProblemException.badRequest("Tối đa " + TOI_DA_O + " ô mỗi lần.");
        ProblemException.Errors errors = new ProblemException.Errors();
        LocalTime bdG = gioPhut(in.batDau(), "batDau", errors);
        LocalTime ktG = gioPhut(in.ketThuc(), "ketThuc", errors);
        String loai = LeadFlow.trimToNull(in.loai());
        if (loai == null || !LOAI_CHAN.contains(loai)) errors.add("loai", "Chọn loại lịch chặn.");
        String lyDo = LeadFlow.trimToNull(in.lyDo());
        if (lyDo == null) errors.add("lyDo", "Nhập lý do.");
        else if (lyDo.length() > 500) errors.add("lyDo", "Lý do tối đa 500 ký tự.");
        errors.throwIfAny("Lịch chặn chưa hợp lệ.");
        if (!ktG.isAfter(bdG) || ChronoUnit.MINUTES.between(bdG, ktG) < 15) {
            throw ProblemException.field(400, "Khung giờ không hợp lệ.", "ketThuc", "Giờ kết thúc sau giờ bắt đầu ít nhất 15 phút (trong cùng ngày).");
        }
        boolean rieng = in.rieng() == null || in.rieng();
        OffsetDateTime bayGio = OffsetDateTime.now();

        int tao = 0;
        long chanDau = 0;
        List<XepCaViews.BoQua> boQua = new ArrayList<>();
        for (long nv : nvIds) {
            for (LocalDate d : ngays) {
                OffsetDateTime bd = d.atTime(bdG).atZone(z).toOffsetDateTime();
                OffsetDateTime kt = d.atTime(ktG).atZone(z).toOffsetDateTime();
                String ly = !kt.isAfter(bayGio) ? "Khung giờ đã qua." : lyDoKhongChan(c, nv, bd, kt, cuaClb, z);
                if (ly != null) {
                    boQua.add(new XepCaViews.BoQua(String.valueOf(nv), d.toString(), ly));
                    continue;
                }
                /* Gắn với ca chứa trọn khoảng chặn (nếu có) để biết chặn trong ca nào. */
                Object ca = em.createNativeQuery("""
                                select id from employee_shifts
                                 where tenant_id = :t and employee_id = :e and status <> 'cancelled'
                                   and starts_at <= :bd and ends_at >= :kt
                                 limit 1
                                """)
                        .setParameter("t", c.tenantId()).setParameter("e", nv).setParameter("bd", bd).setParameter("kt", kt)
                        .getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
                long id = soMoi("employee_busy_blocks");
                chay(em.createNativeQuery("""
                                insert into employee_busy_blocks (id, tenant_id, employee_id, branch_id, employee_shift_id,
                                                                  starts_at, ends_at, block_kind, status, reason, is_private, created_by, created_at, updated_at)
                                values (:id, :t, :e, :b, nullif(:ca, 0), :bd, :kt, :loai, 'active', :ly, :rieng, :u, now(), now())
                                """)
                        .setParameter("id", id).setParameter("t", c.tenantId()).setParameter("e", nv).setParameter("b", branch)
                        .setParameter("ca", ca == null ? 0L : lng(ca)).setParameter("bd", bd).setParameter("kt", kt)
                        .setParameter("loai", loai).setParameter("ly", lyDo).setParameter("rieng", rieng)
                        .setParameter("u", c.userId()));
                if (tao++ == 0) chanDau = id;
            }
        }
        if (tao > 0) {
            audit.log("EmployeeBusyBlock", chanDau, caNhan ? "TU_CHAN_GIO" : "TAO_LICH_CHAN", Map.of(),
                    Map.of("clb", branch, "so", tao, "nhanVien", nvIds.toString(), "ngay", ngays.toString(),
                            "gio", bdG + "-" + ktG, "loai", loai), branch);
        }
        return new XepCaViews.KetQua(tao, boQua);
    }

    /** Lý do không chặn được, hoặc null. */
    private String lyDoKhongChan(Ctx c, long nv, OffsetDateTime bd, OffsetDateTime kt, Set<Long> cuaClb, ZoneId z) {
        if (cuaClb != null && !cuaClb.contains(nv)) return "Nhân viên không làm ở CLB này.";
        Object[] r = (Object[]) em.createNativeQuery("""
                        select (select to_char(k.starts_at at time zone :z, 'HH24:MI') || '–' || to_char(k.ends_at at time zone :z, 'HH24:MI')
                                  from employee_busy_blocks k
                                 where k.tenant_id = :t and k.employee_id = :e and k.status = 'active'
                                   and k.starts_at < :kt and k.ends_at > :bd limit 1) as chan,
                               exists (select 1 from leave_requests l
                                        where l.tenant_id = :t and l.employee_id = :e and l.status = 'approved'
                                          and l.starts_at < :kt and l.ends_at > :bd) as nghi,
                               (select to_char(s.starts_at at time zone :z, 'HH24:MI')
                                  from session_staff ss join sessions s on s.id = ss.session_id
                                  join bookings bk on bk.session_id = s.id
                                 where ss.tenant_id = :t and ss.employee_id = :e and s.status <> 'cancelled'
                                   and bk.status in ('pending', 'confirmed', 'checked_in')
                                   and s.starts_at < :kt and s.ends_at > :bd
                                 order by s.starts_at limit 1) as buoi
                        """)
                .setParameter("z", z.getId()).setParameter("t", c.tenantId()).setParameter("e", nv)
                .setParameter("bd", bd).setParameter("kt", kt).getSingleResult();
        if (r[0] != null) return "Trùng lịch chặn khác " + r[0] + ".";
        if (Boolean.TRUE.equals(r[1])) return "Đang nghỉ phép / OFF đã duyệt.";
        if (r[2] != null) return "Có buổi PT lúc " + r[2] + " — đổi lịch buổi đó trước.";
        return null;
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public void huyChan(String chanId) {
        Ctx c = ctx();
        if (!c.xepCa()) throw new ProblemException(403, "Bạn không có quyền xếp ca.");
        huyChanLoi(c, chanId, false);
    }

    /** Nhân viên huỷ lịch chặn do chính mình tạo. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public void huyChanCuaToi(String chanId) {
        huyChanLoi(ctxCaNhan(), chanId, true);
    }

    private void huyChanLoi(Ctx c, String chanId, boolean caNhan) {
        Long id = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(chanId));
        if (id == null) throw ProblemException.notFound("Không tìm thấy lịch chặn.");
        Object[] r = motDong(em.createNativeQuery("""
                        select k.id, k.employee_id, coalesce(k.branch_id, e.home_branch_id, 0), k.status, k.created_by,
                               cast(floor(extract(epoch from k.starts_at) * 1000) as bigint),
                               cast(floor(extract(epoch from k.ends_at) * 1000) as bigint)
                          from employee_busy_blocks k join employees e on e.id = k.employee_id
                         where k.tenant_id = :t and k.id = :id
                           for update of k
                        """)
                .setParameter("t", c.tenantId()).setParameter("id", id), "Không tìm thấy lịch chặn.");
        if (caNhan) {
            if (!Objects.equals(lng(r[1]), c.employeeId())) throw ProblemException.notFound("Không tìm thấy lịch chặn.");
            if (lng(r[4]) != c.userId()) throw new ProblemException(403, "Lịch chặn này do quản lý tạo — nhờ quản lý huỷ.");
        } else if (!c.thay(lng(r[2]))) {
            throw ProblemException.notFound("Không tìm thấy lịch chặn.");
        }
        if (!"active".equals(r[3])) throw xungDot("Lịch chặn đã huỷ.");
        chay(em.createNativeQuery("update employee_busy_blocks set status = 'cancelled', updated_at = now() where tenant_id = :t and id = :id")
                .setParameter("t", c.tenantId()).setParameter("id", id));
        audit.log("EmployeeBusyBlock", id, caNhan ? "TU_HUY_CHAN_GIO" : "HUY_LICH_CHAN",
                Map.of("batDau", isoMs(r[5]), "ketThuc", isoMs(r[6])), Map.of("trangThai", "cancelled"), lng(r[2]));
    }

    /* ════════════════════════ Mẫu ca ════════════════════════ */

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public XepCaViews.Mau luuMau(String mauId, XepCaViews.LuuMau in) {
        Ctx c = ctx();
        if (!c.cauHinh()) throw new ProblemException(403, "Chỉ Quản lý / Giám đốc sửa mẫu ca.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin mẫu ca.");
        long branch;
        Long id = LeadFlow.parseIdOrNull(LeadFlow.trimToNull(mauId));
        if (id != null) {
            Object[] r = motDong(em.createNativeQuery("select branch_id from shift_templates where tenant_id = :t and id = :id for update")
                    .setParameter("t", c.tenantId()).setParameter("id", id), "Không tìm thấy mẫu ca.");
            branch = lng(r[0]);
            if (!c.thay(branch)) throw ProblemException.notFound("Không tìm thấy mẫu ca.");
        } else {
            branch = lng(clb(c, in.locationId())[0]);
        }
        ProblemException.Errors errors = new ProblemException.Errors();
        String ma = LeadFlow.trimToNull(in.ma());
        String ten = LeadFlow.trimToNull(in.ten());
        if (ma != null && ma.length() > 30) errors.add("ma", "Mã ca tối đa 30 ký tự.");
        if (ten == null || ten.length() > 100) errors.add("ten", "Nhập tên ca (tối đa 100 ký tự).");
        LocalTime bd = gioPhut(in.batDau(), "batDau", errors);
        LocalTime kt = gioPhut(in.ketThuc(), "ketThuc", errors);
        int nghi = in.nghiGiuaCaPhut() == null ? 0 : in.nghiGiuaCaPhut();
        if (nghi < 0 || nghi > 240) errors.add("nghiGiuaCaPhut", "Nghỉ giữa ca từ 0 đến 240 phút.");
        errors.throwIfAny("Mẫu ca chưa hợp lệ.");
        boolean quaDem = Boolean.TRUE.equals(in.quaDem()) || !kt.isAfter(bd);
        kiemThoiLuong(new Gio(bd, kt, quaDem, nghi, null));
        // S-06: the code is optional on screen; an empty code on a new template is generated from its hours.
        if (ma == null) {
            ma = id == null ? generateTemplateCode(c.tenantId(), branch, bd, kt)
                    : (String) motDong(em.createNativeQuery("select code from shift_templates where tenant_id = :t and id = :id")
                            .setParameter("t", c.tenantId()).setParameter("id", id), "Không tìm thấy mẫu ca.")[0];
        }
        ma = ma.toUpperCase();
        Number trung = (Number) em.createNativeQuery(
                        "select count(*) from shift_templates where tenant_id = :t and branch_id = :b and upper(code) = :ma and id <> :id")
                .setParameter("t", c.tenantId()).setParameter("b", branch).setParameter("ma", ma)
                .setParameter("id", id == null ? 0L : id).getSingleResult();
        if (trung.longValue() > 0) throw ProblemException.field(409, "Mã ca đã có.", "ma", "Mã ca đã dùng ở CLB này.");
        if (id == null) {
            id = soMoi("shift_templates");
            chay(em.createNativeQuery("""
                            insert into shift_templates (id, tenant_id, branch_id, code, name, start_time, end_time,
                                                         end_day_offset, expected_break_minutes, created_at, updated_at)
                            values (:id, :t, :b, :ma, :ten, cast(:bd as time), cast(:kt as time), :off, :n, now(), now())
                            """)
                    .setParameter("id", id).setParameter("t", c.tenantId()).setParameter("b", branch)
                    .setParameter("ma", ma).setParameter("ten", ten).setParameter("bd", bd.toString())
                    .setParameter("kt", kt.toString()).setParameter("off", quaDem ? 1 : 0).setParameter("n", nghi));
        } else {
            chay(em.createNativeQuery("""
                            update shift_templates set code = :ma, name = :ten, start_time = cast(:bd as time),
                                   end_time = cast(:kt as time), end_day_offset = :off, expected_break_minutes = :n,
                                   updated_at = now()
                             where tenant_id = :t and id = :id
                            """)
                    .setParameter("ma", ma).setParameter("ten", ten).setParameter("bd", bd.toString())
                    .setParameter("kt", kt.toString()).setParameter("off", quaDem ? 1 : 0).setParameter("n", nghi)
                    .setParameter("t", c.tenantId()).setParameter("id", id));
        }
        audit.log("ShiftTemplate", id, mauId == null ? "TAO_MAU_CA" : "SUA_MAU_CA", Map.of(),
                Map.of("ma", ma, "ten", ten, "gio", bd + "-" + kt + (quaDem ? "+1" : ""), "nghi", nghi), branch);
        long finalId = id;
        return mau(c.tenantId(), branch).stream().filter(m -> m.id().equals(String.valueOf(finalId))).findFirst()
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy mẫu ca."));
    }

    /* ════════════════════════ Giờ hoạt động CLB ════════════════════════ */

    @Transactional
    @PreAuthorize(NhanVienService.WRITE + " or hasAuthority('CLUB_MANAGE')")
    public List<XepCaViews.GioMoCua> luuGioMoCua(XepCaViews.LuuGioMoCua in) {
        Ctx c = ctx();
        if (!c.cauHinh()) throw new ProblemException(403, "Chỉ Quản trị / Giám đốc / Quản lý sửa giờ hoạt động CLB.");
        if (in == null || in.ngay() == null) throw ProblemException.badRequest("Thiếu giờ hoạt động.");
        long branch = lng(clb(c, in.locationId())[0]);
        Map<Integer, XepCaViews.GioMoCua> theoThu = new LinkedHashMap<>();
        for (XepCaViews.GioMoCua g : in.ngay()) {
            if (g == null || g.thu() < 1 || g.thu() > 7) throw ProblemException.badRequest("Thứ phải từ 1 (Thứ Hai) đến 7 (Chủ nhật).");
            if (theoThu.put(g.thu(), g) != null) throw ProblemException.badRequest("Mỗi thứ chỉ khai một dòng.");
        }
        if (theoThu.size() != 7) throw ProblemException.badRequest("Khai đủ 7 ngày trong tuần (ngày nghỉ thì đánh dấu nghỉ).");
        List<XepCaViews.GioMoCua> truoc = gioMoCua(c.tenantId(), branch);
        ProblemException.Errors errors = new ProblemException.Errors();
        for (XepCaViews.GioMoCua g : theoThu.values()) {
            if (g.nghi()) continue;
            LocalTime mo = gioPhut(g.mo(), "ngay[" + g.thu() + "].mo", errors);
            LocalTime dong = gioPhut(g.dong(), "ngay[" + g.thu() + "].dong", errors);
            if (mo != null && dong != null && !g.quaDem() && !dong.isAfter(mo)) {
                errors.add("ngay[" + g.thu() + "].dong", "Giờ đóng cửa phải sau giờ mở cửa (hoặc chọn 'qua đêm').");
            }
        }
        errors.throwIfAny("Giờ hoạt động chưa hợp lệ.");
        for (XepCaViews.GioMoCua g : theoThu.values()) {
            chay(em.createNativeQuery("""
                            insert into branch_operating_hours (tenant_id, branch_id, day_of_week, is_closed, opens_at,
                                                                closes_at, closes_next_day)
                            values (:t, :b, :d, :nghi, cast(nullif(:mo, '') as time), cast(nullif(:dong, '') as time), :qd)
                            on conflict (tenant_id, branch_id, day_of_week) do update
                               set is_closed = excluded.is_closed, opens_at = excluded.opens_at,
                                   closes_at = excluded.closes_at, closes_next_day = excluded.closes_next_day,
                                   updated_at = now()
                            """)
                    .setParameter("t", c.tenantId()).setParameter("b", branch).setParameter("d", g.thu())
                    .setParameter("nghi", g.nghi())
                    .setParameter("mo", g.nghi() ? "" : g.mo().trim()).setParameter("dong", g.nghi() ? "" : g.dong().trim())
                    .setParameter("qd", !g.nghi() && g.quaDem()));
        }
        List<XepCaViews.GioMoCua> sau = gioMoCua(c.tenantId(), branch);
        audit.log("BranchOperatingHours", branch, "SUA_GIO_MO_CUA", Map.of("gio", truoc.toString()),
                Map.of("gio", sau.toString()), branch);
        return sau;
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    private static LocalTime gioPhut(String v, String field, ProblemException.Errors errors) {
        String s = LeadFlow.trimToNull(v);
        if (s == null || !s.matches("^\\d{1,2}:\\d{2}$")) {
            errors.add(field, "Giờ dạng HH:mm.");
            return null;
        }
        try {
            String[] p = s.split(":");
            return LocalTime.of(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
        } catch (Exception e) {
            errors.add(field, "Giờ dạng HH:mm.");
            return null;
        }
    }

    private static LocalDate ngay(String v, String field, LocalDate macDinh) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) {
            if (macDinh != null) return macDinh;
            throw ProblemException.field(400, "Thiếu ngày.", field, "Ngày dạng YYYY-MM-DD.");
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày dạng YYYY-MM-DD.");
        }
    }

    private static String hhmm(String t) {
        return t == null || t.length() < 5 ? t : t.substring(0, 5);
    }

    private long soMoi(String bang) {
        return ((Number) em.createNativeQuery("select nextval(pg_get_serial_sequence('public." + bang + "', 'id'))")
                .getSingleResult()).longValue();
    }

    /** executeUpdate; vỡ ràng buộc chống trùng ca → 409 dễ hiểu. */
    private void chay(Query q) {
        try {
            q.executeUpdate();
        } catch (RuntimeException e) {
            for (Throwable t = e; t != null; t = t.getCause()) {
                String m = t.getMessage();
                if (m != null && m.contains("ex_employee_shift_period")) throw xungDot("Trùng ca khác của nhân viên.");
                if (m != null && m.contains("ix_v2_139")) throw ProblemException.conflict("Mã ca đã dùng ở CLB này.");
            }
            throw e;
        }
    }

    /**
     * Code for a new shift template from its hours, unique in the club: "0600-1400", then "0600-1400-2", …
     * (S-06: managers no longer type a code).
     */
    private String generateTemplateCode(long tenantId, long branchId, LocalTime start, LocalTime end) {
        String base = String.format("%02d%02d-%02d%02d", start.getHour(), start.getMinute(), end.getHour(), end.getMinute());
        for (int n = 1; n < 100; n++) {
            String code = n == 1 ? base : base + "-" + n;
            Number used = (Number) em.createNativeQuery(
                            "select count(*) from shift_templates where tenant_id = :t and branch_id = :b and upper(code) = :c")
                    .setParameter("t", tenantId).setParameter("b", branchId).setParameter("c", code).getSingleResult();
            if (used.longValue() == 0) return code;
        }
        throw ProblemException.field(409, "Không sinh được mã ca.", "ma", "Nhập mã ca.");
    }

    private static Object[] motDong(Query q, String khongThay) {
        Object r = q.getResultList().stream().filter(Objects::nonNull).findFirst().orElse(null);
        if (r == null) throw ProblemException.notFound(khongThay);
        return r instanceof Object[] a ? a : new Object[]{r};
    }

    private static Long lng(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static String isoMs(Object epochMs) {
        if (epochMs == null) return null;
        return LeadFlow.iso(Instant.ofEpochMilli(((Number) epochMs).longValue()).atOffset(ZoneOffset.UTC));
    }
}
