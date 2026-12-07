package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.entity.hr.CompTimeEntry;
import vn.vfl.crm.entity.hr.LeaveRequest;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Nghỉ phép, OFF tuần và sổ công bù (nội dung theo commercial-console).
 *
 * <h3>OFF tuần</h3>
 * Mỗi người 1 ngày OFF / tuần (Đ111 BLLĐ — ít nhất 1 ngày nghỉ tuần), tuần tính thứ Hai →
 * Chủ nhật. Tự đăng ký cho mình thì OFF tuần sau phải gửi trước hết thứ Sáu tuần này; cấp trên
 * đăng ký hộ thì không bị hạn này.
 *
 * <h3>Nghỉ phép</h3>
 * Phép năm 12 ngày / năm có lương (Đ113, tính cả đơn đang chờ). Đơn trên 3 ngày phải xin trước
 * 30 ngày — trừ nghỉ ốm BHXH (không biết trước) và đơn cấp trên nhập hộ. Không trùng ngày với
 * đơn khác đang chờ / đã duyệt.
 *
 * <h3>Duyệt</h3>
 * Chỉ cấp cao hơn hẳn duyệt được, trong phạm vi CLB của mình; không ai tự duyệt cho mình.
 * Từ chối phải ghi lý do.
 *
 * <p>S-06 (UC-NS-05, UC-NS-10/11, BR-NS-02): the numbers above are HR parameters (annual_leave_days,
 * long_leave_days, long_leave_notice_days, off_register_deadline) read at the employee's home club. The
 * approver is the direct manager of the employee's primary position; anyone with HR_MANAGE above the employee
 * may approve in their place. A direct manager without HR_VIEW (HR_TEAM_VIEW) lists and decides only the
 * requests of their own direct reports. Own requests (no employee id) need only a signed-in account (S-08 "Của tôi");
 * acting for someone else still needs HR_VIEW.
 *
 * <h3>Công bù</h3>
 * +1 đi làm đúng ngày OFF / lễ hoặc đi làm bù; −1 nghỉ trước (tạm ứng) hoặc dùng công bù để
 * nghỉ. Không giới hạn số ngày mỗi tuần. Chỉ cấp trên ghi sổ cho cấp dưới.
 */
@Service
public class NghiPhepService {

    static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    static final String OFF = "weekly_off";
    static final Set<String> LOAI_PHEP = Set.of("annual_paid", "personal_paid", "unpaid", "sick_bhxh");
    static final Set<String> CO_LUONG = Set.of("annual_paid", "personal_paid");
    /** V71: full day, or the morning / afternoon of a one-day request (0.5 day). */
    static final String FULL_DAY = "full";
    static final Set<String> DAY_PARTS = Set.of(FULL_DAY, "morning", "afternoon");
    private static final Set<String> DANG_HIEU_LUC = Set.of("requested", "approved");
    private static final Map<String, Integer> LOAI_CONG_BU = Map.of(
            "earn_worked_off", 1, "earn_makeup", 1, "use_advance", -1, "use_redeem", -1);

    @PersistenceContext
    private EntityManager em;

    private final NhanVienService nv;
    private final AuditService audit;
    private final HrParameterService hrParameters;

    public NghiPhepService(NhanVienService nv, AuditService audit, HrParameterService hrParameters) {
        this.nv = nv;
        this.audit = audit;
        this.hrParameters = hrParameters;
    }

    /* ═══════════════ Đọc ═══════════════ */

    /** Đơn đang chờ mà người gọi duyệt được. */
    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ_OR_TEAM)
    public List<NhanSuViews.DonNghi> choDuyet() {
        NhanVienService.Ctx c = nv.ctx();
        Map<Long, NhanVienService.HoSo> ps = phamVi(c, null);
        List<LeaveRequest> ds = em.createQuery("select r from LeaveRequest r left join fetch r.createdBy "
                        + "where r.tenant.id = :t and r.status = 'requested' order by r.startsAt, r.id", LeaveRequest.class)
                .setParameter("t", c.tenantId()).getResultList();
        Approver approver = approver(c, ps.keySet());
        return views(c, ds.stream().filter(r -> {
            NhanVienService.HoSo h = ps.get(r.getEmployee().getId());
            return h != null && approver.canApprove(h);
        }).toList(), ps);
    }

    /** Đơn của những người trong phạm vi (hoặc một người), mới nhất trước. */
    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ_OR_TEAM)
    public List<NhanSuViews.DonNghi> danhSach(String nhanVienId, String tuNgay, String denNgay, String trangThai,
                                              String locationId) {
        NhanVienService.Ctx c = nv.ctx();
        Map<Long, NhanVienService.HoSo> ps = phamVi(c, locationId);
        Long eid = LeadFlow.trimToNull(nhanVienId) == null ? null : LeadFlow.parseIdOrNull(nhanVienId);
        LocalDate tu = ngayHoacNull(tuNgay, "tuNgay");
        LocalDate den = ngayHoacNull(denNgay, "denNgay");
        String tt = LeadFlow.trimToNull(trangThai);
        List<LeaveRequest> ds = em.createQuery("select r from LeaveRequest r left join fetch r.createdBy "
                        + "left join fetch r.approvedBy where r.tenant.id = :t order by r.startsAt desc, r.id desc",
                        LeaveRequest.class)
                .setParameter("t", c.tenantId()).setMaxResults(2000).getResultList();
        return views(c, ds.stream()
                .filter(r -> ps.containsKey(r.getEmployee().getId()))
                .filter(r -> eid == null || eid.equals(r.getEmployee().getId()))
                .filter(r -> tt == null || tt.equals(r.getStatus()))
                .filter(r -> tu == null || !ngayCuoi(r).isBefore(tu))
                .filter(r -> den == null || !ngayDau(r).isAfter(den))
                .limit(500)
                .toList(), ps);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public NhanSuViews.SoDuNghi soDu(String nhanVienId) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nguoi(c, nhanVienId);
        return soDu(c, h);
    }

    /** Annual leave balance of the year plus comp-day balance (also used by "Của tôi"). */
    NhanSuViews.SoDuNghi soDu(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        int nam = LocalDate.now(VN).getYear();
        double daDung = 0;
        double dangCho = 0;
        for (LeaveRequest r : phepNam(c.tenantId(), h.e().getId(), nam)) {
            if ("approved".equals(r.getStatus())) daDung += soNgay(r);
            else dangCho += soNgay(r);
        }
        int phepNam = annualLeaveDays(c, h, LocalDate.now(VN));
        return new NhanSuViews.SoDuNghi(phepNam, daDung, Math.max(0, phepNam - daDung - dangCho),
                soDuCongBu(c.tenantId(), h.e().getId()));
    }

    /* ═══════════════ OFF tuần ═══════════════ */

    @Transactional
    @PreAuthorize("isAuthenticated()")
    public NhanSuViews.KetQuaDangKyOff dangKyOff(NhanSuViews.DangKyOff in) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nguoiDuocLamThay(c, in == null ? null : in.nhanVienId());
        if (in.ngay() == null || in.ngay().isEmpty()) throw ProblemException.field(400, "Chọn ngày OFF.", "ngay", "Chọn ít nhất một ngày.");
        if (in.ngay().size() > 12) throw ProblemException.field(400, "Tối đa 12 ngày mỗi lần.", "ngay", "Tối đa 12 ngày.");
        boolean tuDangKy = h.laChinhMinh(c);
        LocalDate homNay = LocalDate.now(VN);

        List<LeaveRequest> daGui = new ArrayList<>();
        List<NhanSuViews.LoiNgay> loi = new ArrayList<>();
        for (String s : new LinkedHashSet<>(in.ngay())) {
            LocalDate d;
            try {
                d = LocalDate.parse(s == null ? "" : s.trim());
            } catch (DateTimeParseException e) {
                loi.add(new NhanSuViews.LoiNgay(s, "Ngày không hợp lệ."));
                continue;
            }
            String ly = kiemOff(c.tenantId(), h, d, homNay, tuDangKy);
            if (ly != null) {
                loi.add(new NhanSuViews.LoiNgay(s, ly));
                continue;
            }
            LeaveRequest r = LeaveRequest.builder()
                    .tenant(em.getReference(Tenant.class, c.tenantId()))
                    .employee(h.e())
                    .startsAt(dau(d)).endsAt(dau(d.plusDays(1)))
                    .leaveType(OFF).isPaid(false).status("requested")
                    .createdBy(em.getReference(User.class, c.userId()))
                    .build();
            em.persist(r);
            em.flush();
            daGui.add(r);
        }
        if (!daGui.isEmpty()) {
            audit.log("Employee", h.e().getId(), "REQUEST_OFF", null,
                    Map.of("ngay", daGui.stream().map(r -> ngayDau(r).toString()).toList()), h.e().getHomeBranch().getId());
        }
        return new NhanSuViews.KetQuaDangKyOff(views(c, daGui, Map.of(h.e().getId(), h)), loi);
    }

    private String kiemOff(Long tenantId, NhanVienService.HoSo h, LocalDate d, LocalDate homNay, boolean tuDangKy) {
        if (h.e().getHireDate() != null && d.isBefore(h.e().getHireDate())) return "Trước ngày vào làm.";
        if (h.e().getEndDate() != null && d.isAfter(h.e().getEndDate())) return "Sau ngày nghỉ việc.";
        if (tuDangKy) {
            if (!d.isAfter(homNay)) return "Chỉ đăng ký OFF cho ngày sắp tới.";
            /* OFF tuần W phải gửi trước hết ngày off_register_deadline (mặc định thứ Sáu) của tuần W−1. */
            int dow = hrParameters.integer(tenantId, h.e().getHomeBranch().getId(),
                    HrParameterService.OFF_REGISTER_DEADLINE, homNay);
            LocalDate hanChot = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1).plusDays(dow - 1L);
            if (homNay.isAfter(hanChot)) {
                return "Quá hạn: OFF tuần này phải đăng ký trước hết " + thu(dow) + " tuần trước (" + hanChot + ").";
            }
        }
        LocalDate thu2 = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        long trongTuan = em.createQuery("select count(r) from LeaveRequest r where r.tenant.id = :t "
                        + "and r.employee.id = :e and r.leaveType = :off and r.status in :st "
                        + "and r.startsAt >= :tu and r.startsAt < :den", Long.class)
                .setParameter("t", tenantId).setParameter("e", h.e().getId()).setParameter("off", OFF)
                .setParameter("st", DANG_HIEU_LUC).setParameter("tu", dau(thu2)).setParameter("den", dau(thu2.plusDays(7)))
                .getSingleResult();
        if (trongTuan > 0) return "Tuần này đã có ngày OFF (mỗi tuần 1 ngày).";
        if (trung(tenantId, h.e().getId(), d, d, FULL_DAY, null)) return "Trùng với đơn nghỉ khác.";
        return null;
    }

    /* ═══════════════ Đơn phép ═══════════════ */

    @Transactional
    @PreAuthorize("isAuthenticated()")
    public NhanSuViews.DonNghi taoDonPhep(NhanSuViews.DonPhepInput in) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nguoiDuocLamThay(c, in == null ? null : in.nhanVienId());
        ProblemException.Errors err = new ProblemException.Errors();
        String loai = LeadFlow.trimToNull(in.loai());
        if (loai == null || !LOAI_PHEP.contains(loai)) err.add("loai", "Chọn loại phép.");
        LocalDate tu = ngayBatBuoc(in.tuNgay(), "tuNgay", err);
        LocalDate den = ngayBatBuoc(in.denNgay(), "denNgay", err);
        String lyDo = LeadFlow.trimToNull(in.lyDo());
        if (lyDo != null && lyDo.length() > 500) err.add("lyDo", "Tối đa 500 ký tự.");
        String dayPart = LeadFlow.trimToNull(in.dayPart()) == null ? FULL_DAY : in.dayPart().trim();
        if (!DAY_PARTS.contains(dayPart)) err.add("dayPart", "Chọn cả ngày, sáng hoặc chiều.");
        err.throwIfAny("Đơn phép chưa hợp lệ.");
        if (den.isBefore(tu)) throw ProblemException.field(400, "Đơn phép chưa hợp lệ.", "denNgay", "Đến ngày phải sau Từ ngày.");
        if (!FULL_DAY.equals(dayPart) && !den.equals(tu)) {
            throw ProblemException.field(400, "Nghỉ nửa buổi chỉ chọn cho đơn một ngày.", "dayPart",
                    "Đơn nhiều ngày thì chọn Cả ngày.");
        }
        double soNgay = FULL_DAY.equals(dayPart) ? ChronoUnit.DAYS.between(tu, den) + 1 : 0.5;
        if (soNgay > 180) throw ProblemException.field(400, "Đơn phép chưa hợp lệ.", "denNgay", "Tối đa 180 ngày một đơn.");

        boolean tuDangKy = h.laChinhMinh(c);
        LocalDate homNay = LocalDate.now(VN);
        long clb = h.e().getHomeBranch().getId();
        int donDai = hrParameters.integer(c.tenantId(), clb, HrParameterService.LONG_LEAVE_DAYS, homNay);
        int baoTruoc = hrParameters.integer(c.tenantId(), clb, HrParameterService.LONG_LEAVE_NOTICE_DAYS, homNay);
        if (tuDangKy && soNgay > donDai && !"sick_bhxh".equals(loai) && tu.isBefore(homNay.plusDays(baoTruoc))) {
            throw ProblemException.field(400, "Đơn trên " + donDai + " ngày phải xin trước " + baoTruoc + " ngày.", "tuNgay",
                    "Sớm nhất từ " + homNay.plusDays(baoTruoc) + " (trừ nghỉ ốm BHXH).");
        }
        if ("annual_paid".equals(loai)) {
            int phepNam = annualLeaveDays(c, h, tu);
            double daTinh = phepNam(c.tenantId(), h.e().getId(), tu.getYear()).stream()
                    .mapToDouble(NghiPhepService::soNgay).sum();
            if (daTinh + soNgay > phepNam) {
                throw ProblemException.field(400, "Vượt quỹ phép năm.", "denNgay",
                        "Còn " + (int) Math.max(0, phepNam - daTinh) + " ngày phép năm " + tu.getYear() + " (tính cả đơn đang chờ).");
            }
        }
        if (trung(c.tenantId(), h.e().getId(), tu, den, dayPart, null)) {
            throw ProblemException.field(409, "Trùng với đơn nghỉ khác đang chờ hoặc đã duyệt.", "tuNgay", "Trùng ngày.");
        }
        LeaveRequest r = LeaveRequest.builder()
                .tenant(em.getReference(Tenant.class, c.tenantId()))
                .employee(h.e())
                .startsAt(dau(tu)).endsAt(dau(den.plusDays(1)))
                .leaveType(loai).isPaid(CO_LUONG.contains(loai)).status("requested")
                .dayPart(dayPart)
                .reason(lyDo)
                .createdBy(em.getReference(User.class, c.userId()))
                .build();
        em.persist(r);
        em.flush();
        audit.log("Employee", h.e().getId(), "REQUEST_LEAVE", null, in, h.e().getHomeBranch().getId());
        return views(c, List.of(r), Map.of(h.e().getId(), h)).getFirst();
    }

    /* ═══════════════ Duyệt / huỷ ═══════════════ */

    @Transactional
    @PreAuthorize(NhanVienService.READ_OR_TEAM)
    public NhanSuViews.DonNghi quyetDinh(String id, NhanSuViews.QuyetDinh in) {
        NhanVienService.Ctx c = nv.ctx();
        LeaveRequest r = don(c, id);
        NhanVienService.HoSo h = nv.tai(c, String.valueOf(r.getEmployee().getId()));
        if (h.laChinhMinh(c)) throw new ProblemException(403, "Không tự duyệt đơn của chính mình.");
        if (!approver(c, List.of(h.e().getId())).canApprove(h)) {
            throw new ProblemException(403, "Chỉ quản lý trực tiếp (hoặc người có quyền quản lý nhân sự, cấp cao hơn) mới duyệt được.");
        }
        if (!"requested".equals(r.getStatus())) throw ProblemException.conflict("Đơn này đã được xử lý.");
        String qd = in == null ? null : LeadFlow.trimToNull(in.quyetDinh());
        String ghiChu = in == null ? null : LeadFlow.trimToNull(in.ghiChu());
        if (!"duyet".equals(qd) && !"tu-choi".equals(qd)) throw ProblemException.field(400, "Quyết định lạ.", "quyetDinh", "Giá trị lạ.");
        if ("tu-choi".equals(qd) && ghiChu == null) throw ProblemException.field(400, "Từ chối phải ghi lý do.", "ghiChu", "Nhập lý do từ chối.");
        if (ghiChu != null && ghiChu.length() > 500) throw ProblemException.field(400, "Lý do quá dài.", "ghiChu", "Tối đa 500 ký tự.");
        r.setStatus("duyet".equals(qd) ? "approved" : "rejected");
        r.setApprovedBy(em.getReference(User.class, c.userId()));
        r.setDecidedAt(OffsetDateTime.now());
        r.setDecisionNote(ghiChu);
        em.flush();
        audit.log("LeaveRequest", r.getId(), "duyet".equals(qd) ? "APPROVE" : "REJECT", null, in,
                h.e().getHomeBranch().getId());
        return views(c, List.of(r), Map.of(h.e().getId(), h)).getFirst();
    }

    /** Huỷ đơn: đơn đang chờ — người xin hoặc cấp trên; đơn đã duyệt — chỉ cấp trên. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public NhanSuViews.DonNghi huy(String id) {
        NhanVienService.Ctx c = nv.ctx();
        LeaveRequest r = don(c, id);
        NhanVienService.HoSo h = nv.tai(c, String.valueOf(r.getEmployee().getId()));
        if (!h.laChinhMinh(c) && c.team() == null) requireHrView(c);
        if (!huyDuoc(c, h, r, approver(c, List.of(h.e().getId())))) {
            throw new ProblemException(403, "Bạn không huỷ được đơn này.");
        }
        r.setStatus("cancelled");
        em.flush();
        audit.log("LeaveRequest", r.getId(), "CANCEL", null, null, h.e().getHomeBranch().getId());
        return views(c, List.of(r), Map.of(h.e().getId(), h)).getFirst();
    }

    /* ═══════════════ Công bù ═══════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public List<NhanSuViews.SoDuCongBu> tongHopCongBu(String locationId) {
        NhanVienService.Ctx c = nv.ctx();
        Map<Long, NhanVienService.HoSo> ps = phamVi(c, locationId);
        Map<Long, Long> du = new HashMap<>();
        for (Object[] r : em.createQuery("select x.employee.id, sum(x.delta) from CompTimeEntry x "
                        + "where x.tenant.id = :t group by x.employee.id", Object[].class)
                .setParameter("t", c.tenantId()).getResultList()) {
            du.put((Long) r[0], ((Number) r[1]).longValue());
        }
        return du.entrySet().stream()
                .filter(e -> e.getValue() != 0 && ps.containsKey(e.getKey()))
                .map(e -> new NhanSuViews.SoDuCongBu(NhanVienService.rutGon(ps.get(e.getKey())), e.getValue().intValue()))
                .sorted(Comparator.comparing((NhanSuViews.SoDuCongBu s) -> s.nhanVien().maNhanVien(),
                        Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.SoCongBu soCongBu(String nhanVienId) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nguoi(c, nhanVienId);
        return so(c, h);
    }

    @Transactional
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.SoCongBu ghiCongBu(NhanSuViews.CongBuInput in) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nguoi(c, in == null ? null : in.nhanVienId());
        if (!approver(c, List.of(h.e().getId())).canApprove(h)) {
            throw new ProblemException(403, "Chỉ quản lý trực tiếp ghi sổ công bù cho nhân viên.");
        }
        ProblemException.Errors err = new ProblemException.Errors();
        String loai = LeadFlow.trimToNull(in.loai());
        if (loai == null || !LOAI_CONG_BU.containsKey(loai)) err.add("loai", "Chọn loại.");
        LocalDate ngay = ngayBatBuoc(in.ngay(), "ngay", err);
        String ghiChu = LeadFlow.trimToNull(in.ghiChu());
        if (ghiChu != null && ghiChu.length() > 300) err.add("ghiChu", "Tối đa 300 ký tự.");
        err.throwIfAny("Chưa ghi được công bù.");
        em.persist(CompTimeEntry.builder()
                .tenant(em.getReference(Tenant.class, c.tenantId()))
                .employee(h.e()).entryDate(ngay).kind(loai).delta(LOAI_CONG_BU.get(loai).shortValue())
                .note(ghiChu).createdBy(em.getReference(User.class, c.userId()))
                .build());
        em.flush();
        audit.log("Employee", h.e().getId(), "COMP_TIME_ADD", null, in, h.e().getHomeBranch().getId());
        return so(c, h);
    }

    @Transactional
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.SoCongBu xoaCongBu(String id) {
        NhanVienService.Ctx c = nv.ctx();
        Long xid = LeadFlow.parseIdOrNull(id);
        CompTimeEntry x = xid == null ? null : em.find(CompTimeEntry.class, xid);
        if (x == null || !x.getTenant().getId().equals(c.tenantId())) throw ProblemException.notFound("Không tìm thấy dòng công bù.");
        NhanVienService.HoSo h = nv.tai(c, String.valueOf(x.getEmployee().getId()));
        if (!approver(c, List.of(h.e().getId())).canApprove(h)) {
            throw new ProblemException(403, "Chỉ quản lý trực tiếp xoá được dòng công bù.");
        }
        em.remove(x);
        em.flush();
        audit.log("Employee", h.e().getId(), "COMP_TIME_DELETE", Map.of("id", xid), null, h.e().getHomeBranch().getId());
        return so(c, h);
    }

    private NhanSuViews.SoCongBu so(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        List<CompTimeEntry> ds = em.createQuery("select x from CompTimeEntry x left join fetch x.createdBy u "
                        + "left join fetch u.employee where x.tenant.id = :t and x.employee.id = :e "
                        + "order by x.entryDate desc, x.id desc", CompTimeEntry.class)
                .setParameter("t", c.tenantId()).setParameter("e", h.e().getId()).getResultList();
        int soDu = ds.stream().mapToInt(x -> x.getDelta()).sum();
        return new NhanSuViews.SoCongBu(NhanVienService.rutGon(h), soDu, ds.stream().map(x -> new NhanSuViews.DongCongBu(
                String.valueOf(x.getId()), x.getEntryDate().toString(), x.getKind(), x.getDelta(), x.getNote(),
                tenNguoi(x.getCreatedBy()), LeadFlow.iso(x.getCreatedAt()))).toList());
    }

    int soDuCongBu(Long tenantId, Long employeeId) {
        Long s = em.createQuery("select sum(x.delta) from CompTimeEntry x where x.tenant.id = :t "
                        + "and x.employee.id = :e", Long.class)
                .setParameter("t", tenantId).setParameter("e", employeeId).getSingleResult();
        return s == null ? 0 : s.intValue();
    }

    /* ═══════════════ Dùng cho bảng lương ═══════════════ */

    /** Đơn đã duyệt (trừ OFF) giao với khoảng [tu, den] của các nhân viên. */
    List<LeaveRequest> daDuyetTrongKhoang(Long tenantId, LocalDate tu, LocalDate den) {
        return em.createQuery("select r from LeaveRequest r where r.tenant.id = :t and r.status = 'approved' "
                        + "and r.leaveType <> :off and r.startsAt < :den and r.endsAt > :tu", LeaveRequest.class)
                .setParameter("t", tenantId).setParameter("off", OFF)
                .setParameter("tu", dau(tu)).setParameter("den", dau(den.plusDays(1)))
                .getResultList();
    }

    /* ═══════════════ Nội bộ ═══════════════ */

    private Map<Long, NhanVienService.HoSo> phamVi(NhanVienService.Ctx c, String locationId) {
        return nv.trongPhamVi(c, locationId).stream()
                .collect(Collectors.toMap(h -> h.e().getId(), Function.identity(), (a, b) -> a));
    }

    /** Người được xem: bỏ trống = chính mình. */
    private NhanVienService.HoSo nguoi(NhanVienService.Ctx c, String nhanVienId) {
        if (LeadFlow.trimToNull(nhanVienId) == null) {
            NhanVienService.HoSo toi = nv.cuaToi(c);
            if (toi == null) throw ProblemException.badRequest("Tài khoản chưa gắn hồ sơ nhân viên.");
            return toi;
        }
        NhanVienService.HoSo h = nv.tai(c, nhanVienId);
        /* A direct manager without HR_VIEW reaches here only for their own direct reports (nv.tai filters the team). */
        if (!h.laChinhMinh(c) && c.team() == null) requireHrView(c);
        return h;
    }

    /** Acting for someone else (list, register for them) needs HR_VIEW; own requests do not (S-08). */
    private static void requireHrView(NhanVienService.Ctx c) {
        if (!c.co(MaQuyenSrs.HR_VIEW)) throw new ProblemException(403, "Bạn chỉ thao tác được đơn của chính mình.");
    }

    /** Người được làm thay: chính mình, hoặc cấp dưới trong phạm vi. */
    private NhanVienService.HoSo nguoiDuocLamThay(NhanVienService.Ctx c, String nhanVienId) {
        NhanVienService.HoSo h = nguoi(c, nhanVienId);
        if (!h.laChinhMinh(c) && !NhanVienService.capTren(c, h)) {
            throw new ProblemException(403, "Chỉ đăng ký hộ được cho người cấp thấp hơn mình.");
        }
        if ("terminated".equals(h.e().getEmploymentStatus())) throw ProblemException.conflict("Nhân viên đã nghỉ việc.");
        return h;
    }

    private LeaveRequest don(NhanVienService.Ctx c, String id) {
        Long rid = LeadFlow.parseIdOrNull(id);
        LeaveRequest r = rid == null ? null : em.find(LeaveRequest.class, rid);
        if (r == null || !r.getTenant().getId().equals(c.tenantId())) throw ProblemException.notFound("Không tìm thấy đơn.");
        return r;
    }

    /** Overlap with a pending / approved request; a morning and an afternoon of the same day do not overlap. */
    private boolean trung(Long tenantId, Long employeeId, LocalDate tu, LocalDate den, String dayPart, Long tru) {
        return em.createQuery("select count(r) from LeaveRequest r where r.tenant.id = :t and r.employee.id = :e "
                        + "and r.status in :st and r.startsAt < :den and r.endsAt > :tu and r.id <> :x "
                        + "and (r.dayPart = 'full' or :part = 'full' or r.dayPart = :part)", Long.class)
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("st", DANG_HIEU_LUC)
                .setParameter("part", dayPart)
                .setParameter("tu", dau(tu)).setParameter("den", dau(den.plusDays(1)))
                .setParameter("x", tru == null ? -1L : tru).getSingleResult() > 0;
    }

    private List<LeaveRequest> phepNam(Long tenantId, Long employeeId, int nam) {
        return em.createQuery("select r from LeaveRequest r where r.tenant.id = :t and r.employee.id = :e "
                        + "and r.leaveType = 'annual_paid' and r.status in :st and r.startsAt >= :tu and r.startsAt < :den",
                        LeaveRequest.class)
                .setParameter("t", tenantId).setParameter("e", employeeId).setParameter("st", DANG_HIEU_LUC)
                .setParameter("tu", dau(LocalDate.of(nam, 1, 1))).setParameter("den", dau(LocalDate.of(nam + 1, 1, 1)))
                .getResultList();
    }

    private static boolean huyDuoc(NhanVienService.Ctx c, NhanVienService.HoSo h, LeaveRequest r, Approver approver) {
        if ("requested".equals(r.getStatus())) return h.laChinhMinh(c) || approver.canApprove(h);
        if ("approved".equals(r.getStatus())) return approver.canApprove(h);
        return false;
    }

    /* ═══════════════ Approver (BR-NS-02) ═══════════════ */

    /**
     * Who may approve: the direct manager of the employee's active primary position, or anyone with HR_MANAGE
     * strictly above the employee (approving in the manager's place, or when there is no manager). Never self.
     */
    record Approver(NhanVienService.Ctx c, Long callerEmployeeId, Map<Long, Long> managers) {
        boolean canApprove(NhanVienService.HoSo h) {
            if (h.laChinhMinh(c)) return false;
            Long manager = managers.get(h.e().getId());
            if (manager != null && manager.equals(callerEmployeeId)) return true;
            return c.co(MaQuyenSrs.HR_MANAGE) && NhanVienService.capTren(c, h);
        }
    }

    Approver approver(NhanVienService.Ctx c, Collection<Long> employeeIds) {
        List<?> me = em.createNativeQuery("select employee_id from users where tenant_id = :t and id = :u")
                .setParameter("t", c.tenantId()).setParameter("u", c.userId()).getResultList();
        Long callerEmployeeId = me.isEmpty() || me.getFirst() == null ? null : ((Number) me.getFirst()).longValue();
        Map<Long, Long> managers = new HashMap<>();
        if (!employeeIds.isEmpty()) {
            for (Object o : em.createNativeQuery("""
                            select employee_id, manager_employee_id from employee_job_roles
                             where tenant_id = :t and employee_id in (:ids) and is_primary and valid_to is null
                               and manager_employee_id is not null""")
                    .setParameter("t", c.tenantId()).setParameter("ids", List.copyOf(employeeIds)).getResultList()) {
                Object[] r = (Object[]) o;
                managers.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
            }
        }
        return new Approver(c, callerEmployeeId, managers);
    }

    private int annualLeaveDays(NhanVienService.Ctx c, NhanVienService.HoSo h, LocalDate day) {
        return hrParameters.integer(c.tenantId(), h.e().getHomeBranch().getId(), HrParameterService.ANNUAL_LEAVE_DAYS, day);
    }

    private static String thu(int dow) {
        return dow == 7 ? "Chủ nhật" : "thứ " + (dow == 1 ? "Hai" : dow == 2 ? "Ba" : dow == 3 ? "Tư"
                : dow == 4 ? "Năm" : dow == 5 ? "Sáu" : "Bảy");
    }

    List<NhanSuViews.DonNghi> views(NhanVienService.Ctx c, List<LeaveRequest> ds,
                                    Map<Long, NhanVienService.HoSo> ps) {
        Approver approver = approver(c, ds.stream().map(r -> r.getEmployee().getId()).collect(Collectors.toSet()));
        List<NhanSuViews.DonNghi> out = new ArrayList<>(ds.size());
        for (LeaveRequest r : ds) {
            NhanVienService.HoSo h = ps.get(r.getEmployee().getId());
            if (h == null) continue;
            boolean choDuyet = "requested".equals(r.getStatus());
            out.add(new NhanSuViews.DonNghi(
                    String.valueOf(r.getId()), NhanVienService.rutGon(h), r.getLeaveType(),
                    ngayDau(r).toString(), ngayCuoi(r).toString(), soNgay(r),
                    Boolean.TRUE.equals(r.getIsPaid()), r.getStatus(), r.getReason(),
                    tenNguoi(r.getCreatedBy()), LeadFlow.iso(r.getCreatedAt()),
                    tenNguoi(r.getApprovedBy()), LeadFlow.iso(r.getDecidedAt()), r.getDecisionNote(),
                    choDuyet && approver.canApprove(h), huyDuoc(c, h, r, approver),
                    r.getDayPart() == null ? FULL_DAY : r.getDayPart()));
        }
        return out;
    }

    private static String tenNguoi(User u) {
        if (u == null) return null;
        Employee e = u.getEmployee();
        return e != null ? e.getFullName() : u.getLogin();
    }

    static OffsetDateTime dau(LocalDate d) {
        return d.atStartOfDay(VN).toOffsetDateTime();
    }

    static LocalDate ngayDau(LeaveRequest r) {
        return r.getStartsAt().atZoneSameInstant(VN).toLocalDate();
    }

    static LocalDate ngayCuoi(LeaveRequest r) {
        return r.getEndsAt().atZoneSameInstant(VN).toLocalDate().minusDays(1);
    }

    static double soNgay(LeaveRequest r) {
        if (r.getDayPart() != null && !FULL_DAY.equals(r.getDayPart())) return 0.5;
        return ChronoUnit.DAYS.between(ngayDau(r), ngayCuoi(r)) + 1;
    }

    private static LocalDate ngayHoacNull(String v, String field) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return null;
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Dạng YYYY-MM-DD.");
        }
    }

    private static LocalDate ngayBatBuoc(String v, String field, ProblemException.Errors err) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) {
            err.add(field, "Chọn ngày.");
            return null;
        }
        try {
            return LocalDate.parse(s);
        } catch (DateTimeParseException e) {
            err.add(field, "Ngày không hợp lệ.");
            return null;
        }
    }
}
