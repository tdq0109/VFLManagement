package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.entity.hr.PayrollLine;
import vn.vfl.crm.entity.hr.PayrollPeriod;
import vn.vfl.crm.entity.hr.PayrollSlip;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Phiếu lương (theo commercial-console, mục 7): mỗi người một phiếu mỗi kỳ (tháng).
 *
 * <ul>
 *   <li>Giám đốc / CEO soạn phiếu nháp — sửa tự do. Chỉ CEO phát hành; phát hành xong phiếu KHOÁ.</li>
 *   <li>Dòng phiếu theo nhóm P1 (lương tối thiểu, căn cứ BH) · P2 (lương hiệu suất) · P3 (hoa hồng
 *       dạy lớp / dịch vụ PT-SGT / bán hàng) · Bảo hiểm (khấu trừ, số âm) · Khác. Thành tiền =
 *       số lượng × đơn giá; thực nhận = tổng các dòng.</li>
 *   <li>"Gợi ý" dựng sẵn các dòng từ bảng lương tháng (lương theo công, hoa hồng, lương dạy lớp,
 *       khấu trừ BH phần người lao động) — người soạn vẫn xem lại rồi mới lưu.</li>
 *   <li>Nhân viên xem phiếu ĐÃ phát hành của mình; mở xem thì ghi mốc "đã xem".</li>
 * </ul>
 */
@Service
public class PhieuLuongService {

    static final Set<String> NHOM = Set.of("P1", "P2", "P3_LOP", "P3_DV", "P3_BAN", "BAOHIEM", "KHAC");

    @PersistenceContext
    private EntityManager em;

    private final NhanVienService nv;
    private final BangLuongService bangLuong;
    private final HrCaiDatService caiDat;
    private final AuditService audit;

    public PhieuLuongService(NhanVienService nv, BangLuongService bangLuong, HrCaiDatService caiDat, AuditService audit) {
        this.nv = nv;
        this.bangLuong = bangLuong;
        this.caiDat = caiDat;
        this.audit = audit;
    }

    /* ═══════════════ Đọc ═══════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.DanhSachPhieu danhSach(String ky) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauSoan(c);
        YearMonth ym = BangLuongService.thang(ky);
        Map<Long, NhanVienService.HoSo> ps = phamVi(c);
        List<PayrollSlip> ds = em.createQuery("select s from PayrollSlip s join fetch s.payrollPeriod p "
                        + "where s.tenant.id = :t and p.periodCode = :k order by s.id", PayrollSlip.class)
                .setParameter("t", c.tenantId()).setParameter("k", ym.toString()).getResultList();
        Map<Long, List<PayrollLine>> dong = dong(ds);
        List<NhanSuViews.PhieuLuong> out = new ArrayList<>();
        for (PayrollSlip s : ds) {
            NhanVienService.HoSo h = ps.get(s.getEmployee().getId());
            if (h == null) continue;
            out.add(view(s, h, dong.getOrDefault(s.getId(), List.of()), false));
        }
        return new NhanSuViews.DanhSachPhieu(ym.toString(), out, quyen(c));
    }

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.PhieuLuong chiTiet(String id) {
        NhanVienService.Ctx c = nv.ctx();
        PayrollSlip s = phieu(c, id);
        NhanVienService.HoSo h = nv.tai(c, String.valueOf(s.getEmployee().getId()));
        boolean cuaMinh = h.laChinhMinh(c) && "issued".equals(s.getStatus());
        if (!cuaMinh) yeuCauSoan(c);
        return view(s, h, dong(List.of(s)).getOrDefault(s.getId(), List.of()), true);
    }

    /** Phiếu đã phát hành của chính người gọi, mới nhất trước. */
    @Transactional(readOnly = true)
    @PreAuthorize("isAuthenticated()")
    public List<NhanSuViews.PhieuLuong> cuaToi() {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo toi = nv.cuaToi(c);
        if (toi == null) return List.of();
        List<PayrollSlip> ds = em.createQuery("select s from PayrollSlip s join fetch s.payrollPeriod p "
                        + "where s.tenant.id = :t and s.employee.id = :e and s.status = 'issued' "
                        + "order by p.periodCode desc", PayrollSlip.class)
                .setParameter("t", c.tenantId()).setParameter("e", toi.e().getId()).getResultList();
        Map<Long, List<PayrollLine>> dong = dong(ds);
        return ds.stream().map(s -> view(s, toi, dong.getOrDefault(s.getId(), List.of()), true)).toList();
    }

    @Transactional
    @PreAuthorize("isAuthenticated()")
    public NhanSuViews.PhieuLuong daXem(String id) {
        NhanVienService.Ctx c = nv.ctx();
        PayrollSlip s = phieu(c, id);
        NhanVienService.HoSo toi = nv.cuaToi(c);
        if (toi == null || !toi.e().getId().equals(s.getEmployee().getId()) || !"issued".equals(s.getStatus())) {
            throw ProblemException.notFound("Không tìm thấy phiếu lương.");
        }
        if (s.getAcknowledgedAt() == null) s.setAcknowledgedAt(OffsetDateTime.now());
        em.flush();
        return view(s, toi, dong(List.of(s)).getOrDefault(s.getId(), List.of()), true);
    }

    /** Dòng gợi ý cho phiếu của một người một kỳ, từ bảng lương tháng. */
    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public List<NhanSuViews.DongPhieu> goiY(String nhanVienId, String ky) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauSoan(c);
        YearMonth ym = BangLuongService.thang(ky);
        NhanVienService.HoSo h = nv.tai(c, nhanVienId);
        NhanSuViews.CaiDatHr cd = caiDat.doc(c.tenantId(), false);
        long p1 = HrCaiDatService.p1(cd, h.vaiTro());
        NhanSuViews.DongHoaHong hh = bangLuong.tinhHoaHong(c, ym, List.of(h)).get(h.e().getId());
        NhanSuViews.DongLuongCoBan cb = bangLuong.tinhLuongCoBan(c, ym, List.of(h)).get(h.e().getId());

        List<NhanSuViews.DongPhieu> out = new ArrayList<>();
        long theoCong = cb == null ? 0 : cb.chiPhiLuong();
        long dongP1 = Math.min(p1, theoCong);
        String cong = cb == null ? "" : " · " + so(cb.congThucTe() + cb.phepCoLuong()) + "/" + cb.congChuan() + " công";
        if (p1 > 0) out.add(new NhanSuViews.DongPhieu(null, "P1", "Lương tối thiểu (căn cứ đóng BH)" + cong, 1, dongP1, dongP1));
        long dongP2 = theoCong - dongP1;
        out.add(new NhanSuViews.DongPhieu(null, "P2", "Lương hiệu suất" + cong, 1, dongP2, dongP2));
        if (hh != null && hh.luongDay() > 0) {
            out.add(new NhanSuViews.DongPhieu(null, "P3_LOP", "Hoa hồng dạy lớp · " + hh.buoiLop() + " buổi lớp, "
                    + hh.buoiSgt() + " buổi SGT", 1, hh.luongDay(), hh.luongDay()));
        }
        if (hh != null && hh.hoaHongBan() > 0) {
            out.add(new NhanSuViews.DongPhieu(null, "P3_BAN", "Hoa hồng bán hàng · " + so(hh.tyLeHoaHong())
                    + "% × doanh số xác minh " + String.format("%,d", hh.doanhSoXacMinh()).replace(',', '.'),
                    1, hh.hoaHongBan(), hh.hoaHongBan()));
        }
        if (p1 > 0) {
            long bh = HrCaiDatService.nldDong(p1);
            out.add(new NhanSuViews.DongPhieu(null, "BAOHIEM", "BHXH, BHYT, BHTN phần người lao động ("
                    + so(HrCaiDatService.TY_LE_NLD) + "% × P1)", 1, -bh, -bh));
        }
        return out;
    }

    /* ═══════════════ Ghi ═══════════════ */

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public NhanSuViews.PhieuLuong tao(NhanSuViews.PhieuLuongInput in) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauSoan(c);
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu.");
        NhanVienService.HoSo h = nv.tai(c, in.nhanVienId());
        if (!NhanVienService.xemDuocLuong(c, h) || h.laChinhMinh(c)) {
            throw new ProblemException(403, "Không soạn được phiếu lương cho người này.");
        }
        YearMonth ym = BangLuongService.thang(in.ky());
        PayrollPeriod ky = ky(c.tenantId(), ym);
        long trung = em.createQuery("select count(s) from PayrollSlip s where s.tenant.id = :t and s.payrollPeriod.id = :p "
                        + "and s.employee.id = :e", Long.class)
                .setParameter("t", c.tenantId()).setParameter("p", ky.getId()).setParameter("e", h.e().getId())
                .getSingleResult();
        if (trung > 0) throw ProblemException.conflict("Người này đã có phiếu lương kỳ " + ym + ".");
        List<NhanSuViews.DongPhieuInput> dong = kiemDong(in.dong());
        PayrollSlip s = PayrollSlip.builder()
                .tenant(em.getReference(Tenant.class, c.tenantId()))
                .payrollPeriod(ky).employee(h.e()).status("draft").currency("VND")
                .note(ghiChu(in.ghiChu())).calculatedAt(OffsetDateTime.now())
                .build();
        em.persist(s);
        ghiDong(c, s, dong);
        em.flush();
        audit.log("PayrollSlip", s.getId(), "CREATE", null, null, h.e().getHomeBranch().getId());
        return view(s, h, dong(List.of(s)).getOrDefault(s.getId(), List.of()), true);
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public NhanSuViews.PhieuLuong sua(String id, NhanSuViews.PhieuLuongInput in) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauSoan(c);
        PayrollSlip s = phieu(c, id);
        NhanVienService.HoSo h = nv.tai(c, String.valueOf(s.getEmployee().getId()));
        if (!"draft".equals(s.getStatus())) throw ProblemException.conflict("Phiếu đã phát hành — không sửa được.");
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu.");
        List<NhanSuViews.DongPhieuInput> dong = kiemDong(in.dong());
        em.createQuery("delete from PayrollLine l where l.payrollSlip.id = :s").setParameter("s", s.getId()).executeUpdate();
        s.setNote(ghiChu(in.ghiChu()));
        s.setCalculatedAt(OffsetDateTime.now());
        ghiDong(c, s, dong);
        em.flush();
        audit.log("PayrollSlip", s.getId(), "UPDATE", null, null, h.e().getHomeBranch().getId());
        return view(s, h, dong(List.of(s)).getOrDefault(s.getId(), List.of()), true);
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public void xoa(String id) {
        NhanVienService.Ctx c = nv.ctx();
        yeuCauSoan(c);
        PayrollSlip s = phieu(c, id);
        nv.tai(c, String.valueOf(s.getEmployee().getId()));
        if (!"draft".equals(s.getStatus())) throw ProblemException.conflict("Phiếu đã phát hành — không xoá được.");
        em.createQuery("delete from PayrollLine l where l.payrollSlip.id = :s").setParameter("s", s.getId()).executeUpdate();
        em.remove(s);
        em.flush();
        audit.log("PayrollSlip", s.getId(), "DELETE", null, null, null);
    }

    /** Phát hành: chỉ CEO; phiếu khoá, nhân viên thấy ở "Phiếu lương của tôi". */
    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public NhanSuViews.PhieuLuong phatHanh(String id) {
        NhanVienService.Ctx c = nv.ctx();
        if (!c.co(MaQuyenSrs.PAYROLL_ISSUE)) throw new ProblemException(403, "Bạn chưa có quyền phát hành phiếu lương (PAYROLL_ISSUE).");
        PayrollSlip s = phieu(c, id);
        NhanVienService.HoSo h = nv.tai(c, String.valueOf(s.getEmployee().getId()));
        if (!"draft".equals(s.getStatus())) throw ProblemException.conflict("Phiếu đã phát hành.");
        List<PayrollLine> dong = dong(List.of(s)).getOrDefault(s.getId(), List.of());
        if (dong.isEmpty()) throw ProblemException.conflict("Phiếu chưa có dòng nào.");
        s.setStatus("issued");
        s.setIssuedAt(OffsetDateTime.now());
        s.setIssuedBy(em.getReference(User.class, c.userId()));
        em.flush();
        audit.log("PayrollSlip", s.getId(), "ISSUE", null, null, h.e().getHomeBranch().getId());
        return view(s, h, dong, true);
    }

    /* ═══════════════ Nội bộ ═══════════════ */

    static void yeuCauSoan(NhanVienService.Ctx c) {
        if (!c.co(MaQuyenSrs.PAYROLL_APPROVE)) {
            throw new ProblemException(403, "Bạn chưa có quyền soạn và xem phiếu lương của nhân viên (PAYROLL_APPROVE).");
        }
    }

    private static NhanSuViews.QuyenPhieu quyen(NhanVienService.Ctx c) {
        return new NhanSuViews.QuyenPhieu(c.co(MaQuyenSrs.PAYROLL_APPROVE), c.co(MaQuyenSrs.PAYROLL_ISSUE));
    }

    private Map<Long, NhanVienService.HoSo> phamVi(NhanVienService.Ctx c) {
        return nv.trongPhamVi(c, null).stream()
                .filter(h -> NhanVienService.xemDuocLuong(c, h))
                .collect(Collectors.toMap(h -> h.e().getId(), Function.identity(), (a, b) -> a));
    }

    private PayrollSlip phieu(NhanVienService.Ctx c, String id) {
        Long sid = LeadFlow.parseIdOrNull(id);
        PayrollSlip s = sid == null ? null : em.createQuery("select s from PayrollSlip s join fetch s.payrollPeriod "
                        + "where s.id = :id and s.tenant.id = :t", PayrollSlip.class)
                .setParameter("id", sid).setParameter("t", c.tenantId()).getResultStream().findFirst().orElse(null);
        if (s == null) throw ProblemException.notFound("Không tìm thấy phiếu lương.");
        return s;
    }

    private PayrollPeriod ky(Long tenantId, YearMonth ym) {
        PayrollPeriod p = em.createQuery("select p from PayrollPeriod p where p.tenant.id = :t and p.periodCode = :k",
                        PayrollPeriod.class)
                .setParameter("t", tenantId).setParameter("k", ym.toString()).getResultStream().findFirst().orElse(null);
        if (p != null) return p;
        p = PayrollPeriod.builder().tenant(em.getReference(Tenant.class, tenantId)).periodCode(ym.toString())
                .startsOn(ym.atDay(1)).endsOn(ym.atEndOfMonth()).status("draft").build();
        em.persist(p);
        em.flush();
        return p;
    }

    private static List<NhanSuViews.DongPhieuInput> kiemDong(List<NhanSuViews.DongPhieuInput> ds) {
        List<NhanSuViews.DongPhieuInput> out = new ArrayList<>();
        ProblemException.Errors err = new ProblemException.Errors();
        if (ds != null && ds.size() > 50) err.add("dong", "Tối đa 50 dòng.");
        for (int i = 0; ds != null && i < Math.min(50, ds.size()); i++) {
            NhanSuViews.DongPhieuInput d = ds.get(i);
            if (d == null) continue;
            String noiDung = LeadFlow.trimToNull(d.noiDung());
            long donGia = d.donGia() == null ? 0 : d.donGia();
            double sl = d.soLuong() == null ? 1 : d.soLuong();
            if (noiDung == null && donGia == 0) continue;
            if (d.nhom() == null || !NHOM.contains(d.nhom())) err.add("dong." + i + ".nhom", "Chọn nhóm.");
            if (noiDung == null) err.add("dong." + i + ".noiDung", "Nhập nội dung dòng.");
            else if (noiDung.length() > 200) err.add("dong." + i + ".noiDung", "Tối đa 200 ký tự.");
            if (sl < 0 || sl > 10_000) err.add("dong." + i + ".soLuong", "Số lượng 0–10.000.");
            if (Math.abs(donGia) > 10_000_000_000L) err.add("dong." + i + ".donGia", "Đơn giá quá lớn.");
            out.add(new NhanSuViews.DongPhieuInput(d.nhom(), noiDung, sl, donGia));
        }
        err.throwIfAny("Phiếu lương chưa hợp lệ.");
        return out;
    }

    private void ghiDong(NhanVienService.Ctx c, PayrollSlip s, List<NhanSuViews.DongPhieuInput> ds) {
        int i = 0;
        for (NhanSuViews.DongPhieuInput d : ds) {
            BigDecimal sl = BigDecimal.valueOf(d.soLuong());
            BigDecimal dg = BigDecimal.valueOf(d.donGia());
            em.persist(PayrollLine.builder()
                    .tenant(em.getReference(Tenant.class, c.tenantId()))
                    .payrollSlip(s).componentCode(d.nhom()).description(d.noiDung())
                    .quantity(sl).unitRate(dg).amountSigned(sl.multiply(dg).setScale(0, RoundingMode.HALF_UP))
                    .sortOrder(i++)
                    .build());
        }
    }

    private Map<Long, List<PayrollLine>> dong(List<PayrollSlip> ds) {
        if (ds.isEmpty()) return Map.of();
        Map<Long, List<PayrollLine>> out = new HashMap<>();
        for (PayrollLine l : em.createQuery("select l from PayrollLine l where l.payrollSlip.id in :ids "
                        + "order by l.sortOrder, l.id", PayrollLine.class)
                .setParameter("ids", ds.stream().map(PayrollSlip::getId).toList()).getResultList()) {
            out.computeIfAbsent(l.getPayrollSlip().getId(), k -> new ArrayList<>()).add(l);
        }
        return out;
    }

    private static NhanSuViews.PhieuLuong view(PayrollSlip s, NhanVienService.HoSo h, List<PayrollLine> ls, boolean coDong) {
        long tong = ls.stream().mapToLong(l -> l.getAmountSigned().longValue()).sum();
        User ph = s.getIssuedBy();
        Employee phe = ph == null ? null : ph.getEmployee();
        return new NhanSuViews.PhieuLuong(String.valueOf(s.getId()), NhanVienService.rutGon(h), s.getPayrollPeriod().getPeriodCode(),
                tong, s.getStatus(), LeadFlow.iso(s.getIssuedAt()),
                ph == null ? null : phe != null ? phe.getFullName() : ph.getLogin(),
                LeadFlow.iso(s.getAcknowledgedAt()), s.getNote(),
                coDong ? ls.stream().map(l -> new NhanSuViews.DongPhieu(String.valueOf(l.getId()), l.getComponentCode(),
                        l.getDescription(), l.getQuantity().doubleValue(),
                        l.getUnitRate() == null ? 0 : l.getUnitRate().longValue(), l.getAmountSigned().longValue())).toList()
                        : null);
    }

    private static String ghiChu(String v) {
        String s = LeadFlow.trimToNull(v);
        if (s != null && s.length() > 1000) throw ProblemException.field(400, "Ghi chú quá dài.", "ghiChu", "Tối đa 1000 ký tự.");
        return s;
    }

    private static String so(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
