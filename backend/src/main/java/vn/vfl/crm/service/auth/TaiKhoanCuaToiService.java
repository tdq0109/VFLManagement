package vn.vfl.crm.service.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.auth.TaiKhoanCuaToiViews;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.TenantUserRoleRepository;
import vn.vfl.crm.repository.UserBranchRoleRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Tài khoản của tôi": người đăng nhập xem tài khoản của CHÍNH mình và tự đổi mật khẩu.
 *
 * <p>Không cần mã quyền nào ngoài việc đã đăng nhập — mọi thao tác chỉ chạm đúng tài khoản của
 * phiên (id lấy từ token, không nhận từ client). Quản lý tài khoản người khác vẫn ở
 * {@code TaiKhoanService} sau {@code ACCOUNT_MANAGE}.
 *
 * <h2>Đổi mật khẩu</h2>
 * <ul>
 *   <li>Bắt buộc đúng mật khẩu hiện tại (BCrypt). Sai quá {@value #SAI_TOI_DA} lần trong 15 phút
 *       thì tạm khoá đổi mật khẩu — chống đoán mật khẩu trên máy bị bỏ quên đăng nhập.</li>
 *   <li>Mật khẩu mới 8–128 ký tự và khác mật khẩu hiện tại.</li>
 *   <li>Đổi xong: thu hồi MỌI phiên đăng nhập KHÁC ({@link PhienDangNhap}); phiên đang dùng giữ nguyên.</li>
 *   <li>Nhật ký ghi hành động, không ghi mật khẩu.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TaiKhoanCuaToiService {

    static final int SAI_TOI_DA = 5;
    static final Duration KHOA_SAI = Duration.ofMinutes(15);
    static final String KHOA_REDIS_SAI = "auth:doi_mat_khau_sai:";

    private final UserRepository userRepository;
    private final TenantUserRoleRepository tenantUserRoleRepository;
    private final UserBranchRoleRepository userBranchRoleRepository;
    private final PasswordEncoder passwordEncoder;
    private final PhienDangNhap phienDangNhap;
    private final StringRedisTemplate redis;
    private final AuditService auditService;

    @Transactional(readOnly = true)
    public TaiKhoanCuaToiViews.TaiKhoan xem() {
        TenantUserPrincipal p = batBuocDangNhap();
        Long tenantId = p.getActiveTenantId();
        User u = taiKhoanCuaToi(p);
        Employee nv = u.getEmployee();

        List<TaiKhoanCuaToiViews.VaiTro> congTy = tenantUserRoleRepository
                .findByTenantIdAndUserIdWithRole(tenantId, u.getId()).stream()
                .map(r -> new TaiKhoanCuaToiViews.VaiTro(r.getRole().getCode(), r.getRole().getName()))
                .sorted(Comparator.comparing(TaiKhoanCuaToiViews.VaiTro::ten, Comparator.nullsLast(String::compareTo)))
                .toList();

        Map<Long, String> tenClb = new LinkedHashMap<>();
        Map<Long, List<TaiKhoanCuaToiViews.VaiTro>> theoClb = new LinkedHashMap<>();
        userBranchRoleRepository.findByTenantIdAndUserIdWithRoleAndBranch(tenantId, u.getId()).forEach(r -> {
            tenClb.put(r.getBranch().getId(), r.getBranch().getName());
            theoClb.computeIfAbsent(r.getBranch().getId(), k -> new ArrayList<>())
                    .add(new TaiKhoanCuaToiViews.VaiTro(r.getRole().getCode(), r.getRole().getName()));
        });
        List<TaiKhoanCuaToiViews.VaiTroTaiClb> clb = theoClb.entrySet().stream()
                .map(e -> new TaiKhoanCuaToiViews.VaiTroTaiClb(String.valueOf(e.getKey()), tenClb.get(e.getKey()),
                        List.copyOf(e.getValue())))
                .sorted(Comparator.comparing(TaiKhoanCuaToiViews.VaiTroTaiClb::locationTen,
                        Comparator.nullsLast(String::compareTo)))
                .toList();

        return new TaiKhoanCuaToiViews.TaiKhoan(
                String.valueOf(u.getId()),
                u.getLogin(),
                nv == null ? null : nv.getFullName(),
                nv == null ? null : nv.getEmail(),
                nv == null ? null : nv.getPhone(),
                nv == null ? null : nv.getEmployeeCode(),
                u.getTenant() == null ? null : u.getTenant().getName(),
                p.getActiveTenantCode(),
                iso(u.getLastLoginAt()),
                iso(u.getCreatedAt()),
                congTy,
                clb);
    }

    /**
     * @param sid phiên đang dùng (claim {@code sid} của access token) — được giữ khi thu hồi phiên khác
     */
    @Transactional
    public void doiMatKhau(TaiKhoanCuaToiViews.DoiMatKhau in, String sid) {
        TenantUserPrincipal p = batBuocDangNhap();
        User u = taiKhoanCuaToi(p);
        if (u.getDeskBranchId() != null) {
            /* V87: the desk account is shared — one receptionist changing it would lock out the others. */
            throw new ProblemException(409, "Tài khoản quầy dùng chung nên không tự đổi mật khẩu. "
                    + "Nhờ quản lý đặt lại ở màn Tài khoản.", null, "DESK_ACCOUNT");
        }
        String khoa = KHOA_REDIS_SAI + u.getId();

        String daSai = redis.opsForValue().get(khoa);
        if (daSai != null && Integer.parseInt(daSai) >= SAI_TOI_DA) {
            throw new ProblemException(429, "Nhập sai mật khẩu hiện tại quá " + SAI_TOI_DA
                    + " lần — thử lại sau " + KHOA_SAI.toMinutes() + " phút.", null, "TOO_MANY_ATTEMPTS");
        }
        if (u.getPasswordHash() == null || !passwordEncoder.matches(in.matKhauCu(), u.getPasswordHash())) {
            Long lan = redis.opsForValue().increment(khoa);
            if (lan != null && lan == 1L) redis.expire(khoa, KHOA_SAI);
            log.warn("Đổi mật khẩu: tài khoản {} nhập sai mật khẩu hiện tại (lần {})", u.getId(), lan);
            throw new ProblemException(400, "Mật khẩu hiện tại không đúng.",
                    Map.of("matKhauCu", List.of("Mật khẩu hiện tại không đúng.")), "WRONG_PASSWORD");
        }
        if (passwordEncoder.matches(in.matKhauMoi(), u.getPasswordHash())) {
            throw new ProblemException(400, "Mật khẩu mới phải khác mật khẩu hiện tại.",
                    Map.of("matKhauMoi", List.of("Mật khẩu mới phải khác mật khẩu hiện tại.")), "PASSWORD_UNCHANGED");
        }

        u.setPasswordHash(passwordEncoder.encode(in.matKhauMoi()));
        userRepository.save(u);
        redis.delete(khoa);
        phienDangNhap.thuHoiTatCa(u.getId(), sid);
        auditService.log("User", u.getId(), "CHANGE_OWN_PASSWORD", null,
                Map.of("thuHoiPhienKhac", true, "giuPhienHienTai", sid != null));
    }

    private static TenantUserPrincipal batBuocDangNhap() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Chưa đăng nhập.", null, "UNAUTHENTICATED");
        return p;
    }

    private User taiKhoanCuaToi(TenantUserPrincipal p) {
        return userRepository.findByTenantIdAndId(p.getActiveTenantId(), p.getUserId())
                .filter(x -> Boolean.TRUE.equals(x.getIsActive()))
                .orElseThrow(() -> new ProblemException(401, "Tài khoản không còn dùng được.", null, "UNAUTHENTICATED"));
    }

    private static String iso(OffsetDateTime t) {
        return t == null ? null : t.toInstant().toString();
    }
}
