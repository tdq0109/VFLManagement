package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.admin.QuyenVaiTroViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.admin.QuyenVaiTroService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Vai trò & quyền (SYS-03, V45) trên DB thật: quản trị bật / tắt mã quyền của một vai trò, phép kiểm theo
 * CLB thấy ngay; không tự khoá được; người thiếu ROLE_PERMISSION_MANAGE không xem / sửa được.
 */
@RequiresTestDatabase
@DisplayName("Vai trò & quyền: xem, sửa tập quyền của vai trò, chống tự khoá")
class QuyenVaiTroIT {

    private static final long TENANT = 962L;

    @Autowired private TenantFixtures tenants;
    @Autowired private QuyenVaiTroService service;
    @Autowired private PermissionEvaluator permissionEvaluator;

    private CustomerScopeFixtures world;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t962");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("bật một mã cho STAFF: lưu, phép kiểm theo CLB thấy ngay; tắt lại thì mất; nhật ký ghi thêm / bỏ")
    void batTatQuyen() throws Exception {
        long staff = world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        TenantUserPrincipal leTan = world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, world.branch1(TENANT));
        assertThat(permissionEvaluator.hasPermission(leTan, "CHECKIN_OVERRIDE", world.branch1(TENANT))).isFalse();

        QuyenVaiTroViews.BangQuyen bang = service.xem();
        QuyenVaiTroViews.VaiTro truoc = vaiTro(bang, staff);
        assertThat(bang.quyen()).anySatisfy(q -> {
            assertThat(q.ma()).isEqualTo("CHECKIN_OVERRIDE");
            assertThat(q.nhom()).isEqualTo("Check-in");
        });

        List<String> moi = new ArrayList<>(truoc.quyen());
        moi.add("CHECKIN_OVERRIDE");
        QuyenVaiTroViews.VaiTro sau = vaiTro(service.sua(staff, new QuyenVaiTroViews.SuaQuyen(moi)), staff);
        assertThat(sau.quyen()).contains("CHECKIN_OVERRIDE");
        assertThat(permissionEvaluator.hasPermission(leTan, "CHECKIN_OVERRIDE", world.branch1(TENANT)))
                .as("PermissionEvaluator đọc quyền từ DB — có hiệu lực ngay").isTrue();

        service.sua(staff, new QuyenVaiTroViews.SuaQuyen(truoc.quyen()));
        assertThat(permissionEvaluator.hasPermission(leTan, "CHECKIN_OVERRIDE", world.branch1(TENANT))).isFalse();
        assertThat(so("SELECT count(*) FROM audit_logs WHERE tenant_id = " + TENANT
                + " AND action = 'ROLE_PERMISSIONS_UPDATE'")).isEqualTo(2);
    }

    @Test
    @DisplayName("mã lạ bị từ chối; ADMIN không gỡ được ROLE_PERMISSION_MANAGE (SELF_LOCKOUT)")
    void chanMaLaVaTuKhoa() {
        long staff = world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        assertThatThrownBy(() -> service.sua(staff, new QuyenVaiTroViews.SuaQuyen(List.of("KHONG_CO_MA_NAY"))))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(400));

        long admin = world.roleId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        List<String> boQuyen = new ArrayList<>(vaiTro(service.xem(), admin).quyen());
        boQuyen.remove("ROLE_PERMISSION_MANAGE");
        assertThatThrownBy(() -> service.sua(admin, new QuyenVaiTroViews.SuaQuyen(boQuyen)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("SELF_LOCKOUT"));
    }

    @Test
    @DisplayName("người thiếu ROLE_PERMISSION_MANAGE không xem được bảng quyền")
    void thieuQuyen() {
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, world.branch1(TENANT)));
        assertThatThrownBy(() -> service.xem()).isInstanceOf(RuntimeException.class);
    }

    private static QuyenVaiTroViews.VaiTro vaiTro(QuyenVaiTroViews.BangQuyen bang, long id) {
        return bang.vaiTro().stream().filter(v -> v.id().equals(String.valueOf(id))).findFirst().orElseThrow();
    }

    private void dangNhap(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private long so(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
