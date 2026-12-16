package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.nhanvien.NhanVienViews;
import vn.vfl.crm.entity.hr.Department;
import vn.vfl.crm.entity.platform.AppRole;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.EmployeeJobRole;
import vn.vfl.crm.entity.platform.JobRole;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.platform.UserBranchRole;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.tenant.TenantUserRole;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.auth.UserProfileService;
import vn.vfl.crm.service.crm.lead.LeadFlow;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * API màn Nhân viên (thế hệ 2, {@code /api/v1/nhan-vien}) — hợp đồng ở
 * {@code CRM-VFL/src/features/nhan-vien/api.ts}, luật phân quyền bám bộ giả lập
 * {@code tools/mock-dotnet.mjs} (frontend chỉ ẩn nút, chặn thật ở đây).
 *
 * <h3>Phân quyền 3 chiều</h3>
 * <ol>
 *   <li>Cấp bậc: chỉ thao tác được người có chức vụ THẤP HƠN HẲN mình, chỉ gán được chức vụ
 *       thấp hơn hẳn mình, không tự đổi chức vụ của chính mình.</li>
 *   <li>Phạm vi CLB: chỉ thấy/sửa người thuộc CLB mình phụ trách (Giám đốc trở lên: mọi CLB).</li>
 *   <li>Cờ toàn hệ thống: chỉ Giám đốc trở lên gán được.</li>
 * </ol>
 *
 * <h3>Lưu trữ</h3>
 * <ul>
 *   <li>Chức vụ = một app_role cho tài khoản (tenant_user_roles) và cùng role đó ở từng CLB
 *       (user_branch_roles). CLB = CLB chính + CLB của các vị trí đang giữ; cờ toàn hệ thống
 *       = mọi CLB đang hoạt động. Mỗi lần đổi chức vụ / CLB chính / vị trí thì dựng lại.</li>
 *   <li>Vị trí = employee_job_roles còn hiệu lực. Bỏ vị trí = đóng hiệu lực (valid_to = hôm qua),
 *       giữ lịch sử; vị trí thêm và bỏ trong cùng ngày thì xoá hẳn.</li>
 *   <li>Thêm nhân viên tạo luôn tài khoản đăng nhập = email, CHƯA có mật khẩu (chưa đăng nhập
 *       được cho tới khi đặt mật khẩu), chức vụ mặc định Cộng tác viên.</li>
 *   <li>Đã nghỉ việc: ghi ngày nghỉ và khoá tài khoản; đi làm lại thì mở khoá.</li>
 * </ul>
 */
@Service
public class NhanVienService {

    /* SRS Nhân sự v1.1 (UC-NS-25, S-03): kiểm mã quyền, không kiểm tên vai trò. V68 cấp HR_VIEW / HR_MANAGE cho
       đúng các vai trò trước đây đi qua cổng này (ADMIN, DIRECTOR, MANAGER, LEADER và người giữ mã cũ). */
    static final String READ = "hasAuthority('HR_VIEW')";
    /* STAFF_MANAGE (SRS v1.0) vẫn được nhận: vai trò giữ mã cũ EMPLOYEE_MANAGE / HR_MANAGE được MaQuyenSrs suy ra nó. */
    static final String WRITE = "hasAuthority('HR_MANAGE') or hasAuthority('STAFF_MANAGE')";
    /** Employee list / profile / leave approval: HR_VIEW (club scope) or a direct manager (own direct reports only). */
    static final String READ_OR_TEAM = "hasAuthority('HR_VIEW') or hasAuthority('HR_TEAM_VIEW')";

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    /** Vai trò FE → app_roles.code. */
    static final Map<String, String> FE_TO_DB = Map.ofEntries(
            Map.entry("ctv", "CTV"), Map.entry("staff", "STAFF"), Map.entry("coach", "COACH"),
            Map.entry("sale", "SALE"), Map.entry("reception", "RECEPTION"), Map.entry("cashier", "CASHIER"),
            Map.entry("marketing", "MARKETING"), Map.entry("leader", "LEADER"),
            Map.entry("pt_manager", "PT_MANAGER"), Map.entry("accountant", "ACCOUNTANT"),
            Map.entry("chief_accountant", "CHIEF_ACCOUNTANT"), Map.entry("manager", "MANAGER"),
            Map.entry("director", "DIRECTOR"), Map.entry("ceo", "ADMIN"));

    /** Khớp ROLE_RANK của lib/auth/permissions.ts. 6 vai trò SRS v1.0 thêm ngày 13/10/2026. */
    static final Map<String, Integer> RANK = Map.ofEntries(
            Map.entry("ctv", 10), Map.entry("staff", 20), Map.entry("coach", 20),
            Map.entry("sale", 20), Map.entry("reception", 20), Map.entry("cashier", 20),
            Map.entry("marketing", 25), Map.entry("leader", 30), Map.entry("pt_manager", 32),
            Map.entry("accountant", 35), Map.entry("chief_accountant", 38), Map.entry("manager", 40),
            Map.entry("director", 60), Map.entry("ceo", 100));

    private static final Map<String, String> TRANG_THAI_FE = Map.of(
            "active", "dang-lam", "on_leave", "nghi-phep", "terminated", "da-nghi");
    private static final Map<String, String> TRANG_THAI_DB = Map.of(
            "dang-lam", "active", "nghi-phep", "on_leave", "da-nghi", "terminated");
    private static final Set<String> GIOI_TINH = Set.of("nam", "nu", "khac");

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern MA_NV = Pattern.compile("^NV(\\d+)$");

    @PersistenceContext
    private EntityManager em;

    private final AuditService audit;
    private final PiiCipher pii;

    public NhanVienService(AuditService audit, PiiCipher pii) {
        this.audit = audit;
        this.pii = pii;
    }

    /* ════════════════════════ Ngữ cảnh ════════════════════════ */

    /**
     * Người đang thao tác. scope null = mọi CLB. {@code quyen} = mã quyền phẳng trong phiên (như hasAuthority).
     * {@link #rank()} chỉ còn dùng cho chiều "cao hơn hẳn người bị thao tác" (chống leo thang); ngưỡng tuyệt đối
     * (xem lương, CCCD, duyệt phiếu, cài đặt) đi theo mã quyền.
     */
    record Ctx(Long tenantId, Long userId, String role, Set<Long> scope, Set<String> quyen, Set<Long> team) {
        /**
         * Who this caller may see: club scope, and for a direct manager without HR_VIEW ({@code team} not null)
         * only their direct reports and themselves.
         */
        boolean sees(HoSo h, Long loc) {
            return h.trongPhamVi(scope, loc) && (team == null || team.contains(h.e().getId()));
        }

        int rank() {
            return RANK.getOrDefault(role, 0);
        }

        boolean co(String maQuyen) {
            return quyen.contains(maQuyen);
        }

        boolean canSeeBranch(Long branchId) {
            return scope == null || scope.contains(branchId);
        }
    }

    Ctx ctx() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        boolean all = UserProfileService.isAllLocations(p.getRoles());
        Set<String> quyen = new HashSet<>();
        p.getAuthorities().forEach(a -> quyen.add(a.getAuthority()));
        return new Ctx(p.getActiveTenantId(), p.getUserId(), UserProfileService.feRole(p.getRoles()),
                all ? null : Set.copyOf(p.getBranchRoles().keySet()), Set.copyOf(quyen),
                /* Team scope only for a direct manager without HR_VIEW; everyone else keeps the club scope. */
                quyen.contains(MaQuyenSrs.HR_TEAM_VIEW) && !quyen.contains(MaQuyenSrs.HR_VIEW)
                        ? team(p.getActiveTenantId(), p.getUserId()) : null);
    }

    /** The caller's own employee id plus the employees whose active primary position they directly manage. */
    private Set<Long> team(Long tenantId, Long userId) {
        Set<Long> ids = new HashSet<>();
        for (Object o : em.createNativeQuery("""
                        select u.employee_id from users u where u.tenant_id = :t and u.id = :u and u.employee_id is not null
                        union
                        select j.employee_id from users u
                          join employee_job_roles j on j.tenant_id = u.tenant_id and j.manager_employee_id = u.employee_id
                         where u.tenant_id = :t and u.id = :u and j.is_primary and j.valid_to is null""")
                .setParameter("t", tenantId).setParameter("u", userId).getResultList()) {
            ids.add(((Number) o).longValue());
        }
        return Set.copyOf(ids);
    }

    /** Một nhân viên kèm tài khoản, chức vụ, CLB của chức vụ và các vị trí đang giữ. */
    record HoSo(Employee e, User u, Set<String> roleCodes, Set<Long> roleBranches,
                List<EmployeeJobRole> viTri, boolean allLocations) {

        String vaiTro() {
            return UserProfileService.feRole(roleCodes);
        }

        int rank() {
            return RANK.getOrDefault(vaiTro(), 0);
        }

        boolean laChinhMinh(Ctx c) {
            return u != null && u.getId().equals(c.userId());
        }

        boolean trongPhamVi(Set<Long> scope, Long loc) {
            Set<Long> cua = new HashSet<>(roleBranches);
            cua.add(e.getHomeBranch().getId());
            viTri.forEach(j -> cua.add(j.getBranch().getId()));
            if (loc != null && !allLocations && !cua.contains(loc)) return false;
            return scope == null || allLocations || cua.stream().anyMatch(scope::contains);
        }
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ_OR_TEAM)
    public NhanVienViews.Paged<NhanVienViews.NhanVien> list(int page, int pageSize, String search, String vaiTro,
                                                            String trangThai, String locationId, String boPhanId) {
        Ctx c = ctx();
        int p = Math.max(1, page);
        int size = Math.min(Math.max(1, pageSize), 200);
        Long loc = LeadFlow.trimToNull(locationId) == null ? null : LeadFlow.parseIdOrNull(locationId);
        if (LeadFlow.trimToNull(locationId) != null && loc == null) {
            return new NhanVienViews.Paged<>(List.of(), p, size, 0, 1);
        }
        String q = LeadFlow.trimToNull(search) == null ? null : LeadFlow.boDau(search);
        String qSo = search == null ? "" : search.replaceAll("\\D", "");
        String vt = LeadFlow.trimToNull(vaiTro);
        String tt = LeadFlow.trimToNull(trangThai);
        String bp = LeadFlow.trimToNull(boPhanId);

        List<Employee> all = em.createQuery("select e from Employee e join fetch e.homeBranch "
                        + "left join fetch e.department where e.tenant.id = :t order by e.employeeCode, e.id", Employee.class)
                .setParameter("t", c.tenantId()).getResultList();
        List<HoSo> ds = hoSo(c.tenantId(), all).stream()
                .filter(h -> c.sees(h, loc))
                .filter(h -> vt == null || vt.equals(h.vaiTro()))
                .filter(h -> tt == null || tt.equals(trangThaiFe(h.e().getEmploymentStatus())))
                .filter(h -> q == null || khopTim(h, q, qSo))
                .filter(h -> bp == null || ("none".equals(bp) ? h.e().getDepartment() == null
                        : h.e().getDepartment() != null && bp.equals(String.valueOf(h.e().getDepartment().getId()))))
                .toList();

        int total = ds.size();
        int from = Math.min(total, (p - 1) * size);
        List<NhanVienViews.NhanVien> items = ds.subList(from, Math.min(total, from + size)).stream()
                .map(h -> view(c, h)).toList();
        return new NhanVienViews.Paged<>(items, p, size, total, Math.max(1, (total + size - 1) / size));
    }

    @Transactional(readOnly = true)
    @PreAuthorize(READ_OR_TEAM)
    public NhanVienViews.NhanVien detail(String id) {
        Ctx c = ctx();
        return view(c, tai(c, id));
    }

    @Transactional(readOnly = true)
    @PreAuthorize(READ_OR_TEAM)
    public NhanVienViews.DanhMuc danhMuc() {
        Ctx c = ctx();
        List<NhanVienViews.LuaChon> viTri = em.createQuery(
                        "select j from JobRole j where j.tenant.id = :t order by j.id", JobRole.class)
                .setParameter("t", c.tenantId()).getResultList().stream()
                .map(j -> new NhanVienViews.LuaChon(String.valueOf(j.getId()), j.getCode(), j.getName()))
                .toList();
        return new NhanVienViews.DanhMuc(viTri, boPhan(c.tenantId()));
    }

    private List<NhanVienViews.BoPhan> boPhan(Long tenantId) {
        Map<Long, Long> dem = new HashMap<>();
        for (Object[] r : em.createQuery("select e.department.id, count(e) from Employee e where e.tenant.id = :t "
                        + "and e.department is not null and e.employmentStatus <> 'terminated' group by e.department.id",
                        Object[].class)
                .setParameter("t", tenantId).getResultList()) {
            dem.put((Long) r[0], (Long) r[1]);
        }
        return em.createQuery("select d from Department d left join fetch d.branch where d.tenant.id = :t "
                        + "order by d.isActive desc, d.name", Department.class)
                .setParameter("t", tenantId).getResultList().stream()
                .map(d -> new NhanVienViews.BoPhan(String.valueOf(d.getId()), d.getName(),
                        d.getBranch() == null ? null : String.valueOf(d.getBranch().getId()),
                        d.getBranch() == null ? null : d.getBranch().getName(),
                        Boolean.TRUE.equals(d.getIsActive()), dem.getOrDefault(d.getId(), 0L)))
                .toList();
    }

    /** Thêm bộ phận. Toàn công ty: Giám đốc trở lên; theo CLB: Quản lý CLB trở lên, trong phạm vi. */
    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.DanhMuc taoBoPhan(NhanVienViews.BoPhanInput in) {
        Ctx c = ctx();
        String ten = in == null ? null : LeadFlow.trimToNull(in.ten());
        if (ten == null || ten.length() > 100) throw ProblemException.field(400, "Tên bộ phận chưa hợp lệ.", "ten", "Nhập tên (tối đa 100 ký tự).");
        Branch b = LeadFlow.trimToNull(in.locationId()) == null ? null : branch(c, in.locationId(), "locationId");
        quyenBoPhan(c, b);
        var qTrung = em.createQuery("select count(d) from Department d where d.tenant.id = :t and lower(d.name) = :n "
                        + (b == null ? "and d.branch is null" : "and d.branch.id = :b"), Long.class)
                .setParameter("t", c.tenantId()).setParameter("n", ten.toLowerCase());
        if (b != null) qTrung.setParameter("b", b.getId());
        long trung = qTrung.getSingleResult();
        if (trung > 0) throw ProblemException.field(409, "Bộ phận đã có.", "ten", "Tên này đã có trong cùng phạm vi.");
        Department d = Department.builder().tenant(em.getReference(Tenant.class, c.tenantId()))
                .name(ten).branch(b).isActive(true).build();
        em.persist(d);
        em.flush();
        audit.log("Department", d.getId(), "CREATE", null, in, b == null ? null : b.getId());
        return danhMuc();
    }

    /** Đổi tên / bật tắt bộ phận. Tắt không gỡ bộ phận khỏi người đang thuộc — chỉ ẩn khỏi ô chọn. */
    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.DanhMuc suaBoPhan(String id, NhanVienViews.BoPhanInput in) {
        Ctx c = ctx();
        Long did = LeadFlow.parseIdOrNull(id);
        Department d = did == null ? null : em.find(Department.class, did);
        if (d == null || !d.getTenant().getId().equals(c.tenantId())) throw ProblemException.notFound("Không tìm thấy bộ phận.");
        quyenBoPhan(c, d.getBranch());
        if (in != null && LeadFlow.trimToNull(in.ten()) != null) {
            String ten = in.ten().trim();
            if (ten.length() > 100) throw ProblemException.field(400, "Tên bộ phận chưa hợp lệ.", "ten", "Tối đa 100 ký tự.");
            d.setName(ten);
        }
        if (in != null && in.dangDung() != null) d.setIsActive(in.dangDung());
        em.flush();
        audit.log("Department", d.getId(), "UPDATE", null, in, d.getBranch() == null ? null : d.getBranch().getId());
        return danhMuc();
    }

    private static void quyenBoPhan(Ctx c, Branch b) {
        if (b == null && c.rank() < RANK.get("director")) {
            throw new ProblemException(403, "Bộ phận toàn công ty chỉ Giám đốc / CEO tạo hoặc sửa được.");
        }
        if (c.rank() < RANK.get("manager")) {
            throw new ProblemException(403, "Chỉ Quản lý CLB trở lên quản lý được bộ phận.");
        }
    }

    /* ════════════════════════ Thao tác hàng loạt ════════════════════════ */

    /**
     * Chuyển CLB / ngừng làm việc / kích hoạt lại nhiều người một lần. Người nằm ngoài quyền
     * (ngang / cao cấp hơn, chính mình, ngoài phạm vi) được bỏ qua kèm lý do — không làm hỏng
     * cả lô. Ngừng làm việc giữ nguyên lịch sử công và lương.
     */
    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.KetQuaHangLoat hangLoat(NhanVienViews.HangLoat in) {
        Ctx c = ctx();
        String hd = in == null ? null : LeadFlow.trimToNull(in.hanhDong());
        if (hd == null || !Set.of("chuyen-clb", "ngung", "kich-hoat").contains(hd)) {
            throw ProblemException.field(400, "Thao tác lạ.", "hanhDong", "Giá trị lạ.");
        }
        if (in.ids() == null || in.ids().isEmpty()) throw ProblemException.badRequest("Chưa chọn nhân viên nào.");
        if (in.ids().size() > 500) throw ProblemException.badRequest("Tối đa 500 người mỗi lần.");
        Branch dich = "chuyen-clb".equals(hd) ? branch(c, in.locationId(), "locationId") : null;

        int ok = 0;
        List<NhanVienViews.BoQua> boQua = new ArrayList<>();
        for (String id : new LinkedHashSet<>(in.ids())) {
            HoSo h;
            try {
                h = tai(c, id);
            } catch (ProblemException ex) {
                boQua.add(new NhanVienViews.BoQua(id, null, "Không tìm thấy hoặc ngoài phạm vi của bạn."));
                continue;
            }
            if (h.laChinhMinh(c)) {
                boQua.add(new NhanVienViews.BoQua(id, h.e().getFullName(), "Không tự thao tác trên hồ sơ của mình."));
                continue;
            }
            if (c.rank() <= h.rank()) {
                boQua.add(new NhanVienViews.BoQua(id, h.e().getFullName(), "Ngang hoặc cao cấp hơn bạn."));
                continue;
            }
            switch (hd) {
                case "chuyen-clb" -> {
                    if (h.e().getHomeBranch().getId().equals(dich.getId())) {
                        ok++;
                        continue;
                    }
                    h.e().setHomeBranch(dich);
                    em.flush();
                    HoSo moi = tai(c, id);
                    datChucVu(c.tenantId(), moi, moi.vaiTro(), moi.allLocations());
                    audit.log("Employee", h.e().getId(), "MOVE_BRANCH", null, Map.of("locationId", dich.getId()), dich.getId());
                }
                case "ngung" -> {
                    h.e().setEmploymentStatus("terminated");
                    if (h.e().getEndDate() == null) h.e().setEndDate(LocalDate.now(VN));
                    if (h.u() != null) h.u().setIsActive(false);
                    audit.log("Employee", h.e().getId(), "CHANGE_STATUS", null, Map.of("trangThai", "terminated"),
                            h.e().getHomeBranch().getId());
                }
                default -> {
                    h.e().setEmploymentStatus("active");
                    h.e().setEndDate(null);
                    if (h.u() != null) h.u().setIsActive(true);
                    audit.log("Employee", h.e().getId(), "CHANGE_STATUS", null, Map.of("trangThai", "active"),
                            h.e().getHomeBranch().getId());
                }
            }
            ok++;
        }
        em.flush();
        return new NhanVienViews.KetQuaHangLoat(ok, boQua);
    }

    /** Số CCCD đầy đủ — chỉ chính mình hoặc Quản lý CLB trở lên, cấp cao hơn hẳn. Có ghi nhật ký. */
    @Transactional
    @PreAuthorize(READ)
    public NhanVienViews.Cccd xemCccd(String id) {
        Ctx c = ctx();
        HoSo h = tai(c, id);
        if (!xemDuocBaoMat(c, h)) throw new ProblemException(403, "Bạn không có quyền xem CCCD của người này.");
        audit.log("Employee", h.e().getId(), "VIEW_IDENTITY", null, null, h.e().getHomeBranch().getId());
        return new NhanVienViews.Cccd(pii.giaiMa(h.e().getIdentityNumberEncrypted()));
    }

    /* ════════════════════════ Dùng chung cho màn Nhân sự ════════════════════════ */

    /** Hồ sơ nhân viên của chính người đang thao tác (null khi tài khoản chưa gắn nhân viên). */
    HoSo cuaToi(Ctx c) {
        Employee e = em.createQuery("select e from User u join u.employee e join fetch e.homeBranch "
                        + "left join fetch e.department where u.id = :u and u.tenant.id = :t", Employee.class)
                .setParameter("u", c.userId()).setParameter("t", c.tenantId())
                .getResultStream().findFirst().orElse(null);
        return e == null ? null : hoSo(c.tenantId(), List.of(e)).getFirst();
    }

    /** Mọi hồ sơ trong phạm vi người xem (lọc thêm theo CLB nếu có), kể cả người đã nghỉ. */
    List<HoSo> trongPhamVi(Ctx c, String locationId) {
        Long loc = LeadFlow.trimToNull(locationId) == null ? null : LeadFlow.parseIdOrNull(locationId);
        List<Employee> all = em.createQuery("select e from Employee e join fetch e.homeBranch "
                        + "left join fetch e.department where e.tenant.id = :t order by e.employeeCode, e.id", Employee.class)
                .setParameter("t", c.tenantId()).getResultList();
        return hoSo(c.tenantId(), all).stream().filter(h -> c.sees(h, loc)).toList();
    }

    static vn.vfl.crm.dto.nhanvien.NhanSuViews.NguoiRutGon rutGon(HoSo h) {
        Employee e = h.e();
        return new vn.vfl.crm.dto.nhanvien.NhanSuViews.NguoiRutGon(String.valueOf(e.getId()), e.getEmployeeCode(),
                e.getFullName(), e.getDisplayName(), h.vaiTro(), String.valueOf(e.getHomeBranch().getId()),
                e.getHomeBranch().getName());
    }

    /** Người thao tác được làm thay / duyệt cho người này: cấp cao hơn hẳn (phạm vi đã lọc khi nạp). */
    static boolean capTren(Ctx c, HoSo h) {
        return !h.laChinhMinh(c) && c.rank() > h.rank();
    }

    /** Xem / sửa CCCD, số tài khoản: chính mình, hoặc người giữ HR_PII_VIEW với người cấp thấp hơn hẳn (BR-NS-21). */
    static boolean xemDuocBaoMat(Ctx c, HoSo h) {
        if (h.laChinhMinh(c)) return true;
        return c.co(MaQuyenSrs.HR_PII_VIEW) && c.rank() > h.rank();
    }

    /** Xem lương, thu nhập: chính mình, hoặc người giữ PAYROLL_VIEW với người cấp thấp hơn hẳn (BR-NS-20). */
    static boolean xemDuocLuong(Ctx c, HoSo h) {
        if (h.laChinhMinh(c)) return true;
        return c.co(MaQuyenSrs.PAYROLL_VIEW) && c.rank() > h.rank();
    }

    /* ════════════════════════ Ghi ════════════════════════ */

    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.NhanVien create(NhanVienViews.NhanVienInput in) {
        Ctx c = ctx();
        if (c.rank() < RANK.get("manager")) {
            throw new ProblemException(403, "Chỉ Quản lý CLB trở lên mới thêm được nhân viên.");
        }
        HoSoHopLe v = kiemHoSo(c, in, null);

        Tenant tenant = em.getReference(Tenant.class, c.tenantId());
        Employee e = Employee.builder()
                .tenant(tenant)
                .employeeCode(maMoi(c.tenantId()))
                .homeBranch(v.branch())
                .employmentStatus("active")
                .build();
        ganHoSo(e, v);
        ganCccd(e, v.cccd());
        em.persist(e);

        User u = User.builder()
                .tenant(tenant)
                .employee(e)
                .login(v.email())
                .isActive(true)
                .build();
        em.persist(u);
        em.flush();

        HoSo h = hoSo(c.tenantId(), List.of(e)).getFirst();
        datChucVu(c.tenantId(), h, "ctv", false);
        audit.log("Employee", e.getId(), "CREATE", null, in, v.branch().getId());
        return view(c, tai(c, String.valueOf(e.getId())));
    }

    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.NhanVien update(String id, NhanVienViews.NhanVienInput in) {
        Ctx c = ctx();
        HoSo h = tai(c, id);
        caoHon(c, h, "Không sửa được hồ sơ người ngang hoặc cao cấp hơn mình.");
        HoSoHopLe v = kiemHoSo(c, in, h);
        if (v.cccd() != null && !xemDuocBaoMat(c, h)) {
            throw new ProblemException(403, "Bạn không có quyền sửa CCCD của người này.",
                    Map.of("cccd", List.of("Không đủ thẩm quyền.")));
        }
        Long cuClb = h.e().getHomeBranch().getId();
        String cuEmail = h.e().getEmail();

        ganHoSo(h.e(), v);
        ganCccd(h.e(), v.cccd());
        h.e().setHomeBranch(v.branch());
        /* Tài khoản đăng nhập bằng email: đổi email thì đổi luôn tên đăng nhập nếu đang trùng. */
        if (h.u() != null && cuEmail != null && cuEmail.equalsIgnoreCase(h.u().getLogin())) {
            h.u().setLogin(v.email());
        }
        em.flush();
        if (!cuClb.equals(v.branch().getId())) {
            HoSo moi = tai(c, id);
            datChucVu(c.tenantId(), moi, moi.vaiTro(), moi.allLocations());
        }
        audit.log("Employee", h.e().getId(), "UPDATE", null, in, v.branch().getId());
        return view(c, tai(c, id));
    }

    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.NhanVien doiVaiTro(String id, NhanVienViews.DoiVaiTro in) {
        Ctx c = ctx();
        HoSo h = tai(c, id);
        if (h.u() != null && h.u().getId().equals(c.userId())) {
            throw new ProblemException(403, "Không tự đổi vai trò của chính mình.");
        }
        caoHon(c, h, "Không đổi được vai trò người ngang hoặc cao cấp hơn mình.");
        String vaiTro = in == null ? null : LeadFlow.trimToNull(in.vaiTro());
        if (vaiTro == null || !RANK.containsKey(vaiTro)) {
            throw ProblemException.field(400, "Vai trò lạ.", "vaiTro", "Giá trị lạ.");
        }
        if (c.rank() <= RANK.get(vaiTro)) {
            throw new ProblemException(403, "Không gán được vai trò ngang hoặc cao hơn mình.",
                    Map.of("vaiTro", List.of("Vượt quá cấp bậc của bạn.")));
        }
        /* V53 — ngoại lệ phạm vi CLB của người này. phamViClb (theo-vai-tro | moi-clb | clb-gan) là đường mới;
           client cũ chỉ gửi allLocations → khác hiện trạng thì thành ngoại lệ, giống thì giữ nguyên. */
        Boolean ngoaiLeCu = h.e().getAllBranchesOverride();
        Boolean ngoaiLe = ngoaiLeCu;
        String pv = in.phamViClb() == null ? null : in.phamViClb().trim();
        if (pv != null && !pv.isEmpty()) {
            ngoaiLe = switch (pv) {
                case "theo-vai-tro" -> null;
                case "moi-clb" -> Boolean.TRUE;
                case "clb-gan" -> Boolean.FALSE;
                default -> throw ProblemException.field(400, "Phạm vi CLB lạ.", "phamViClb", "Giá trị lạ.");
            };
        } else if (in.allLocations() != null && in.allLocations() != h.allLocations()) {
            ngoaiLe = in.allLocations();
        }
        if (!java.util.Objects.equals(ngoaiLe, ngoaiLeCu) && c.rank() < RANK.get("director")) {
            throw new ProblemException(403, "Chỉ Giám đốc / Tổng giám đốc đổi được phạm vi CLB của nhân viên.",
                    Map.of("phamViClb", List.of("Vượt quá cấp bậc của bạn.")));
        }
        h.e().setAllBranchesOverride(ngoaiLe);
        boolean all = Boolean.TRUE.equals(ngoaiLe);

        HoSo coTaiKhoan = h;
        if (h.u() == null) {
            String email = h.e().getEmail() == null ? null : h.e().getEmail().toLowerCase();
            if (email == null) {
                throw ProblemException.field(400, "Nhân viên chưa có email để tạo tài khoản.", "email",
                        "Nhập email trước khi gán vai trò.");
            }
            kiemEmailTrung(c.tenantId(), email, h.e().getId(), null);
            em.persist(User.builder().tenant(em.getReference(Tenant.class, c.tenantId()))
                    .employee(h.e()).login(email).isActive(!"terminated".equals(h.e().getEmploymentStatus()))
                    .build());
            em.flush();
            coTaiKhoan = tai(c, id);
        }
        String truoc = h.vaiTro() + (h.allLocations() ? " (toàn hệ thống)" : "");
        datChucVu(c.tenantId(), coTaiKhoan, vaiTro, all);
        audit.log("Employee", h.e().getId(), "CHANGE_ROLE",
                Map.of("vaiTro", truoc, "phamViClb", phamVi(ngoaiLeCu)),
                Map.of("vaiTro", vaiTro, "phamViClb", phamVi(ngoaiLe)), h.e().getHomeBranch().getId());
        return view(c, tai(c, id));
    }

    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.NhanVien doiTrangThai(String id, NhanVienViews.DoiTrangThai in) {
        Ctx c = ctx();
        HoSo h = tai(c, id);
        caoHon(c, h, "Không đổi được trạng thái người ngang hoặc cao cấp hơn mình.");
        String tt = in == null ? null : LeadFlow.trimToNull(in.trangThai());
        String db = tt == null ? null : TRANG_THAI_DB.get(tt);
        if (db == null) throw ProblemException.field(400, "Trạng thái không hợp lệ.", "trangThai", "Giá trị lạ.");

        String truoc = h.e().getEmploymentStatus();
        h.e().setEmploymentStatus(db);
        if ("terminated".equals(db)) {
            if (h.e().getEndDate() == null) h.e().setEndDate(LocalDate.now(VN));
        } else {
            h.e().setEndDate(null);
        }
        if (h.u() != null) h.u().setIsActive(!"terminated".equals(db));
        em.flush();
        audit.log("Employee", h.e().getId(), "CHANGE_STATUS", Map.of("trangThai", truoc),
                Map.of("trangThai", db), h.e().getHomeBranch().getId());
        return view(c, tai(c, id));
    }

    @Transactional
    @PreAuthorize(WRITE)
    public NhanVienViews.NhanVien doiViTri(String id, NhanVienViews.DoiViTri in) {
        Ctx c = ctx();
        HoSo h = tai(c, id);
        caoHon(c, h, "Không đổi được vị trí của người ngang hoặc cao cấp hơn mình.");
        List<NhanVienViews.ViTriInput> ds = in == null || in.viTri() == null ? List.of() : in.viTri();

        /* (jobRoleId, branchId) muốn giữ */
        Set<List<Long>> muon = new LinkedHashSet<>();
        Map<Long, JobRole> jobs = new HashMap<>();
        Map<Long, Branch> branches = new HashMap<>();
        for (int i = 0; i < ds.size(); i++) {
            NhanVienViews.ViTriInput v = ds.get(i);
            Long jid = LeadFlow.parseIdOrNull(v == null ? null : v.viTriId());
            JobRole j = jid == null ? null : em.find(JobRole.class, jid);
            if (j == null || !j.getTenant().getId().equals(c.tenantId())) {
                throw ProblemException.field(400, "Vị trí không hợp lệ.", "viTri." + i + ".viTriId", "Chọn vị trí.");
            }
            Branch b = branch(c, v.locationId(), "viTri." + i + ".locationId");
            jobs.put(j.getId(), j);
            branches.put(b.getId(), b);
            muon.add(List.of(j.getId(), b.getId()));
        }

        LocalDate homNay = LocalDate.now(VN);
        Set<List<Long>> dangCo = new HashSet<>();
        for (EmployeeJobRole ejr : h.viTri()) {
            List<Long> khoa = List.of(ejr.getJobRole().getId(), ejr.getBranch().getId());
            if (muon.contains(khoa) && dangCo.add(khoa)) continue;
            /* bỏ vị trí (hoặc bản trùng): cùng ngày thì xoá, không thì đóng hiệu lực từ hôm qua */
            if (!ejr.getValidFrom().isBefore(homNay)) em.remove(ejr);
            else ejr.setValidTo(homNay.minusDays(1));
        }
        em.flush();
        Tenant tenant = em.getReference(Tenant.class, c.tenantId());
        for (List<Long> khoa : muon) {
            if (dangCo.contains(khoa)) continue;
            EmployeeJobRole cu = em.createQuery("select j from EmployeeJobRole j where j.tenant.id = :t "
                            + "and j.employee.id = :e and j.jobRole.id = :jr and j.branch.id = :b and j.validFrom = :d",
                            EmployeeJobRole.class)
                    .setParameter("t", c.tenantId()).setParameter("e", h.e().getId())
                    .setParameter("jr", khoa.get(0)).setParameter("b", khoa.get(1)).setParameter("d", homNay)
                    .getResultStream().findFirst().orElse(null);
            if (cu != null) {
                cu.setValidTo(null);
            } else {
                em.persist(EmployeeJobRole.builder().tenant(tenant).employee(h.e())
                        .jobRole(jobs.get(khoa.get(0))).branch(branches.get(khoa.get(1)))
                        .validFrom(homNay).build());
            }
        }
        em.flush();
        HoSo moi = tai(c, id);
        if (moi.u() != null) datChucVu(c.tenantId(), moi, moi.vaiTro(), moi.allLocations());
        audit.log("Employee", h.e().getId(), "CHANGE_POSITION", null, in, h.e().getHomeBranch().getId());
        return view(c, tai(c, id));
    }

    /* ════════════════════════ Chức vụ & CLB ════════════════════════ */

    /**
     * Dựng lại chức vụ của tài khoản: tenant_user_roles = đúng một role; user_branch_roles =
     * role đó tại CLB chính + CLB của vị trí đang giữ (toàn hệ thống: mọi CLB đang hoạt động).
     */
    void datChucVu(Long tenantId, HoSo h, String vaiTro, boolean allLocations) {
        if (h.u() == null) return;
        String code = FE_TO_DB.get(vaiTro);
        AppRole role = em.createQuery("select r from AppRole r where r.tenant.id = :t and r.code = :c", AppRole.class)
                .setParameter("t", tenantId).setParameter("c", code)
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.field(400, "Hệ thống chưa khai vai trò " + code + ".",
                        "vaiTro", "Vai trò chưa có trong hệ thống."));
        Tenant tenant = em.getReference(Tenant.class, tenantId);

        em.createQuery("delete from TenantUserRole r where r.user.id = :u").setParameter("u", h.u().getId())
                .executeUpdate();
        em.createQuery("delete from UserBranchRole r where r.user.id = :u").setParameter("u", h.u().getId())
                .executeUpdate();
        em.persist(TenantUserRole.builder().tenant(tenant).user(h.u()).role(role).build());

        Set<Long> clb = new LinkedHashSet<>();
        /* V53: "mọi CLB" của vai trò thường không cấp thành dòng user_branch_roles nữa — cờ của vai trò /
           ngoại lệ của nhân viên mở rộng phạm vi lúc đăng nhập, để tắt cờ là thu hồi được. Vai trò điều hành
           (ADMIN / DIRECTOR) vẫn cấp ở mọi CLB như trước. */
        if (allLocations && UserProfileService.ALL_LOCATION_ROLES.contains(code)) {
            clb.addAll(activeBranchIds(tenantId));
        }
        clb.add(h.e().getHomeBranch().getId());
        h.viTri().forEach(j -> clb.add(j.getBranch().getId()));
        for (Long b : clb) {
            em.persist(UserBranchRole.builder().tenant(tenant).user(h.u())
                    .branch(em.getReference(Branch.class, b)).role(role).build());
        }
        em.flush();
    }

    /* ════════════════════════ Nạp hồ sơ ════════════════════════ */

    /** Nhân viên trong tenant và trong phạm vi người xem, không thì 404. */
    HoSo tai(Ctx c, String id) {
        Long eid = LeadFlow.parseIdOrNull(id);
        Employee e = eid == null ? null : em.createQuery("select e from Employee e join fetch e.homeBranch "
                        + "left join fetch e.department where e.id = :id and e.tenant.id = :t", Employee.class)
                .setParameter("id", eid).setParameter("t", c.tenantId())
                .getResultStream().findFirst().orElse(null);
        if (e == null) throw ProblemException.notFound("Không tìm thấy nhân viên.");
        HoSo h = hoSo(c.tenantId(), List.of(e)).getFirst();
        if (!c.sees(h, null)) throw ProblemException.notFound("Không tìm thấy nhân viên.");
        return h;
    }

    /** Nạp theo lô tài khoản, chức vụ, CLB của chức vụ và vị trí đang giữ. */
    List<HoSo> hoSo(Long tenantId, List<Employee> employees) {
        if (employees.isEmpty()) return List.of();
        List<Long> ids = employees.stream().map(Employee::getId).toList();

        Map<Long, User> users = new HashMap<>();
        for (User u : em.createQuery("select u from User u where u.tenant.id = :t and u.employee.id in :ids",
                User.class).setParameter("t", tenantId).setParameter("ids", ids).getResultList()) {
            users.put(u.getEmployee().getId(), u);
        }
        List<Long> uids = users.values().stream().map(User::getId).toList();
        Map<Long, Set<String>> roles = new HashMap<>();
        Map<Long, Set<Long>> roleBranches = new HashMap<>();
        if (!uids.isEmpty()) {
            for (Object[] r : em.createQuery("select tr.user.id, r.code from TenantUserRole tr join tr.role r "
                    + "where tr.user.id in :u", Object[].class).setParameter("u", uids).getResultList()) {
                roles.computeIfAbsent((Long) r[0], k -> new HashSet<>()).add((String) r[1]);
            }
            for (Object[] r : em.createQuery("select b.user.id, r.code, b.branch.id from UserBranchRole b "
                    + "join b.role r where b.user.id in :u", Object[].class).setParameter("u", uids).getResultList()) {
                roles.computeIfAbsent((Long) r[0], k -> new HashSet<>()).add((String) r[1]);
                roleBranches.computeIfAbsent((Long) r[0], k -> new HashSet<>()).add((Long) r[2]);
            }
        }
        Map<Long, List<EmployeeJobRole>> viTri = new HashMap<>();
        for (EmployeeJobRole j : em.createQuery("select j from EmployeeJobRole j join fetch j.jobRole "
                        + "join fetch j.branch where j.employee.id in :ids "
                        + "and (j.validTo is null or j.validTo >= :d) order by j.id", EmployeeJobRole.class)
                .setParameter("ids", ids).setParameter("d", LocalDate.now(VN)).getResultList()) {
            viTri.computeIfAbsent(j.getEmployee().getId(), k -> new ArrayList<>()).add(j);
        }
        Set<Long> active = activeBranchIds(tenantId);
        Set<String> vaiTroMoiClb = vaiTroMoiClb(tenantId);

        List<HoSo> out = new ArrayList<>(employees.size());
        for (Employee e : employees) {
            User u = users.get(e.getId());
            Set<String> rc = u == null ? Set.of() : roles.getOrDefault(u.getId(), Set.of());
            Set<Long> rb = u == null ? Set.of() : roleBranches.getOrDefault(u.getId(), Set.of());
            /* V53: toàn hệ thống = vai trò điều hành, hoặc ngoại lệ của người này, hoặc (không có ngoại lệ)
               vai trò bật "Làm việc ở mọi CLB" / đã được cấp ở mọi CLB từ trước. */
            Boolean ngoaiLe = e.getAllBranchesOverride();
            boolean all = UserProfileService.isAllLocations(rc) || (ngoaiLe != null ? ngoaiLe
                    : rc.stream().anyMatch(vaiTroMoiClb::contains)
                      || (!active.isEmpty() && rb.containsAll(active) && active.size() > 1));
            out.add(new HoSo(e, u, rc, rb, viTri.getOrDefault(e.getId(), List.of()), all));
        }
        return out;
    }

    /** V53 — mã vai trò đang bật "Làm việc ở mọi CLB" (màn Vai trò & quyền). */
    private Set<String> vaiTroMoiClb(Long tenantId) {
        @SuppressWarnings("unchecked")
        List<String> ds = em.createNativeQuery("select code from app_roles where tenant_id = :t and all_branches")
                .setParameter("t", tenantId).getResultList();
        return new HashSet<>(ds);
    }

    private Set<Long> activeBranchIds(Long tenantId) {
        return new HashSet<>(em.createQuery("select b.id from Branch b where b.tenant.id = :t and b.isActive = true",
                Long.class).setParameter("t", tenantId).getResultList());
    }

    /* ════════════════════════ Kiểm dữ liệu ════════════════════════ */

    record HoSoHopLe(String hoTen, String sdt, String email, Branch branch, LocalDate ngayVaoLam, String ghiChu,
                     String gioiTinh, LocalDate ngaySinh, String diaChi, String lienHeKhanCap, String sdtKhanCap,
                     String bietDanh, Department boPhan, Short ngayOff,
                     /* null = giữ nguyên, "" = xoá, còn lại = 12 số */
                     String cccd) {}

    private HoSoHopLe kiemHoSo(Ctx c, NhanVienViews.NhanVienInput in, HoSo cu) {
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu.");
        ProblemException.Errors err = new ProblemException.Errors();

        String hoTen = LeadFlow.trimToNull(in.hoTen());
        if (hoTen == null) err.add("hoTen", "Bắt buộc.");
        else if (hoTen.length() > 150) err.add("hoTen", "Tối đa 150 ký tự.");

        String sdt = LeadFlow.chuanHoaSdt(LeadFlow.trimToNull(in.soDienThoai()));
        if (sdt == null) err.add("soDienThoai", "Bắt buộc.");
        else if (!LeadFlow.sdtHopLe(sdt)) err.add("soDienThoai", "SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.");

        String email = LeadFlow.trimToNull(in.email());
        if (email == null) err.add("email", "Bắt buộc.");
        else if (!EMAIL.matcher(email).matches() || email.length() > 254) err.add("email", "Email không hợp lệ.");
        else email = email.toLowerCase();

        String gioiTinh = LeadFlow.trimToNull(in.gioiTinh());
        if (gioiTinh != null && !GIOI_TINH.contains(gioiTinh)) err.add("gioiTinh", "Giá trị lạ.");

        LocalDate ngayVaoLam = ngay(in.ngayVaoLam(), "ngayVaoLam", err);
        LocalDate ngaySinh = ngay(in.ngaySinh(), "ngaySinh", err);
        if (ngaySinh != null && ngaySinh.isAfter(LocalDate.now(VN))) err.add("ngaySinh", "Ngày sinh ở tương lai.");

        String sdtKhanCap = LeadFlow.chuanHoaSdt(LeadFlow.trimToNull(in.sdtLienHeKhanCap()));
        if (sdtKhanCap != null && !LeadFlow.sdtHopLe(sdtKhanCap)) {
            err.add("sdtLienHeKhanCap", "SĐT Việt Nam gồm 10 số, bắt đầu bằng 0; số nước ngoài chỉ gồm chữ số, có thể có dấu + ở đầu.");
        }
        String lienHe = LeadFlow.trimToNull(in.nguoiLienHeKhanCap());
        if (lienHe != null && lienHe.length() > 150) err.add("nguoiLienHeKhanCap", "Tối đa 150 ký tự.");

        String bietDanh = LeadFlow.trimToNull(in.bietDanh());
        if (bietDanh != null && bietDanh.length() > 100) err.add("bietDanh", "Tối đa 100 ký tự.");

        Short ngayOff = null;
        if (in.ngayOffMacDinh() != null) {
            if (in.ngayOffMacDinh() < 0 || in.ngayOffMacDinh() > 6) err.add("ngayOffMacDinh", "Giá trị lạ.");
            else ngayOff = in.ngayOffMacDinh().shortValue();
        }

        String cccd = null;
        if (in.cccd() != null) {
            String so = in.cccd().replaceAll("[\\s.\\-]", "");
            if (so.isEmpty()) cccd = "";
            else if (!so.matches("\\d{12}")) err.add("cccd", "CCCD gồm 12 chữ số.");
            else cccd = so;
        }

        Department boPhan = null;
        String bpId = LeadFlow.trimToNull(in.boPhanId());
        if (bpId != null) {
            Long did = LeadFlow.parseIdOrNull(bpId);
            boPhan = did == null ? null : em.find(Department.class, did);
            boolean giuCu = boPhan != null && cu != null && cu.e().getDepartment() != null
                    && cu.e().getDepartment().getId().equals(boPhan.getId());
            if (boPhan == null || !boPhan.getTenant().getId().equals(c.tenantId())
                    || (!Boolean.TRUE.equals(boPhan.getIsActive()) && !giuCu)) {
                err.add("boPhanId", "Bộ phận không hợp lệ.");
                boPhan = null;
            }
        }

        Branch branch = null;
        if (LeadFlow.trimToNull(in.locationId()) == null) {
            err.add("locationId", "Chọn CLB.");
        } else {
            try {
                branch = branch(c, in.locationId(), "locationId");
            } catch (ProblemException ex) {
                err.add("locationId", "CLB không hợp lệ hoặc ngoài phạm vi của bạn.");
            }
        }
        if (boPhan != null && boPhan.getBranch() != null && branch != null
                && !boPhan.getBranch().getId().equals(branch.getId())) {
            err.add("boPhanId", "Bộ phận thuộc CLB khác với CLB chính của nhân viên.");
        }
        err.throwIfAny("Dữ liệu chưa hợp lệ.");

        kiemEmailTrung(c.tenantId(), email, cu == null ? null : cu.e().getId(), cu == null || cu.u() == null ? null : cu.u().getId());
        return new HoSoHopLe(hoTen, sdt, email, branch,
                ngayVaoLam != null ? ngayVaoLam : cu != null ? cu.e().getHireDate() : LocalDate.now(VN),
                LeadFlow.trimToNull(in.ghiChu()), gioiTinh, ngaySinh, LeadFlow.trimToNull(in.diaChi()),
                lienHe, sdtKhanCap, bietDanh, boPhan, ngayOff, cccd);
    }

    /** Email là tài khoản đăng nhập nên phải duy nhất trong tenant (cả hồ sơ lẫn tài khoản). */
    private void kiemEmailTrung(Long tenantId, String email, Long truEmployee, Long truUser) {
        long e = em.createQuery("select count(e) from Employee e where e.tenant.id = :t and lower(e.email) = :m "
                        + "and e.id <> :x", Long.class)
                .setParameter("t", tenantId).setParameter("m", email)
                .setParameter("x", truEmployee == null ? -1L : truEmployee).getSingleResult();
        long u = em.createQuery("select count(u) from User u where u.tenant.id = :t and lower(u.login) = :m "
                        + "and u.id <> :x", Long.class)
                .setParameter("t", tenantId).setParameter("m", email)
                .setParameter("x", truUser == null ? -1L : truUser).getSingleResult();
        if (e + u > 0) throw ProblemException.field(409, "Dữ liệu chưa hợp lệ.", "email", "Email này đã có người dùng.");
    }

    private static void ganHoSo(Employee e, HoSoHopLe v) {
        e.setFullName(v.hoTen());
        e.setPhone(v.sdt());
        e.setEmail(v.email());
        e.setHireDate(v.ngayVaoLam());
        e.setNotes(v.ghiChu());
        e.setGender(v.gioiTinh());
        e.setDateOfBirth(v.ngaySinh());
        e.setAddress(v.diaChi());
        e.setEmergencyContactName(v.lienHeKhanCap());
        e.setEmergencyContactPhone(v.sdtKhanCap());
        e.setDisplayName(v.bietDanh());
        e.setDepartment(v.boPhan());
        e.setDefaultOffDow(v.ngayOff());
    }

    private void ganCccd(Employee e, String cccd) {
        if (cccd == null) return;
        e.setIdentityNumberEncrypted(cccd.isEmpty() ? null : pii.maHoa(cccd));
    }

    /** Chiều 1 — người thao tác phải cao hơn HẲN người bị thao tác. */
    static void caoHon(Ctx c, HoSo h, String msg) {
        if (c.rank() <= h.rank()) throw new ProblemException(403, msg);
    }

    /** CLB thuộc tenant và trong phạm vi người thao tác (chiều 2). */
    Branch branch(Ctx c, String id, String field) {
        Long bid = LeadFlow.parseIdOrNull(id);
        Branch b = bid == null ? null : em.find(Branch.class, bid);
        if (b == null || !b.getTenant().getId().equals(c.tenantId()) || !c.canSeeBranch(b.getId())) {
            throw ProblemException.field(400, "CLB không hợp lệ.", field, "CLB không hợp lệ hoặc ngoài phạm vi của bạn.");
        }
        return b;
    }

    /** Mã NV kế tiếp: NV + số lớn nhất hiện có + 1, 4 chữ số (NV0006). */
    private String maMoi(Long tenantId) {
        int max = 0;
        for (String code : em.createQuery("select e.employeeCode from Employee e where e.tenant.id = :t", String.class)
                .setParameter("t", tenantId).getResultList()) {
            var m = MA_NV.matcher(code == null ? "" : code);
            if (m.matches()) max = Math.max(max, Integer.parseInt(m.group(1)));
        }
        return String.format("NV%04d", max + 1);
    }

    private static LocalDate ngay(String v, String field, ProblemException.Errors err) {
        String s = LeadFlow.trimToNull(v);
        if (s == null) return null;
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (DateTimeParseException ex) {
            err.add(field, "Ngày không hợp lệ.");
            return null;
        }
    }

    /* ════════════════════════ Hiển thị ════════════════════════ */

    private static boolean khopTim(HoSo h, String q, String qSo) {
        Employee e = h.e();
        if (LeadFlow.boDau(e.getFullName()).contains(q)) return true;
        if (e.getEmployeeCode() != null && e.getEmployeeCode().toLowerCase().contains(q)) return true;
        if (e.getEmail() != null && e.getEmail().toLowerCase().contains(q)) return true;
        return qSo.length() >= 3 && e.getPhone() != null && e.getPhone().replaceAll("\\D", "").contains(qSo);
    }

    static String trangThaiFe(String db) {
        return TRANG_THAI_FE.getOrDefault(db == null ? "" : db, "da-nghi");
    }

    private NhanVienViews.NhanVien view(Ctx c, HoSo h) {
        Employee e = h.e();
        boolean baoMat = xemDuocBaoMat(c, h);
        String cccd = baoMat ? pii.giaiMa(e.getIdentityNumberEncrypted()) : null;
        List<NhanVienViews.ViTri> viTri = h.viTri().stream()
                .sorted(Comparator.comparing((EmployeeJobRole j) -> j.getBranch().getId())
                        .thenComparing(j -> j.getJobRole().getId()))
                .map(j -> new NhanVienViews.ViTri(String.valueOf(j.getId()), String.valueOf(j.getJobRole().getId()),
                        j.getJobRole().getCode(), j.getJobRole().getName(),
                        String.valueOf(j.getBranch().getId()), j.getBranch().getName(),
                        Objects.toString(j.getValidFrom(), null)))
                .toList();
        return new NhanVienViews.NhanVien(
                String.valueOf(e.getId()),
                e.getEmployeeCode(),
                e.getFullName(),
                e.getPhone() == null ? "" : e.getPhone(),
                e.getEmail() == null ? "" : e.getEmail(),
                h.vaiTro(),
                String.valueOf(e.getHomeBranch().getId()),
                e.getHomeBranch().getName(),
                h.allLocations(),
                trangThaiFe(e.getEmploymentStatus()),
                Objects.toString(e.getHireDate(), null),
                e.getNotes(),
                e.getGender(),
                Objects.toString(e.getDateOfBirth(), null),
                e.getAddress(),
                e.getEmergencyContactName(),
                e.getEmergencyContactPhone(),
                Objects.toString(e.getEndDate(), null),
                h.u() == null ? null : String.valueOf(h.u().getId()),
                viTri,
                e.getDisplayName(),
                e.getDepartment() == null ? null : String.valueOf(e.getDepartment().getId()),
                e.getDepartment() == null ? null : e.getDepartment().getName(),
                e.getDefaultOffDow() == null ? null : e.getDefaultOffDow().intValue(),
                h.u() != null,
                cccd == null || cccd.length() < 4 ? null : cccd.substring(cccd.length() - 4),
                baoMat,
                phamVi(e.getAllBranchesOverride()),
                h.u() != null && vaiTroMoiClb(c.tenantId()).contains(FE_TO_DB.get(h.vaiTro())));
    }

    /** V53 — ngoại lệ phạm vi CLB → từ vựng frontend. */
    private static String phamVi(Boolean ngoaiLe) {
        return ngoaiLe == null ? "theo-vai-tro" : ngoaiLe ? "moi-clb" : "clb-gan";
    }
}
