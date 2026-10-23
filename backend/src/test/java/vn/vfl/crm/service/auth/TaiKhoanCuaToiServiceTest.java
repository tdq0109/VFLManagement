package vn.vfl.crm.service.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import vn.vfl.crm.dto.auth.TaiKhoanCuaToiViews;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.TenantUserRoleRepository;
import vn.vfl.crm.repository.UserBranchRoleRepository;
import vn.vfl.crm.repository.UserRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Tài khoản của tôi: đổi mật khẩu")
class TaiKhoanCuaToiServiceTest {

    private static final long TENANT = 7L;
    private static final long USER = 42L;

    @Mock private UserRepository userRepository;
    @Mock private TenantUserRoleRepository tenantUserRoleRepository;
    @Mock private UserBranchRoleRepository userBranchRoleRepository;
    @Mock private PhienDangNhap phienDangNhap;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> ops;
    @Mock private AuditService auditService;

    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(4);
    private TaiKhoanCuaToiService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new TaiKhoanCuaToiService(userRepository, tenantUserRoleRepository, userBranchRoleRepository,
                bcrypt, phienDangNhap, redis, auditService);
        user = new User();
        user.setId(USER);
        user.setLogin("letan@clb.vn");
        user.setIsActive(true);
        user.setPasswordHash(bcrypt.encode("MatKhauCu1"));
        Tenant t = new Tenant();
        t.setId(TENANT);
        user.setTenant(t);
        when(userRepository.findByTenantIdAndId(TENANT, USER)).thenReturn(Optional.of(user));
        when(redis.opsForValue()).thenReturn(ops);

        TenantUserPrincipal p = new TenantUserPrincipal(USER, "letan@clb.vn", null, true, List.of(),
                TENANT, "VFL", Set.of("RECEPTION"), Set.of(), Map.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("đúng mật khẩu cũ: lưu mật khẩu mới đã băm, thu hồi phiên KHÁC, giữ phiên hiện tại")
    void doiThanhCong() {
        service.doiMatKhau(new TaiKhoanCuaToiViews.DoiMatKhau("MatKhauCu1", "MatKhauMoi2"), "sid-hien-tai");

        assertThat(user.getPasswordHash()).doesNotContain("MatKhauMoi2");
        assertThat(bcrypt.matches("MatKhauMoi2", user.getPasswordHash())).isTrue();
        verify(phienDangNhap).thuHoiTatCa(USER, "sid-hien-tai");
        verify(userRepository).save(user);
    }

    @Test
    @DisplayName("sai mật khẩu cũ: WRONG_PASSWORD, không đổi, đếm lần sai")
    void saiMatKhauCu() {
        String hashCu = user.getPasswordHash();
        assertThatThrownBy(() -> service.doiMatKhau(
                new TaiKhoanCuaToiViews.DoiMatKhau("Sai", "MatKhauMoi2"), "sid"))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("WRONG_PASSWORD"));

        assertThat(user.getPasswordHash()).isEqualTo(hashCu);
        verify(ops).increment(anyString());
        verify(phienDangNhap, never()).thuHoiTatCa(any(), any());
    }

    @Test
    @DisplayName("mật khẩu mới trùng mật khẩu cũ: PASSWORD_UNCHANGED")
    void trungMatKhauCu() {
        assertThatThrownBy(() -> service.doiMatKhau(
                new TaiKhoanCuaToiViews.DoiMatKhau("MatKhauCu1", "MatKhauCu1"), "sid"))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("PASSWORD_UNCHANGED"));
    }

    @Test
    @DisplayName("sai quá 5 lần: TOO_MANY_ATTEMPTS, không kiểm mật khẩu nữa")
    void quaSoLanSai() {
        when(ops.get(anyString())).thenReturn("5");
        assertThatThrownBy(() -> service.doiMatKhau(
                new TaiKhoanCuaToiViews.DoiMatKhau("MatKhauCu1", "MatKhauMoi2"), "sid"))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("TOO_MANY_ATTEMPTS"));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("mật khẩu không lọt ra toString() của lệnh")
    void khongLoMatKhau() {
        assertThat(new TaiKhoanCuaToiViews.DoiMatKhau("MatKhauCu1", "MatKhauMoi2").toString())
                .doesNotContain("MatKhauCu1").doesNotContain("MatKhauMoi2");
    }
}
