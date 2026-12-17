package vn.vfl.crm.service.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.admin.QuyenVaiTroViews;
import vn.vfl.crm.dto.admin.TaiKhoanViews;
import vn.vfl.crm.entity.platform.AppRole;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.platform.UserBranchRole;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.tenant.TenantUserRole;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.AppRoleRepository;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.repository.EmployeeRepository;
import vn.vfl.crm.repository.TenantUserRoleRepository;
import vn.vfl.crm.repository.UserBranchRoleRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Màn Tài khoản: cấp lối vào hệ thống, gán vai trò, khoá và đặt lại mật khẩu.
 *
 * <h2>Vì sao không dùng lại {@code /auth/register}</h2>
 *
 * {@code AuthController.register} đã tồn tại và tạo được user. Nó không được dùng làm nền cho
 * màn này vì ba lý do đo được, không phải vì phong cách:
 *
 * <ol>
 *   <li><strong>Nó nhận {@code tenantId} từ thân yêu cầu.</strong> Một ADMIN của tenant A gửi
 *       {@code tenantId} của tenant B thì tài khoản ra đời ở tenant B. Các bảng {@code users},
 *       {@code app_roles}, {@code tenant_user_roles}, {@code user_branch_roles} đều KHÔNG bật
 *       RLS (khác với bảng nghiệp vụ), nên không có lưới đỡ nào ở tầng dưới chặn lại.</li>
 *   <li><strong>Nó không kiểm {@code roleIds} thuộc tenant nào.</strong> Nó dựng thẳng
 *       {@code new AppRole(); role.setId(roleId)} rồi lưu, nên một id vai trò bất kỳ đều gán
 *       được.</li>
 *   <li><strong>Nó chạy bằng {@code hasRole('ADMIN')}.</strong> Đây đúng là kiểu suy quyền từ
 *       tên vai trò mà {@code PermissionEvaluator} nói rõ là không dùng: "ADMIN role has no
 *       bypass". Hệ quả nghiệp vụ: không tenant nào tách được "Giám đốc CLB mở tài khoản lễ
 *       tân" khỏi "ai đó tự nâng mình lên ADMIN" — hai việc chung một chữ.</li>
 * </ol>
 *
 * <p>{@code /auth/register} giữ nguyên cho các script đang gọi nó, nhưng lỗ hổng tenant chéo
 * (1) đã được vá tại chỗ — xem {@code AuthService.register}.
 *
 * <h2>Ba quyền, không phải một</h2>
 *
 * {@code ACCOUNT_VIEW} đọc, {@code ACCOUNT_MANAGE} mở/khoá/đặt lại mật khẩu,
 * {@code ACCOUNT_ROLE_ASSIGN} gán vai trò. Mã thứ ba tách riêng vì nó là mã duy nhất tạo ra
 * quyền mới: ai gán được vai trò thì qua đủ bước sẽ chạm tới mọi quyền đang tồn tại.
 *
 * <h2>Hai điều không tự làm với chính mình</h2>
 *
 * Không tự khoá tài khoản mình, và không tự đổi vai trò của mình. Điều thứ nhất chặn việc quản
 * trị viên cuối cùng của một tenant khoá mình ra ngoài — không có đường mở lại từ trong ứng
 * dụng. Điều thứ hai chặn việc tự cấp thêm vai trò cho bản thân trong một lời gọi.
 */
@Service
@RequiredArgsConstructor
public class TaiKhoanService {

    static final String PERM_VIEW = "ACCOUNT_VIEW";
    static final String PERM_MANAGE = "ACCOUNT_MANAGE";
    static final String PERM_ROLE_ASSIGN = "ACCOUNT_ROLE_ASSIGN";

    private final UserRepository userRepository;
    private final EmployeeRepository employeeRepository;
    private final AppRoleRepository appRoleRepository;
    private final BranchRepository branchRepository;
    private final TenantUserRoleRepository tenantUserRoleRepository;
    private final UserBranchRoleRepository userBranchRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final vn.vfl.crm.service.auth.PhienDangNhap phienDangNhap;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    // ═══════════════════════════════════════════════════════════════
    // Đọc
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public TaiKhoanViews.Paged<TaiKhoanViews.TaiKhoan> list(
            int page, int pageSize, String search, Boolean dangHoatDong) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_VIEW, null);
        Long tenantId = principal.getActiveTenantId();

        int trang = Math.max(page, 1);
        int co = Math.min(Math.max(pageSize, 1), 100);
        /* Dựng sẵn mẫu LIKE, kể cả phần lower: để `concat` trong câu truy vấn làm việc đó
           thì tham số null mất kiểu và PostgreSQL phân giải thành `lower(bytea)` — xem
           javadoc `UserRepository.timTaiKhoan`. */
        String tim = (search == null || search.isBlank()) ? null : search.trim();
        // Accent-folded so it matches vfl_fold(e.fullName); logins and codes are plain ASCII anyway.
        String mau = tim == null ? null : "%" + vn.vfl.crm.service.crm.lead.LeadFlow.boDau(tim) + "%";

        Page<User> ketQua = userRepository.timTaiKhoan(tenantId, mau, dangHoatDong,
                PageRequest.of(trang - 1, co, Sort.by(Sort.Direction.ASC, "login")));

        List<User> users = ketQua.getContent();
        // Một truy vấn vai trò cho cả trang thay vì một truy vấn mỗi dòng.
        List<Long> ids = users.stream().map(User::getId).toList();
        Map<Long, List<TenantUserRole>> theoTenant = ids.isEmpty() ? Map.of()
                : tenantUserRoleRepository.findByTenantIdAndUserIdInWithRole(tenantId, ids)
                .stream().collect(Collectors.groupingBy(t -> t.getUser().getId()));
        Map<Long, List<UserBranchRole>> theoClb = ids.isEmpty() ? Map.of()
                : userBranchRoleRepository.findByTenantIdAndUserIdInWithRoleAndBranch(tenantId, ids)
                .stream().collect(Collectors.groupingBy(u -> u.getUser().getId()));

        List<TaiKhoanViews.TaiKhoan> items = users.stream()
                .map(u -> dung(u,
                        theoTenant.getOrDefault(u.getId(), List.of()),
                        theoClb.getOrDefault(u.getId(), List.of())))
                .toList();

        return new TaiKhoanViews.Paged<>(items, trang, co,
                ketQua.getTotalElements(), ketQua.getTotalPages());
    }

    @Transactional(readOnly = true)
    public TaiKhoanViews.TaiKhoan detail(Long id) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_VIEW, null);
        return dungDayDu(timTrongTenant(principal.getActiveTenantId(), id));
    }

    /**
     * Vai trò tenant này có, để màn đổ vào ô chọn.
     *
     * <p>Đọc được bằng {@code ACCOUNT_VIEW}: không nhìn thấy danh sách vai trò thì không gán
     * nổi vai trò, và tên các vai trò của chính đơn vị mình không nhạy cảm hơn danh sách tài
     * khoản mà quyền này đã cho xem.
     */
    @Transactional(readOnly = true)
    public List<TaiKhoanViews.VaiTro> vaiTroKhaDung() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_VIEW, null);
        return appRoleRepository.findByTenantIdOrderByCodeAsc(principal.getActiveTenantId())
                .stream().map(TaiKhoanService::vaiTro).toList();
    }

    // ═══════════════════════════════════════════════════════════════
    // Ghi
    // ═══════════════════════════════════════════════════════════════

    @Transactional
    public TaiKhoanViews.TaiKhoan tao(TaiKhoanViews.TaoTaiKhoan body) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_MANAGE, null);
        Long tenantId = principal.getActiveTenantId();

        List<TaiKhoanViews.GanVaiTroClb> cumClb =
                body.vaiTroClb() == null ? List.of() : body.vaiTroClb();
        List<Long> vaiTroTenantIds = body.vaiTroTenantIds();
        if (body.deskLocationId() != null) {
            /* V87: a desk account is shared — no employee, and exactly the reception role at its club. */
            if (body.nhanVienId() != null) {
                throw new FieldValidationException("nhanVienId", "Tài khoản quầy dùng chung nên không gắn nhân viên.");
            }
            cumClb = List.of(new TaiKhoanViews.GanVaiTroClb(body.deskLocationId(),
                    List.of(receptionRoleId(tenantId))));
            vaiTroTenantIds = List.of();
        }
        boolean coVaiTro = !rong(vaiTroTenantIds) || !cumClb.isEmpty();
        // Tạo tài khoản KÈM vai trò trong một lời gọi vẫn là gán vai trò.
        if (coVaiTro) {
            permissionEvaluator.requirePermission(principal, PERM_ROLE_ASSIGN, null);
        }

        String dangNhap = body.dangNhap().trim();
        if (dangNhap.isEmpty()) {
            throw new FieldValidationException("dangNhap", "Tên đăng nhập không được để trống.");
        }
        if (userRepository.findByTenantIdAndLogin(tenantId, dangNhap).isPresent()) {
            throw new FieldValidationException("dangNhap",
                    "Tên đăng nhập '" + dangNhap + "' đã tồn tại trong đơn vị này.");
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        User user = User.builder()
                .tenant(tenant)
                .login(dangNhap)
                .passwordHash(passwordEncoder.encode(body.matKhau()))
                .isActive(true)
                .deskBranchId(body.deskLocationId())
                .build();

        if (body.nhanVienId() != null) {
            Employee nv = employeeRepository.findByTenantIdAndId(tenantId, body.nhanVienId())
                    .orElseThrow(() -> new FieldValidationException("nhanVienId",
                            "Nhân viên không thuộc đơn vị này."));
            if (userRepository.existsByTenantIdAndEmployeeId(tenantId, nv.getId())) {
                throw new StateConflictException("ACCOUNT_EXISTS",
                        "Nhân viên " + nv.getFullName() + " đã có tài khoản. Một nhân viên chỉ "
                                + "gắn được một lối vào — dùng đặt lại mật khẩu thay vì tạo mới.");
            }
            user.setEmployee(nv);
        }

        if (body.deskLocationId() != null
                && branchRepository.findByTenantIdAndIdIn(tenantId, List.of(body.deskLocationId())).isEmpty()) {
            throw new FieldValidationException("deskLocationId", "CLB không thuộc đơn vị này.");
        }
        user = userRepository.save(user);
        if (coVaiTro) {
            ghiVaiTro(tenantId, user, vaiTroTenantIds, cumClb);
        }

        auditService.log("User", user.getId(), "CREATE", null, body);
        return dungDayDu(user);
    }

    @Transactional
    public TaiKhoanViews.TaiKhoan doiVaiTro(Long id, TaiKhoanViews.DoiVaiTro body) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_ROLE_ASSIGN, null);
        Long tenantId = principal.getActiveTenantId();

        if (id.equals(principal.getUserId())) {
            throw new StateConflictException("SELF_ROLE_CHANGE",
                    "Không tự đổi vai trò của chính mình. Nhờ một tài khoản khác có quyền "
                            + "ACCOUNT_ROLE_ASSIGN thực hiện.");
        }

        User user = timTrongTenant(tenantId, id);
        Map<String, Object> truoc = vaiTroHienTai(tenantId, id);

        tenantUserRoleRepository.deleteByTenantIdAndUserId(tenantId, id);
        userBranchRoleRepository.deleteByTenantIdAndUserId(tenantId, id);
        /* Ép lệnh xoá xuống DB trước khi chèn lại. Nếu không, Hibernate có thể xếp INSERT trước
           DELETE trong cùng một flush và unique index (tenant_id, user_id, role_id) sẽ bắt phải
           chính bản ghi sắp bị xoá — gán lại đúng vai trò cũ sẽ thất bại. */
        tenantUserRoleRepository.flush();
        userBranchRoleRepository.flush();

        ghiVaiTro(tenantId, user, body.vaiTroTenantIds(),
                body.vaiTroClb() == null ? List.of() : body.vaiTroClb());

        auditService.log("User", id, "ASSIGN_ROLES", truoc, body);
        return dungDayDu(user);
    }

    @Transactional
    public TaiKhoanViews.TaiKhoan doiTrangThai(Long id, TaiKhoanViews.DoiTrangThai body) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_MANAGE, null);
        Long tenantId = principal.getActiveTenantId();

        boolean bat = Boolean.TRUE.equals(body.dangHoatDong());
        if (id.equals(principal.getUserId()) && !bat) {
            throw new StateConflictException("SELF_LOCKOUT",
                    "Không tự khoá tài khoản đang đăng nhập. Nếu đây là tài khoản quản trị cuối "
                            + "cùng thì không còn đường mở lại từ trong ứng dụng.");
        }

        User user = timTrongTenant(tenantId, id);
        Boolean truoc = user.getIsActive();
        user.setIsActive(bat);
        userRepository.save(user);
        /* Khoá (và "xoá" — cũng là khoá) có hiệu lực NGAY: thu hồi mọi phiên đang mở, không để
           access token còn hạn và refresh token tiếp tục chạy. */
        if (!bat) phienDangNhap.thuHoiTatCa(user.getId(), null);

        auditService.log("User", id, bat ? "ENABLE" : "DISABLE",
                Map.of("dangHoatDong", truoc == null ? false : truoc),
                Map.of("dangHoatDong", bat));
        return dungDayDu(user);
    }

    /**
     * Đặt lại mật khẩu.
     *
     * <p>Không hỏi mật khẩu cũ: đây là đường của người quản trị cho người đã quên, không phải
     * màn "đổi mật khẩu của tôi". Chính vì thế nó nằm sau {@code ACCOUNT_MANAGE} và được ghi
     * vào nhật ký kiểm toán với mật khẩu đã che ({@code AuditService.SENSITIVE_FIELDS}). Mọi phiên đăng
     * nhập của tài khoản bị thu hồi ({@code PhienDangNhap}).
     */
    @Transactional
    public void datLaiMatKhau(Long id, TaiKhoanViews.DoiMatKhau body) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_MANAGE, null);
        Long tenantId = principal.getActiveTenantId();

        User user = timTrongTenant(tenantId, id);
        user.setPasswordHash(passwordEncoder.encode(body.matKhauMoi()));
        userRepository.save(user);
        /* Người được đặt lại mật khẩu phải đăng nhập lại ở MỌI thiết bị — kể cả thiết bị đang mở phiên
           (có thể là người đã lấy được mật khẩu cũ). */
        phienDangNhap.thuHoiTatCa(user.getId(), null);

        auditService.log("User", id, "RESET_PASSWORD", null, body);
    }

    // ═══════════════════════════════════════════════════════════════
    // V55 — quyền riêng từng tài khoản
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public TaiKhoanViews.QuyenRieng quyenRieng(Long id) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_VIEW, null);
        Long tenantId = principal.getActiveTenantId();
        timTrongTenant(tenantId, id);
        return dungQuyenRieng(tenantId, id);
    }

    /**
     * Đặt lại quyền riêng của một tài khoản (cộng thêm ngoài vai trò). Cùng cửa với đổi vai trò
     * ({@code ACCOUNT_ROLE_ASSIGN}), không tự cấp cho mình. Có hiệu lực từ lần đăng nhập / làm mới phiên kế tiếp.
     */
    @Transactional
    public TaiKhoanViews.QuyenRieng doiQuyenRieng(Long id, TaiKhoanViews.DoiQuyenRieng body) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        permissionEvaluator.requirePermission(principal, PERM_ROLE_ASSIGN, null);
        Long tenantId = principal.getActiveTenantId();
        if (id.equals(principal.getUserId())) {
            throw new StateConflictException("SELF_ROLE_CHANGE",
                    "Không tự cấp quyền cho chính mình. Nhờ một tài khoản khác có quyền "
                            + "ACCOUNT_ROLE_ASSIGN thực hiện.");
        }
        timTrongTenant(tenantId, id);

        java.util.Set<String> ma = new java.util.TreeSet<>();
        if (body != null && body.quyen() != null) {
            for (String m : body.quyen()) {
                if (m != null && !m.isBlank()) ma.add(m.trim());
            }
        }
        Map<String, Long> idQuyen = new java.util.HashMap<>();
        if (!ma.isEmpty()) {
            @SuppressWarnings("unchecked")
            List<Object[]> rows = em.createNativeQuery("select code, id from permissions where code in (:ma)")
                    .setParameter("ma", ma).getResultList();
            for (Object[] r : rows) idQuyen.put((String) r[0], ((Number) r[1]).longValue());
            java.util.Set<String> la = new java.util.TreeSet<>(ma);
            la.removeAll(idQuyen.keySet());
            if (!la.isEmpty()) {
                throw new FieldValidationException("quyen", "Mã quyền không tồn tại: " + String.join(", ", la));
            }
        }

        List<String> truoc = daCapRieng(tenantId, id);
        em.createNativeQuery("delete from user_permissions where tenant_id = :t and user_id = :u")
                .setParameter("t", tenantId).setParameter("u", id).executeUpdate();
        for (Long pid : idQuyen.values()) {
            em.createNativeQuery("""
                            insert into user_permissions (tenant_id, user_id, permission_id, granted_by)
                            values (:t, :u, :p, :by)""")
                    .setParameter("t", tenantId).setParameter("u", id).setParameter("p", pid)
                    .setParameter("by", principal.getUserId()).executeUpdate();
        }
        auditService.log("User", id, "ASSIGN_PERMISSIONS",
                Map.of("quyen", truoc), Map.of("quyen", List.copyOf(ma)));
        return dungQuyenRieng(tenantId, id);
    }

    private List<String> daCapRieng(Long tenantId, Long userId) {
        @SuppressWarnings("unchecked")
        List<String> ma = em.createNativeQuery("""
                        select p.code from user_permissions up join permissions p on p.id = up.permission_id
                         where up.tenant_id = :t and up.user_id = :u order by p.code""")
                .setParameter("t", tenantId).setParameter("u", userId).getResultList();
        return List.copyOf(ma);
    }

    private TaiKhoanViews.QuyenRieng dungQuyenRieng(Long tenantId, Long userId) {
        @SuppressWarnings("unchecked")
        List<String> quaVaiTro = em.createNativeQuery("""
                        select distinct p.code from permissions p
                          join app_role_permissions rp on rp.permission_id = p.id and rp.tenant_id = :t
                         where rp.role_id in (select role_id from tenant_user_roles where tenant_id = :t and user_id = :u
                                              union
                                              select role_id from user_branch_roles where tenant_id = :t and user_id = :u)
                         order by p.code""")
                .setParameter("t", tenantId).setParameter("u", userId).getResultList();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("select code, description from permissions order by code")
                .getResultList();
        List<QuyenVaiTroViews.Quyen> khaDung = new ArrayList<>(rows.size());
        java.util.Set<String> nhom = new java.util.LinkedHashSet<>();
        for (Object[] r : rows) {
            String n = QuyenVaiTroService.nhomCua((String) r[0]);
            khaDung.add(new QuyenVaiTroViews.Quyen((String) r[0], (String) r[1], n));
            nhom.add(n);
        }
        return new TaiKhoanViews.QuyenRieng(daCapRieng(tenantId, userId), List.copyOf(quaVaiTro),
                khaDung, List.copyOf(nhom));
    }

    // ═══════════════════════════════════════════════════════════════
    // Nội bộ
    // ═══════════════════════════════════════════════════════════════

    private User timTrongTenant(Long tenantId, Long id) {
        return userRepository.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
    }

    /**
     * Ghi vai trò cấp tenant và cấp CLB.
     *
     * <p>Mọi id vai trò và id CLB đều phải thuộc tenant đang đăng nhập. Không có RLS ở các bảng
     * này, nên đây là chỗ DUY NHẤT chặn việc gán vai trò của đơn vị khác.
     */
    private void ghiVaiTro(Long tenantId, User user,
                           List<Long> vaiTroTenantIds,
                           List<TaiKhoanViews.GanVaiTroClb> vaiTroClb) {
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        List<Long> canTra = new ArrayList<>(rong(vaiTroTenantIds) ? List.of() : vaiTroTenantIds);
        for (TaiKhoanViews.GanVaiTroClb cum : vaiTroClb) {
            if (!rong(cum.vaiTroIds())) canTra.addAll(cum.vaiTroIds());
        }
        Map<Long, AppRole> vaiTroHopLe = canTra.isEmpty() ? Map.of()
                : appRoleRepository
                .findByTenantIdAndIdIn(tenantId, canTra.stream().distinct().toList())
                .stream().collect(Collectors.toMap(AppRole::getId, r -> r));

        List<Long> clbIds = vaiTroClb.stream().map(TaiKhoanViews.GanVaiTroClb::locationId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Branch> clbHopLe = clbIds.isEmpty() ? Map.of()
                : branchRepository.findByTenantIdAndIdIn(tenantId, clbIds)
                .stream().collect(Collectors.toMap(Branch::getId, b -> b));

        if (!rong(vaiTroTenantIds)) {
            for (Long roleId : vaiTroTenantIds.stream().distinct().toList()) {
                AppRole role = vaiTroHopLe.get(roleId);
                if (role == null) {
                    throw new FieldValidationException("vaiTroTenantIds",
                            "Vai trò " + roleId + " không thuộc đơn vị này.");
                }
                TenantUserRole tur = new TenantUserRole();
                tur.setTenant(tenant);
                tur.setUser(user);
                tur.setRole(role);
                tenantUserRoleRepository.save(tur);
            }
        }

        for (TaiKhoanViews.GanVaiTroClb cum : vaiTroClb) {
            Branch clb = clbHopLe.get(cum.locationId());
            if (clb == null) {
                throw new FieldValidationException("vaiTroClb",
                        "CLB " + cum.locationId() + " không thuộc đơn vị này.");
            }
            if (rong(cum.vaiTroIds())) continue;
            for (Long roleId : cum.vaiTroIds().stream().distinct().toList()) {
                AppRole role = vaiTroHopLe.get(roleId);
                if (role == null) {
                    throw new FieldValidationException("vaiTroClb",
                            "Vai trò " + roleId + " không thuộc đơn vị này.");
                }
                UserBranchRole ubr = UserBranchRole.builder()
                        .tenant(tenant).user(user).branch(clb).role(role).build();
                userBranchRoleRepository.save(ubr);
            }
        }
    }

    /** Ảnh chụp vai trò trước khi đổi, cho nhật ký kiểm toán. */
    private Map<String, Object> vaiTroHienTai(Long tenantId, Long userId) {
        List<String> tenantRoles = tenantUserRoleRepository
                .findByTenantIdAndUserIdWithRole(tenantId, userId)
                .stream().map(t -> t.getRole().getCode()).sorted().toList();
        List<String> branchRoles = userBranchRoleRepository
                .findByTenantIdAndUserIdWithRoleAndBranch(tenantId, userId)
                .stream().map(u -> u.getBranch().getCode() + ":" + u.getRole().getCode())
                .sorted().toList();
        return Map.of("vaiTroTenant", tenantRoles, "vaiTroClb", branchRoles);
    }

    private TaiKhoanViews.TaiKhoan dungDayDu(User user) {
        Long tenantId = user.getTenant().getId();
        return dung(user,
                tenantUserRoleRepository.findByTenantIdAndUserIdWithRole(tenantId, user.getId()),
                userBranchRoleRepository.findByTenantIdAndUserIdWithRoleAndBranch(
                        tenantId, user.getId()));
    }

    private static TaiKhoanViews.TaiKhoan dung(User user,
                                               List<TenantUserRole> tenantRoles,
                                               List<UserBranchRole> branchRoles) {
        Employee nv = user.getEmployee();
        Branch nha = nv == null ? null : nv.getHomeBranch();

        // Gom theo CLB: màn hiện "tại CLB X: vai trò A, B", không phải một danh sách phẳng.
        Map<Long, List<UserBranchRole>> theoClb = branchRoles.stream()
                .collect(Collectors.groupingBy(u -> u.getBranch().getId(), LinkedHashMap::new,
                        Collectors.toList()));
        List<TaiKhoanViews.VaiTroClb> clb = theoClb.values().stream()
                .map(rows -> {
                    Branch b = rows.get(0).getBranch();
                    return new TaiKhoanViews.VaiTroClb(
                            String.valueOf(b.getId()), b.getName(),
                            rows.stream().map(r -> vaiTro(r.getRole())).toList());
                })
                .toList();

        return new TaiKhoanViews.TaiKhoan(
                String.valueOf(user.getId()),
                user.getLogin(),
                Boolean.TRUE.equals(user.getIsActive()),
                nv == null ? null : String.valueOf(nv.getId()),
                nv == null ? null : nv.getEmployeeCode(),
                nv == null ? null : nv.getFullName(),
                nv == null ? null : nv.getEmail(),
                nha == null ? null : String.valueOf(nha.getId()),
                nha == null ? null : nha.getName(),
                tenantRoles.stream().map(t -> vaiTro(t.getRole())).toList(),
                clb,
                iso(user.getLastLoginAt()),
                iso(user.getCreatedAt()),
                user.getDeskBranchId() == null ? null : String.valueOf(user.getDeskBranchId()));
    }

    /** V87: the role a desk account gets at its club. */
    private Long receptionRoleId(Long tenantId) {
        return appRoleRepository.findByTenantIdOrderByCodeAsc(tenantId).stream()
                .filter(r -> "RECEPTION".equals(r.getCode()))
                .map(AppRole::getId)
                .findFirst()
                .orElseThrow(() -> new FieldValidationException("deskLocationId",
                        "Chưa có vai trò Lễ tân (RECEPTION) để gán cho tài khoản quầy. Tạo vai trò ở màn Vai trò & quyền trước."));
    }

    private static TaiKhoanViews.VaiTro vaiTro(AppRole role) {
        return new TaiKhoanViews.VaiTro(
                String.valueOf(role.getId()), role.getCode(), role.getName());
    }

    private static boolean rong(List<Long> ids) {
        return ids == null || ids.isEmpty();
    }

    private static String iso(OffsetDateTime t) {
        return t == null ? null : t.toString();
    }
}
