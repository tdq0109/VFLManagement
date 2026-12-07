package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.entity.hr.CompensationTerm;
import vn.vfl.crm.entity.hr.LeaveRequest;
import vn.vfl.crm.entity.hr.StaffProSkill;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Bảng lương của màn Nhân sự — nội dung theo commercial-console, tính ở backend.
 *
 * <h3>Ai xem được</h3>
 * Quản lý CLB trở lên, chỉ những người cấp thấp hơn hẳn mình trong phạm vi CLB (và chính mình).
 * Lương của Quản lý CLB chỉ Giám đốc / CEO thấy.
 *
 * <h3>Công thức</h3>
 * <ul>
 *   <li><b>BHXH</b>: căn cứ đóng = P1. DN đóng 21,5%, NLĐ đóng 10,5%. CTV không đóng.</li>
 *   <li><b>Lương cơ bản</b>: lương tổng ÷ công chuẩn × (công thực tế + phép có lương). Công chuẩn =
 *       số ngày của tháng − số ngày OFF (ngày OFF mặc định trong tuần, chưa đặt thì Chủ nhật).
 *       Chưa có chấm công → công thực tế ƯỚC TÍNH = ngày làm trong tháng (tính từ ngày vào làm tới
 *       ngày nghỉ việc) − ngày nghỉ có lương − ngày nghỉ không lương.</li>
 *   <li><b>Hoa hồng bán</b>: doanh số đã xác minh × % theo chức vụ. Doanh số = phiếu thu đã xác
 *       nhận có ngày thu trong tháng, trừ phí POS, bỏ VAT, không trừ hoàn tiền (L5); hợp đồng có nhiều người bán (sales_attributions)
 *       thì chia đều, không có thì ghi cho sale phụ trách lead (31/10: không lùi về người lập). Chỉ
 *       hợp đồng — đơn bán tại quầy (vé ngày, hàng lẻ) là nghiệp vụ lễ tân, không tính hoa hồng.</li>
 *   <li><b>Lương dạy lớp</b>: mỗi buổi lớp / SGT có người tham dự = đơn giá × hệ số thời lượng
 *       (60′ = 100%, 45′ = 80%, 30′ = 60%). Chưa có chấm công HLV nên chưa trừ đi muộn.</li>
 * </ul>
 */
@Service
public class BangLuongService {

    static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    /** session_kind của buổi lớp. Lịch lớp nhóm ghi {@code group_class} (ck_sessions_1); các giá trị còn lại là dữ liệu cũ. */
    static final Set<String> LOAI_LOP = Set.of("group_class", "class", "lop", "group", "sgt");
    static final Map<String, Double> HE_SO = new LinkedHashMap<>();

    static {
        HE_SO.put("60", 1.0);
        HE_SO.put("45", 0.8);
        HE_SO.put("30", 0.6);
    }

    private static final Set<String> CO_MAT = Set.of("checked_in", "completed", "attended");

    @PersistenceContext
    private EntityManager em;

    private final NhanVienService nv;
    private final HrCaiDatService caiDat;
    private final NghiPhepService nghi;
    private final AuditService audit;
    private final HrParameterService hrParameters;

    public BangLuongService(NhanVienService nv, HrCaiDatService caiDat, NghiPhepService nghi, AuditService audit,
                            HrParameterService hrParameters) {
        this.nv = nv;
        this.caiDat = caiDat;
        this.nghi = nghi;
        this.audit = audit;
        this.hrParameters = hrParameters;
    }

    /* ═══════════════ Lương của một người ═══════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.LuongNhanVien luongCua(String id) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nv.tai(c, id);
        if (!NhanVienService.xemDuocLuong(c, h)) throw new ProblemException(403, "Bạn không xem được lương của người này.");
        return luongView(c, h);
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public NhanSuViews.LuongNhanVien datLuong(String id, NhanSuViews.LuongInput in) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nv.tai(c, id);
        if (!suaLuongDuoc(c, h)) throw new ProblemException(403, "Chỉ Quản lý CLB trở lên, cấp cao hơn, mới đặt được lương.");
        Long tong = in == null ? null : in.luongTong();
        if (tong == null || tong < 0 || tong > 10_000_000_000L) {
            throw ProblemException.field(400, "Lương chưa hợp lệ.", "luongTong", "Nhập lương tổng P1+P2 (₫/tháng).");
        }
        LocalDate tu;
        try {
            tu = LeadFlow.trimToNull(in.tuNgay()) == null ? LocalDate.now(VN) : LocalDate.parse(in.tuNgay().trim());
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", "tuNgay", "Dạng YYYY-MM-DD.");
        }
        List<CompensationTerm> ds = dieuKhoan(c.tenantId(), h.e().getId());
        CompensationTerm moiNhat = ds.isEmpty() ? null : ds.getFirst();
        if (moiNhat != null && tu.isBefore(moiNhat.getValidFrom())) {
            throw ProblemException.field(400, "Mốc lương phải từ " + moiNhat.getValidFrom() + " trở đi.", "tuNgay",
                    "Không sửa lùi mốc lương đã có.");
        }
        if (moiNhat != null && tu.equals(moiNhat.getValidFrom())) {
            moiNhat.setBaseAmount(BigDecimal.valueOf(tong));
            moiNhat.setValidUntil(null);
        } else {
            if (moiNhat != null) moiNhat.setValidUntil(tu.minusDays(1));
            em.persist(CompensationTerm.builder()
                    .tenant(em.getReference(Tenant.class, c.tenantId()))
                    .employee(h.e()).validFrom(tu).payBasis("monthly")
                    .baseAmount(BigDecimal.valueOf(tong))
                    .overtimeMultiplier(BigDecimal.ONE).defaultSessionFee(BigDecimal.ZERO)
                    .commissionRate(BigDecimal.ZERO).currency("VND").calculationPolicy("vfl_3p")
                    .build());
        }
        em.flush();
        audit.log("Employee", h.e().getId(), "SET_SALARY", null, Map.of("luongTong", tong, "tuNgay", tu.toString()),
                h.e().getHomeBranch().getId());
        return luongView(c, h);
    }

    private NhanSuViews.LuongNhanVien luongView(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        NhanSuViews.CaiDatHr cd = caiDat.doc(c.tenantId(), false);
        List<CompensationTerm> ds = dieuKhoan(c.tenantId(), h.e().getId());
        Long tong = luongTai(ds, LocalDate.now(VN));
        long p1 = HrCaiDatService.p1(cd, h.vaiTro());
        return new NhanSuViews.LuongNhanVien(tong, p1, HrCaiDatService.p2(tong == null ? 0 : tong, p1), p1 > 0,
                HrCaiDatService.dnDong(p1), HrCaiDatService.nldDong(p1),
                ds.stream().map(t -> new NhanSuViews.MocLuong(t.getValidFrom().toString(),
                        t.getValidUntil() == null ? null : t.getValidUntil().toString(),
                        t.getBaseAmount().longValue())).toList(),
                suaLuongDuoc(c, h));
    }

    /** Đặt lương (UC-NS-04): sửa hồ sơ + xem lương, với người cấp thấp hơn hẳn. */
    static boolean suaLuongDuoc(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        return NhanVienService.capTren(c, h) && c.co(MaQuyenSrs.HR_MANAGE) && c.co(MaQuyenSrs.PAYROLL_VIEW);
    }

    /* ═══════════════ BHXH ═══════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.BangBhxh bhxh(String locationId) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauQuanLy(c);
        NhanSuViews.CaiDatHr cd = caiDat.doc(c.tenantId(), false);
        Map<Long, Long> luong = luongHienTai(c.tenantId(), LocalDate.now(VN));
        List<NhanSuViews.DongBhxh> dong = new ArrayList<>();
        long tp1 = 0, tdn = 0, tnld = 0;
        for (NhanVienService.HoSo h : nguoiXemLuong(c, locationId)) {
            if ("terminated".equals(h.e().getEmploymentStatus()) || "ctv".equals(h.vaiTro())) continue;
            long p1 = HrCaiDatService.p1(cd, h.vaiTro());
            long tong = luong.getOrDefault(h.e().getId(), 0L);
            long dn = HrCaiDatService.dnDong(p1);
            long nld = HrCaiDatService.nldDong(p1);
            dong.add(new NhanSuViews.DongBhxh(NhanVienService.rutGon(h), p1, HrCaiDatService.p2(tong, p1),
                    tong > 0 ? tong : p1, dn, nld, dn + nld));
            tp1 += p1;
            tdn += dn;
            tnld += nld;
        }
        return new NhanSuViews.BangBhxh(cd.tyLeDnDong(), cd.tyLeNldDong(), dong, tp1, tdn, tnld);
    }

    /* ═══════════════ Lương cơ bản ═══════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.BangLuongCoBan luongCoBan(String thang, String locationId) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauQuanLy(c);
        YearMonth ym = thang(thang);
        Map<Long, NhanSuViews.DongLuongCoBan> tinh = tinhLuongCoBan(c, ym, nguoiXemLuong(c, locationId));
        List<NhanSuViews.DongLuongCoBan> dong = tinh.values().stream()
                .filter(d -> !"ctv".equals(d.nhanVien().vaiTro())).toList();
        return new NhanSuViews.BangLuongCoBan(ym.toString(), ym.lengthOfMonth(), dong,
                dong.stream().mapToLong(NhanSuViews.DongLuongCoBan::luongTong).sum(),
                dong.stream().mapToLong(NhanSuViews.DongLuongCoBan::chiPhiLuong).sum());
    }

    Map<Long, NhanSuViews.DongLuongCoBan> tinhLuongCoBan(NhanVienService.Ctx c, YearMonth ym,
                                                         List<NhanVienService.HoSo> nguoi) {
        LocalDate dau = ym.atDay(1);
        LocalDate cuoi = ym.atEndOfMonth();
        Map<Long, Long> luong = luongHienTai(c.tenantId(), cuoi);
        Map<Long, Integer> chamCong = chamCong(c.tenantId(), dau, cuoi);
        Map<Long, List<LeaveRequest>> donTheoNguoi = new HashMap<>();
        for (LeaveRequest r : nghi.daDuyetTrongKhoang(c.tenantId(), dau, cuoi)) {
            donTheoNguoi.computeIfAbsent(r.getEmployee().getId(), k -> new ArrayList<>()).add(r);
        }
        Map<Long, Double> phepNamDaDung = phepNamDaDung(c.tenantId(), ym.getYear());

        Map<Long, NhanSuViews.DongLuongCoBan> out = new LinkedHashMap<>();
        for (NhanVienService.HoSo h : nguoi) {
            LocalDate vao = h.e().getHireDate() == null ? dau : h.e().getHireDate();
            LocalDate ra = h.e().getEndDate();
            if (vao.isAfter(cuoi) || (ra != null && ra.isBefore(dau))) continue;
            DayOfWeek off = h.e().getDefaultOffDow() == null ? DayOfWeek.SUNDAY : dow(h.e().getDefaultOffDow());
            int congChuan = Math.max(1, ym.lengthOfMonth() - demThu(dau, cuoi, off));

            LocalDate tu = vao.isAfter(dau) ? vao : dau;
            LocalDate den = ra != null && ra.isBefore(cuoi) ? ra : cuoi;
            int ngayLam = (int) (java.time.temporal.ChronoUnit.DAYS.between(tu, den) + 1) - demThu(tu, den, off);

            double coLuong = 0, khongLuong = 0;
            for (LeaveRequest r : donTheoNguoi.getOrDefault(h.e().getId(), List.of())) {
                LocalDate a = NghiPhepService.ngayDau(r).isBefore(tu) ? tu : NghiPhepService.ngayDau(r);
                LocalDate b = NghiPhepService.ngayCuoi(r).isAfter(den) ? den : NghiPhepService.ngayCuoi(r);
                if (b.isBefore(a)) continue;
                double n = (int) (java.time.temporal.ChronoUnit.DAYS.between(a, b) + 1) - demThu(a, b, off);
                if (n > 0 && r.getDayPart() != null && !NghiPhepService.FULL_DAY.equals(r.getDayPart())) n = 0.5; // V71
                if (Boolean.TRUE.equals(r.getIsPaid())) coLuong += n;
                else khongLuong += n;
            }
            Integer cc = chamCong.get(h.e().getId());
            boolean uocTinh = cc == null;
            double thucTe = uocTinh ? Math.max(0, ngayLam - coLuong - khongLuong) : cc;
            long tong = luong.getOrDefault(h.e().getId(), 0L);
            long chiPhi = Math.round(tong / (double) congChuan * (thucTe + coLuong));
            out.put(h.e().getId(), new NhanSuViews.DongLuongCoBan(NhanVienService.rutGon(h), tong, congChuan, thucTe,
                    coLuong, khongLuong, Math.max(0, hrParameters.integer(c.tenantId(), h.e().getHomeBranch().getId(),
                            HrParameterService.ANNUAL_LEAVE_DAYS, cuoi) - phepNamDaDung.getOrDefault(h.e().getId(), 0d)),
                    uocTinh, chiPhi));
        }
        return out;
    }

    /* ═══════════════ Hoa hồng + Lương tổng ═══════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.BangHoaHong hoaHong(String thang, String locationId) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauQuanLy(c);
        YearMonth ym = thang(thang);
        List<NhanVienService.HoSo> nguoi = nguoiXemLuong(c, locationId);
        Map<Long, NhanSuViews.DongHoaHong> dong = tinhHoaHong(c, ym, nguoi);
        List<NhanSuViews.DongHoaHong> ds = dong.values().stream()
                .filter(d -> d.doanhSoXacMinh() != 0 || d.hoaHongBan() != 0 || d.luongDay() != 0 || d.luongThucTe() != 0)
                .toList();
        return new NhanSuViews.BangHoaHong(ym.toString(), ds,
                ds.stream().mapToLong(NhanSuViews.DongHoaHong::doanhSoXacMinh).sum(),
                ds.stream().mapToLong(NhanSuViews.DongHoaHong::hoaHongBan).sum(),
                ds.stream().mapToLong(NhanSuViews.DongHoaHong::luongDay).sum(),
                ds.stream().mapToLong(NhanSuViews.DongHoaHong::tongNhan).sum());
    }

    Map<Long, NhanSuViews.DongHoaHong> tinhHoaHong(NhanVienService.Ctx c, YearMonth ym, List<NhanVienService.HoSo> nguoi) {
        NhanSuViews.CaiDatHr cd = caiDat.doc(c.tenantId(), false);
        Map<Long, Long> ds = doanhSo(c.tenantId(), ym);
        Map<Long, Long> chiTieu = chiTieu(c.tenantId(), ym);
        Map<Long, NhanSuViews.DongLuongCoBan> coBan = tinhLuongCoBan(c, ym, nguoi);
        Map<Long, long[]> day = tinhDay(c, ym, null).tongTheoHlv();

        Map<Long, NhanSuViews.DongHoaHong> out = new LinkedHashMap<>();
        for (NhanVienService.HoSo h : nguoi) {
            Long id = h.e().getId();
            long doanhSo = ds.getOrDefault(id, 0L);
            Long tg = chiTieu.get(id);
            double tyLe = cd.hoaHongTheoVaiTro().getOrDefault(h.vaiTro(), 0d);
            long hh = Math.round(doanhSo * tyLe / 100d);
            long[] d = day.getOrDefault(id, new long[3]);
            NhanSuViews.DongLuongCoBan cb = coBan.get(id);
            long thucTe = cb == null ? 0 : cb.chiPhiLuong();
            out.put(id, new NhanSuViews.DongHoaHong(NhanVienService.rutGon(h), doanhSo, tg,
                    tg == null || tg == 0 ? null : Math.round(doanhSo * 1000d / tg) / 10d, tyLe, hh,
                    (int) d[0], (int) d[1], d[2], thucTe, thucTe + hh + d[2]));
        }
        return out;
    }

    /* ═══════════════ Lương dạy lớp ═══════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.BangLuongLop luongLop(String thang, String locationId) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauQuanLy(c);
        YearMonth ym = thang(thang);
        KetQuaDay kq = tinhDay(c, ym, locationId);
        List<NhanVienService.HoSo> nguoi = nguoiXemLuong(c, locationId);
        Map<Long, StaffProSkill> ps = proSkill(c.tenantId());
        List<NhanSuViews.DongHlv> hlv = new ArrayList<>();
        for (NhanVienService.HoSo h : nguoi) {
            StaffProSkill p = ps.get(h.e().getId());
            long[] t = kq.tongTheoHlv().get(h.e().getId());
            List<String> loai = p == null ? List.of() : ProSkillService.docMang(p.getCoachTypes());
            boolean laHlv = p != null && (loai.contains("group_fitness") || loai.contains("personal_trainer")
                    || p.getRateClass() != null || p.getRateSgt() != null);
            if (!laHlv && t == null) continue;
            if ("terminated".equals(h.e().getEmploymentStatus()) && t == null) continue;
            hlv.add(new NhanSuViews.DongHlv(NhanVienService.rutGon(h), p == null ? null : p.getRank(),
                    p == null ? List.of() : ProSkillService.docMang(p.getSpecialties()),
                    p == null || p.getRateClass() == null ? null : p.getRateClass().longValue(),
                    p == null || p.getRateSgt() == null ? null : p.getRateSgt().longValue(),
                    t == null ? 0 : (int) t[0], t == null ? 0 : (int) t[1], t == null ? 0 : t[2],
                    suaLuongDuoc(c, h)));
        }
        return new NhanSuViews.BangLuongLop(ym.toString(), HE_SO, hlv, kq.buoi(),
                hlv.stream().mapToLong(NhanSuViews.DongHlv::thanhTien).sum());
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public NhanSuViews.DongHlv datDonGia(String id, NhanSuViews.DonGiaInput in) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nv.tai(c, id);
        if (!suaLuongDuoc(c, h)) throw new ProblemException(403, "Chỉ Quản lý CLB trở lên, cấp cao hơn, mới đặt được đơn giá.");
        if (in == null || (in.donGiaLop() != null && (in.donGiaLop() < 0 || in.donGiaLop() > 100_000_000L))
                || (in.donGiaSgt() != null && (in.donGiaSgt() < 0 || in.donGiaSgt() > 100_000_000L))) {
            throw ProblemException.field(400, "Đơn giá chưa hợp lệ.", "donGiaLop", "Đơn giá từ 0 tới 100 triệu.");
        }
        StaffProSkill p = ProSkillService.layHoacTao(em, c.tenantId(), h.e());
        p.setRateClass(in.donGiaLop() == null ? null : BigDecimal.valueOf(in.donGiaLop()));
        p.setRateSgt(in.donGiaSgt() == null ? null : BigDecimal.valueOf(in.donGiaSgt()));
        em.flush();
        audit.log("Employee", h.e().getId(), "SET_TEACH_RATE", null, in, h.e().getHomeBranch().getId());
        return new NhanSuViews.DongHlv(NhanVienService.rutGon(h), p.getRank(), ProSkillService.docMang(p.getSpecialties()),
                in.donGiaLop(), in.donGiaSgt(), 0, 0, 0, true);
    }

    record KetQuaDay(List<NhanSuViews.BuoiDay> buoi, Map<Long, long[]> tongTheoHlv) {}

    /** Buổi lớp / SGT trong tháng và tiền dạy theo HLV: [buổi lớp, buổi SGT, tiền]. */
    KetQuaDay tinhDay(NhanVienService.Ctx c, YearMonth ym, String locationId) {
        Long loc = LeadFlow.trimToNull(locationId) == null ? null : LeadFlow.parseIdOrNull(locationId);
        String sql = "select s.id, s.starts_at, s.ends_at, s.name, lower(s.session_kind), s.branch_id, ss.employee_id, "
                + "e.full_name, (select count(*) from bookings b where b.session_id = s.id "
                + "  and b.status in ('checked_in','completed','attended')) "
                + "from sessions s left join session_staff ss on ss.session_id = s.id "
                + "left join employees e on e.id = ss.employee_id "
                + "where s.tenant_id = :t and s.status <> 'cancelled' and lower(s.session_kind) in (:kinds) "
                + "and s.starts_at >= :tu and s.starts_at < :den order by s.starts_at, s.id";
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(sql)
                .setParameter("t", c.tenantId()).setParameter("kinds", List.copyOf(LOAI_LOP))
                .setParameter("tu", ym.atDay(1).atStartOfDay(VN).toOffsetDateTime())
                .setParameter("den", ym.plusMonths(1).atDay(1).atStartOfDay(VN).toOffsetDateTime())
                .getResultList();
        Map<Long, StaffProSkill> ps = proSkill(c.tenantId());
        Map<Long, List<ClassRate>> classRates = classRates(c.tenantId());
        List<NhanSuViews.BuoiDay> buoi = new ArrayList<>();
        Map<Long, long[]> tong = new HashMap<>();
        for (Object[] r : rows) {
            Long branchId = ((Number) r[5]).longValue();
            if (!c.canSeeBranch(branchId) || (loc != null && !loc.equals(branchId))) continue;
            OffsetDateTime bd = thoiGian(r[1]);
            OffsetDateTime kt = thoiGian(r[2]);
            int phut = (int) java.time.Duration.between(bd, kt).toMinutes();
            String kind = (String) r[4];
            boolean sgt = "sgt".equals(kind);
            Long hlvId = r[6] == null ? null : ((Number) r[6]).longValue();
            int soNguoi = ((Number) r[8]).intValue();
            double heSo = phut >= 55 ? 1.0 : phut >= 40 ? 0.8 : 0.6;
            StaffProSkill p = hlvId == null ? null : ps.get(hlvId);
            BigDecimal gia = sgt ? (p == null ? null : p.getRateSgt())
                    : classRateAt(classRates, hlvId, bd.atZoneSameInstant(VN).toLocalDate(), p);
            String lyDo = hlvId == null ? "chua-gan-hlv" : soNguoi == 0 ? "chua-co-nguoi" : gia == null ? "chua-co-don-gia" : null;
            long tien = lyDo == null ? Math.round(gia.doubleValue() * heSo) : 0;
            buoi.add(new NhanSuViews.BuoiDay(String.valueOf(((Number) r[0]).longValue()), LeadFlow.iso(bd), (String) r[3],
                    sgt ? "sgt" : "lop", phut, hlvId == null ? null : String.valueOf(hlvId), (String) r[7], soNguoi,
                    heSo, tien, lyDo));
            if (hlvId != null && soNguoi > 0) {
                long[] t = tong.computeIfAbsent(hlvId, k -> new long[3]);
                if (sgt) t[1]++;
                else t[0]++;
                t[2] += tien;
            }
        }
        return new KetQuaDay(buoi, tong);
    }

    /** Class rate of a pay term (UC-NS-04, S-05): the rate moved out of Pro Skill into compensation_terms. */
    record ClassRate(LocalDate from, LocalDate until, BigDecimal rate) {}

    /** employee_id → pay terms that carry a class rate, oldest first. */
    private Map<Long, List<ClassRate>> classRates(Long tenantId) {
        Map<Long, List<ClassRate>> out = new HashMap<>();
        for (Object o : em.createNativeQuery("""
                        select employee_id, valid_from, valid_until, class_rate from compensation_terms
                         where tenant_id = :t and class_rate is not null order by valid_from""")
                .setParameter("t", tenantId).getResultList()) {
            Object[] r = (Object[]) o;
            out.computeIfAbsent(((Number) r[0]).longValue(), k -> new ArrayList<>())
                    .add(new ClassRate(toDate(r[1]), toDate(r[2]), (BigDecimal) r[3]));
        }
        return out;
    }

    /** Class rate on the session day: the pay term first; Pro Skill only while no term carries a rate. */
    private static BigDecimal classRateAt(Map<Long, List<ClassRate>> rates, Long coachId, LocalDate day,
                                          StaffProSkill proSkill) {
        if (coachId != null) {
            for (ClassRate r : rates.getOrDefault(coachId, List.of())) {
                if (!r.from().isAfter(day) && (r.until() == null || !r.until().isBefore(day))) return r.rate();
            }
        }
        return proSkill == null ? null : proSkill.getRateClass();
    }

    private static LocalDate toDate(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        return LocalDate.parse(o.toString());
    }

    /* ═══════════════ Nguồn số liệu ═══════════════ */

    /** Người trong phạm vi mà người gọi xem được lương. */
    List<NhanVienService.HoSo> nguoiXemLuong(NhanVienService.Ctx c, String locationId) {
        return nv.trongPhamVi(c, locationId).stream().filter(h -> NhanVienService.xemDuocLuong(c, h)).toList();
    }

    static void yeuCauQuanLy(NhanVienService.Ctx c) {
        if (!c.co(MaQuyenSrs.PAYROLL_VIEW)) {
            throw new ProblemException(403, "Bạn chưa có quyền xem bảng lương (PAYROLL_VIEW).");
        }
    }

    private List<CompensationTerm> dieuKhoan(Long tenantId, Long employeeId) {
        return em.createQuery("select t from CompensationTerm t where t.tenant.id = :t and t.employee.id = :e "
                        + "order by t.validFrom desc", CompensationTerm.class)
                .setParameter("t", tenantId).setParameter("e", employeeId).getResultList();
    }

    private static Long luongTai(List<CompensationTerm> ds, LocalDate ngay) {
        for (CompensationTerm t : ds) {
            if (!t.getValidFrom().isAfter(ngay) && (t.getValidUntil() == null || !t.getValidUntil().isBefore(ngay))) {
                return t.getBaseAmount().longValue();
            }
        }
        return null;
    }

    /** employee_id → lương tổng hiệu lực tại ngày. */
    Map<Long, Long> luongHienTai(Long tenantId, LocalDate ngay) {
        Map<Long, Long> out = new HashMap<>();
        for (CompensationTerm t : em.createQuery("select t from CompensationTerm t where t.tenant.id = :t "
                        + "and t.validFrom <= :d and (t.validUntil is null or t.validUntil >= :d) order by t.validFrom",
                        CompensationTerm.class)
                .setParameter("t", tenantId).setParameter("d", ngay).getResultList()) {
            out.put(t.getEmployee().getId(), t.getBaseAmount().longValue());
        }
        return out;
    }

    /** employee_id → số ngày có giờ vào (chấm công) trong khoảng; chỉ người có dữ liệu. */
    private Map<Long, Integer> chamCong(Long tenantId, LocalDate tu, LocalDate den) {
        String sql = "select a.employee_id, count(distinct cast(a.clock_in_at at time zone 'Asia/Ho_Chi_Minh' as date)) "
                + "from employee_attendance a where a.tenant_id = :t and a.approval_status <> 'rejected' "
                + "and a.clock_in_at >= :tu and a.clock_in_at < :den group by a.employee_id";
        Map<Long, Integer> out = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(sql).setParameter("t", tenantId)
                .setParameter("tu", tu.atStartOfDay(VN).toOffsetDateTime())
                .setParameter("den", den.plusDays(1).atStartOfDay(VN).toOffsetDateTime())
                .getResultList();
        for (Object[] r : rows) out.put(((Number) r[0]).longValue(), ((Number) r[1]).intValue());
        return out;
    }

    private Map<Long, Double> phepNamDaDung(Long tenantId, int nam) {
        Map<Long, Double> out = new HashMap<>();
        for (LeaveRequest r : em.createQuery("select r from LeaveRequest r where r.tenant.id = :t "
                        + "and r.leaveType = 'annual_paid' and r.status = 'approved' and r.startsAt >= :tu and r.startsAt < :den",
                        LeaveRequest.class)
                .setParameter("t", tenantId)
                .setParameter("tu", NghiPhepService.dau(LocalDate.of(nam, 1, 1)))
                .setParameter("den", NghiPhepService.dau(LocalDate.of(nam + 1, 1, 1))).getResultList()) {
            out.merge(r.getEmployee().getId(), NghiPhepService.soNgay(r), Double::sum);
        }
        return out;
    }

    /**
     * employee_id → doanh số đã xác minh (VND) trong tháng, để tính hoa hồng bán.
     *
     * <p>31/10: chỉ HỢP ĐỒNG ({@code orders.channel = 'contract'}). Đơn bán tại quầy (vé ngày, hàng lẻ —
     * {@code pos}) là nghiệp vụ lễ tân, không tính hoa hồng. Hợp đồng ghi cho người bán được gán
     * ({@code sales_attributions}, chia đều); chưa gán → sale phụ trách lead; không bao giờ người lập.
     *
     * <p>L5 (SRS Nhân sự): doanh số = phần phiếu thu phân bổ vào dòng hợp đồng, trừ phí POS phân bổ, bỏ VAT
     * theo thuế suất của dòng — cùng công thức cột {@code legacy_wb_basis} của {@code v_daily_collections}.
     * Chỉ phiếu thu ({@code receipt}); hoàn tiền cho khách KHÔNG trừ doanh số (GĐ-02). Phiếu thu bị huỷ
     * không còn {@code confirmed} nên tự rơi khỏi tổng.
     */
    Map<Long, Long> doanhSo(Long tenantId, YearMonth ym) {
        String sql = "with p as (select p.order_id, sum((pa.gross_amount - pa.allocated_pos_fee) / (1 + i.tax_rate)) as tien "
                + "  from payments p join orders o on o.id = p.order_id "
                + "  join payment_allocations pa on pa.payment_id = p.id "
                + "  join order_items i on i.id = pa.order_item_id "
                + "  where p.tenant_id = :t and p.status = 'confirmed' and p.direction = 'receipt' "
                + "  and o.status <> 'cancelled' and o.channel = 'contract' "
                + "  and p.paid_at >= :tu and p.paid_at < :den group by p.order_id), "
                + "a as (select distinct oi.order_id, sa.employee_id from sales_attributions sa "
                + "  join order_items oi on oi.id = sa.order_item_id where sa.tenant_id = :t), "
                + "n as (select order_id, count(*) as so from a group by order_id) "
                + "select a.employee_id, sum(p.tien / n.so) from p join a on a.order_id = p.order_id "
                + "  join n on n.order_id = p.order_id group by a.employee_id "
                + "union all "
                /* Hợp đồng chưa gán người bán → sale phụ trách lead, KHÔNG lùi về người lập (admin, lễ tân
                   lập hộ không phải người bán). */
                + "select l.assigned_sale_id, sum(p.tien) from p "
                + "  join orders o on o.id = p.order_id join leads l on l.id = o.lead_id "
                + "  where not exists (select 1 from a where a.order_id = p.order_id) "
                + "  and l.assigned_sale_id is not null "
                + "  group by l.assigned_sale_id";
        Map<Long, Long> out = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(sql).setParameter("t", tenantId)
                .setParameter("tu", ym.atDay(1).atStartOfDay(VN).toOffsetDateTime())
                .setParameter("den", ym.plusMonths(1).atDay(1).atStartOfDay(VN).toOffsetDateTime())
                .getResultList();
        for (Object[] r : rows) {
            out.merge(((Number) r[0]).longValue(), Math.round(((Number) r[1]).doubleValue()), Long::sum);
        }
        return out;
    }

    /** employee_id → chỉ tiêu doanh số tháng (kpi_targets, như màn Hiệu suất bán hàng). */
    private Map<Long, Long> chiTieu(Long tenantId, YearMonth ym) {
        String sql = "select k.employee_id, max(k.target_value) from kpi_targets k where k.tenant_id = :t "
                + "and k.scope = 'employee' and k.metric_code = 'doanh_so_da_thu' and k.basis = 'cash_collected' "
                + "and k.target_kind = 'target' and k.period_start = :p and k.employee_id is not null group by k.employee_id";
        Map<Long, Long> out = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(sql).setParameter("t", tenantId).setParameter("p", ym.atDay(1))
                .getResultList();
        for (Object[] r : rows) out.put(((Number) r[0]).longValue(), ((Number) r[1]).longValue());
        return out;
    }

    private Map<Long, StaffProSkill> proSkill(Long tenantId) {
        Map<Long, StaffProSkill> out = new HashMap<>();
        for (StaffProSkill p : em.createQuery("select p from StaffProSkill p where p.tenant.id = :t", StaffProSkill.class)
                .setParameter("t", tenantId).getResultList()) {
            out.put(p.getEmployee().getId(), p);
        }
        return out;
    }

    static YearMonth thang(String v) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return YearMonth.now(VN);
        try {
            return YearMonth.parse(s);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Tháng không hợp lệ.", "thang", "Dạng YYYY-MM.");
        }
    }

    /** 0 = Chủ nhật, 1..6 = Thứ 2..Thứ 7. */
    static DayOfWeek dow(int v) {
        return v == 0 ? DayOfWeek.SUNDAY : DayOfWeek.of(v);
    }

    /** Số ngày là thứ `d` trong [tu, den]. */
    static int demThu(LocalDate tu, LocalDate den, DayOfWeek d) {
        if (den.isBefore(tu)) return 0;
        int n = 0;
        for (LocalDate x = tu; !x.isAfter(den); x = x.plusDays(1)) if (x.getDayOfWeek() == d) n++;
        return n;
    }

    private static OffsetDateTime thoiGian(Object o) {
        if (o instanceof OffsetDateTime t) return t;
        if (o instanceof java.time.Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        throw new IllegalStateException("Kiểu thời gian lạ: " + o);
    }
}
