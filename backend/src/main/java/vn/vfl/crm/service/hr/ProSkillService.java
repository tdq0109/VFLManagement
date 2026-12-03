package vn.vfl.crm.service.hr;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.entity.hr.StaffProSkill;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Profile Pro Skill của HLV / Coach (theo commercial-console): ảnh, loại HLV, chuyên sâu, bằng
 * cấp, giới thiệu, kinh nghiệm làm việc, hạng (Junior / Senior / Master).
 *
 * <p>S-26 (GĐ-16): the profile API no longer returns teaching rates — they are pay data (pay terms, class-pay
 * tab of the payroll screen). The rate columns stay in staff_pro_skills only for that tab. The booking screen
 * reads a pay-free card through {@link #coachCard}.
 *
 * Quyền: tự sửa hồ sơ của mình; Quản lý CLB trở lên sửa cho người cấp thấp hơn. Xếp hạng chỉ cấp
 * trên (Quản lý CLB trở lên). Ảnh / file bằng cấp nhận đường link (http/https) — chưa có kho
 * lưu tệp ở backend.
 */
@Service
public class ProSkillService {

    private static final TypeReference<List<String>> MANG = new TypeReference<>() {};
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_EXPERIENCE = 10;
    private static final Pattern YEAR = Pattern.compile("^(19|20)\\d{2}$");

    @PersistenceContext
    private EntityManager em;

    private final NhanVienService nv;
    private final HrCaiDatService caiDat;
    private final AuditService audit;
    private final ObjectMapper objectMapper;

    public ProSkillService(NhanVienService nv, HrCaiDatService caiDat, AuditService audit, ObjectMapper objectMapper) {
        this.nv = nv;
        this.caiDat = caiDat;
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.DanhSachProSkill danhSach(String locationId) {
        NhanVienService.Ctx c = nv.ctx();
        List<NhanVienService.HoSo> ps = nv.trongPhamVi(c, locationId);
        Map<Long, StaffProSkill> co = new HashMap<>();
        for (StaffProSkill p : em.createQuery("select p from StaffProSkill p where p.tenant.id = :t", StaffProSkill.class)
                .setParameter("t", c.tenantId()).getResultList()) {
            co.put(p.getEmployee().getId(), p);
        }
        List<NhanSuViews.ProSkill> hoSo = new ArrayList<>();
        List<NhanSuViews.NguoiRutGon> chuaCo = new ArrayList<>();
        for (NhanVienService.HoSo h : ps) {
            StaffProSkill p = co.get(h.e().getId());
            if (p != null) hoSo.add(view(c, h, p));
            else if (!"terminated".equals(h.e().getEmploymentStatus())) chuaCo.add(NhanVienService.rutGon(h));
        }
        return new NhanSuViews.DanhSachProSkill(caiDat.doc(c.tenantId(), false).loaiHlv(), hoSo, chuaCo,
                c.rank() >= NhanVienService.RANK.get("manager"));
    }

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.ProSkill chiTiet(String nhanVienId) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nv.tai(c, nhanVienId);
        StaffProSkill p = tim(c.tenantId(), h.e().getId());
        if (p == null) throw ProblemException.notFound("Người này chưa có hồ sơ Pro Skill.");
        return view(c, h, p);
    }

    /** Thêm một nhân viên vào Pro Skill (hồ sơ trống). */
    @Transactional
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.ProSkill them(String nhanVienId) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nv.tai(c, nhanVienId);
        if (!suaDuoc(c, h)) throw new ProblemException(403, "Bạn không sửa được hồ sơ Pro Skill của người này.");
        StaffProSkill p = layHoacTao(em, c.tenantId(), h.e());
        em.flush();
        return view(c, h, p);
    }

    @Transactional
    @PreAuthorize(NhanVienService.READ)
    public NhanSuViews.ProSkill luu(String nhanVienId, NhanSuViews.ProSkillInput in) {
        NhanVienService.Ctx c = nv.ctx();
        NhanVienService.HoSo h = nv.tai(c, nhanVienId);
        if (!suaDuoc(c, h)) throw new ProblemException(403, "Bạn không sửa được hồ sơ Pro Skill của người này.");
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu.");
        ProblemException.Errors err = new ProblemException.Errors();

        Set<String> maLoai = caiDat.doc(c.tenantId(), false).loaiHlv().stream()
                .map(NhanSuViews.LoaiHlv::ma).collect(Collectors.toSet());
        List<String> loai = sach(in.loaiHlv(), 10, 40);
        for (String l : loai) if (!maLoai.contains(l)) err.add("loaiHlv", "Loại HLV lạ: " + l);
        List<String> chuyenSau = sach(in.chuyenSau(), 30, 60);
        String anh = LeadFlow.trimToNull(in.anhUrl());
        if (anh != null && !laLink(anh)) err.add("anhUrl", "Ảnh phải là đường link http(s).");

        List<NhanSuViews.BangCap> bangCap = new ArrayList<>();
        if (in.bangCap() != null) {
            if (in.bangCap().size() > 20) err.add("bangCap", "Tối đa 20 bằng cấp.");
            for (int i = 0; i < Math.min(20, in.bangCap().size()); i++) {
                NhanSuViews.BangCap b = in.bangCap().get(i);
                if (b == null) continue;
                String ten = LeadFlow.trimToNull(b.ten());
                String file = LeadFlow.trimToNull(b.fileUrl());
                if (ten == null && file == null) continue;
                if (ten != null && ten.length() > 150) err.add("bangCap." + i + ".ten", "Tối đa 150 ký tự.");
                if (file != null && !laLink(file)) err.add("bangCap." + i + ".fileUrl", "Đường link http(s).");
                bangCap.add(new NhanSuViews.BangCap(ten, cat(b.toChuc(), 150), cat(b.nam(), 10), file));
            }
        }
        NhanSuViews.GioiThieu g = in.gioiThieu();
        List<NhanSuViews.Experience> experience = new ArrayList<>();
        if (g != null && g.experience() != null) {
            if (g.experience().size() > MAX_EXPERIENCE) err.add("gioiThieu.experience", "Tối đa 10 nơi làm việc.");
            for (int i = 0; i < Math.min(MAX_EXPERIENCE, g.experience().size()); i++) {
                NhanSuViews.Experience x = g.experience().get(i);
                if (x == null) continue;
                String place = cat(x.place(), 150);
                String role = cat(x.role(), 100);
                if (place == null && role == null) continue;
                if (place == null) err.add("gioiThieu.experience." + i + ".place", "Nhập nơi làm việc.");
                String from = cat(x.fromYear(), 4);
                String to = cat(x.toYear(), 4);
                if (from != null && !YEAR.matcher(from).matches()) {
                    err.add("gioiThieu.experience." + i + ".fromYear", "Năm gồm 4 chữ số.");
                }
                if (to != null && !YEAR.matcher(to).matches()) {
                    err.add("gioiThieu.experience." + i + ".toYear", "Năm gồm 4 chữ số.");
                } else if (from != null && to != null && to.compareTo(from) < 0) {
                    err.add("gioiThieu.experience." + i + ".toYear", "Năm kết thúc trước năm bắt đầu.");
                }
                experience.add(new NhanSuViews.Experience(place, role, from, to));
            }
        }
        NhanSuViews.GioiThieu gioiThieu = g == null ? null : new NhanSuViews.GioiThieu(cat(g.chucDanh(), 100),
                cat(g.namKinhNghiem(), 10), cat(g.ngonNgu(), 150), cat(g.soThich(), 300), cat(g.trietLy(), 1000),
                sach(g.thanhTich(), 10, 300), List.copyOf(experience));
        String hang = LeadFlow.trimToNull(in.hang());
        if (hang != null && !HrCaiDatService.HANG.contains(hang)) err.add("hang", "Hạng lạ.");
        String bietDanh = LeadFlow.trimToNull(in.bietDanh());
        if (bietDanh != null && bietDanh.length() > 100) err.add("bietDanh", "Tối đa 100 ký tự.");
        err.throwIfAny("Hồ sơ Pro Skill chưa hợp lệ.");

        StaffProSkill p = layHoacTao(em, c.tenantId(), h.e());
        if (!Objects.equals(hang, p.getRank())) {
            if (!xepHangDuoc(c, h)) throw new ProblemException(403, "Chỉ cấp trên (Quản lý CLB trở lên) xếp hạng HLV.");
            p.setRank(hang);
        }
        p.setPhotoUrl(anh);
        p.setCoachTypes(ghi(loai));
        p.setSpecialties(ghi(chuyenSau));
        p.setCerts(ghi(bangCap));
        p.setBio(ghi(gioiThieu == null ? Map.of() : gioiThieu));
        h.e().setDisplayName(bietDanh);
        em.flush();
        audit.log("Employee", h.e().getId(), "UPDATE_PRO_SKILL", null, null, h.e().getHomeBranch().getId());
        return view(c, h, p);
    }

    /* ─────────── Dùng chung ─────────── */

    static StaffProSkill layHoacTao(EntityManager em, Long tenantId, Employee e) {
        StaffProSkill p = em.createQuery("select p from StaffProSkill p where p.tenant.id = :t and p.employee.id = :e",
                        StaffProSkill.class)
                .setParameter("t", tenantId).setParameter("e", e.getId()).getResultStream().findFirst().orElse(null);
        if (p != null) return p;
        p = StaffProSkill.builder().tenant(em.getReference(Tenant.class, tenantId)).employee(e).build();
        em.persist(p);
        return p;
    }

    static List<String> docMang(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> v = JSON.readValue(json, MANG);
            return v == null ? List.of() : v.stream().filter(Objects::nonNull).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    private StaffProSkill tim(Long tenantId, Long employeeId) {
        return em.createQuery("select p from StaffProSkill p where p.tenant.id = :t and p.employee.id = :e",
                        StaffProSkill.class)
                .setParameter("t", tenantId).setParameter("e", employeeId).getResultStream().findFirst().orElse(null);
    }

    private NhanSuViews.ProSkill view(NhanVienService.Ctx c, NhanVienService.HoSo h, StaffProSkill p) {
        return new NhanSuViews.ProSkill(NhanVienService.rutGon(h), p.getPhotoUrl(), docMang(p.getCoachTypes()),
                docMang(p.getSpecialties()), certs(p), bio(p), p.getRank(),
                LeadFlow.iso(p.getUpdatedAt()), suaDuoc(c, h), xepHangDuoc(c, h));
    }

    private List<NhanSuViews.BangCap> certs(StaffProSkill p) {
        try {
            List<NhanSuViews.BangCap> v = objectMapper.readValue(p.getCerts() == null ? "[]" : p.getCerts(),
                    new TypeReference<List<NhanSuViews.BangCap>>() {});
            return v == null ? List.of() : v;
        } catch (Exception e) {
            return List.of();
        }
    }

    private NhanSuViews.GioiThieu bio(StaffProSkill p) {
        try {
            return p.getBio() == null || "{}".equals(p.getBio().replace(" ", "")) ? null
                    : objectMapper.readValue(p.getBio(), NhanSuViews.GioiThieu.class);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Pay-free coach card for the PT booking screen (S-26, GĐ-16: internal staff and booking only). The caller
     * checks who may see the coach; this only reads. Coach without a profile → name and code, hasProfile false.
     */
    @Transactional(readOnly = true)
    public LichPtViews.CoachCard coachCard(long tenantId, long employeeId) {
        Employee e = em.createQuery("select e from Employee e where e.id = :id and e.tenant.id = :t", Employee.class)
                .setParameter("id", employeeId).setParameter("t", tenantId)
                .getResultStream().findFirst().orElseThrow(() -> ProblemException.notFound("Không tìm thấy HLV."));
        StaffProSkill p = tim(tenantId, employeeId);
        if (p == null) {
            return new LichPtViews.CoachCard(String.valueOf(e.getId()), e.getEmployeeCode(), e.getFullName(),
                    e.getDisplayName(), null, null, null, List.of(), List.of(), List.of(), null, List.of(), null,
                    null, List.of(), false);
        }
        Map<String, String> typeNames = caiDat.doc(tenantId, false).loaiHlv().stream()
                .collect(Collectors.toMap(NhanSuViews.LoaiHlv::ma, NhanSuViews.LoaiHlv::ten, (a, b) -> a));
        NhanSuViews.GioiThieu g = bio(p);
        List<LichPtViews.CoachCertificate> certs = certs(p).stream()
                .filter(b -> b.ten() != null)
                .map(b -> new LichPtViews.CoachCertificate(b.ten(), b.toChuc(), b.nam())).toList();
        List<LichPtViews.CoachExperience> exp = g == null || g.experience() == null ? List.of()
                : g.experience().stream().filter(Objects::nonNull)
                .map(x -> new LichPtViews.CoachExperience(x.place(), x.role(), x.fromYear(), x.toYear())).toList();
        return new LichPtViews.CoachCard(String.valueOf(e.getId()), e.getEmployeeCode(), e.getFullName(),
                e.getDisplayName(), p.getPhotoUrl(), g == null ? null : g.chucDanh(), p.getRank(),
                docMang(p.getCoachTypes()).stream().map(t -> typeNames.getOrDefault(t, t)).toList(),
                docMang(p.getSpecialties()), certs, g == null ? null : g.namKinhNghiem(), exp,
                g == null ? null : g.trietLy(), g == null ? null : g.ngonNgu(),
                g == null || g.thanhTich() == null ? List.of() : g.thanhTich(), true);
    }

    static boolean suaDuoc(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        return h.laChinhMinh(c) || xepHangDuoc(c, h);
    }

    static boolean xepHangDuoc(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        return NhanVienService.capTren(c, h) && c.rank() >= NhanVienService.RANK.get("manager");
    }

    private String ghi(Object v) {
        try {
            return objectMapper.writeValueAsString(v);
        } catch (Exception e) {
            throw new IllegalStateException("Không ghi được hồ sơ Pro Skill", e);
        }
    }

    private static List<String> sach(List<String> ds, int toiDa, int dai) {
        if (ds == null) return List.of();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String s : ds) {
            String v = LeadFlow.trimToNull(s);
            if (v == null) continue;
            out.add(v.length() > dai ? v.substring(0, dai) : v);
            if (out.size() >= toiDa) break;
        }
        return List.copyOf(out);
    }

    private static String cat(String s, int max) {
        String v = LeadFlow.trimToNull(s);
        return v == null ? null : v.length() > max ? v.substring(0, max) : v;
    }

    private static boolean laLink(String s) {
        return s.length() <= 1000 && (s.startsWith("https://") || s.startsWith("http://"));
    }
}
