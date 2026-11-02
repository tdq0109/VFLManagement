package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.admin.QuyenVaiTroViews;
import vn.vfl.crm.dto.auth.TokenResponse;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.admin.QuyenVaiTroService;
import vn.vfl.crm.service.auth.UserProfileService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V54 — Admin bật / tắt màn hình (mục menu) và màn mở đầu theo vai trò; hồ sơ phiên trả kết quả đã gộp. */
@RequiresTestDatabase
@DisplayName("Màn hình theo vai trò: lưu ở Vai trò & quyền, gộp vào hồ sơ phiên")
class ManHinhVaiTroIT {

    private static final long TENANT = 986L;

    @Autowired private TenantFixtures tenants;
    @Autowired private QuyenVaiTroService service;
    @Autowired private UserProfileService profile;

    private CustomerScopeFixtures world;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t986");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        TenantUserPrincipal qt = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(qt, null, qt.getAuthorities()));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("ẩn màn + màn mở đầu cho STAFF; người giữ thêm vai trò khác vẫn thấy màn đó (cộng dồn)")
    void anVaGop() {
        long staff = world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        var bang = service.doiManHinh(staff,
                new QuyenVaiTroViews.DoiManHinh(List.of("/tai-tuc", "/bao-cao-ngay", " "), "/check-in"));
        var vt = bang.vaiTro().stream().filter(v -> v.id().equals(String.valueOf(staff))).findFirst().orElseThrow();
        assertThat(vt.anManHinh()).containsExactlyInAnyOrder("/tai-tuc", "/bao-cao-ngay");
        assertThat(vt.manMoDau()).isEqualTo("/check-in");

        TokenResponse.UserInfo chiStaff = profile.enrich(TokenResponse.UserInfo.builder().build(),
                nguoi(Set.of("STAFF")));
        assertThat(chiStaff.getAnManHinh()).containsExactlyInAnyOrder("/tai-tuc", "/bao-cao-ngay");
        assertThat(chiStaff.getManMoDau()).isEqualTo("/check-in");

        TokenResponse.UserInfo haiVaiTro = profile.enrich(TokenResponse.UserInfo.builder().build(),
                nguoi(Set.of("STAFF", "LEADER")));
        assertThat(haiVaiTro.getAnManHinh()).as("LEADER không ẩn gì → hiện hết").isEmpty();
    }

    @Test
    @DisplayName("ADMIN không ẩn được màn Vai trò & quyền; màn mở đầu không được là màn đang ẩn")
    void chanTuKhoa() {
        long admin = world.roleId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        assertThatThrownBy(() -> service.doiManHinh(admin,
                new QuyenVaiTroViews.DoiManHinh(List.of("/vai-tro-quyen"), null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("SELF_LOCKOUT"));
        long staff = world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        assertThatThrownBy(() -> service.doiManHinh(staff,
                new QuyenVaiTroViews.DoiManHinh(List.of("/tai-tuc"), "/tai-tuc")))
                .isInstanceOf(ProblemException.class);
        assertThatThrownBy(() -> service.doiManHinh(staff,
                new QuyenVaiTroViews.DoiManHinh(List.of("javascript:x"), null)))
                .isInstanceOf(ProblemException.class);
    }

    /** Principal tối thiểu giữ các vai trò cho trước ở CLB 1 — chỉ để dựng hồ sơ phiên. */
    private TenantUserPrincipal nguoi(Set<String> vaiTro) {
        long uid = world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        return new TenantUserPrincipal(uid, "staff-" + TENANT, null, true, List.of(), TENANT, "T986",
                vaiTro, Set.of(), Map.of(world.branch1(TENANT), vaiTro));
    }
}
