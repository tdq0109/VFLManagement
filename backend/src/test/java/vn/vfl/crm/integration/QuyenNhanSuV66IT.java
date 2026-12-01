package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V66 cấp mã quyền nhân sự cho vai trò ĐANG CÓ sao cho quyền hôm nay không đổi (S-03, UC-NS-25).
 *
 * <p>Vai trò của bài test được dựng SAU khi Flyway đã chạy, nên bài test chạy lại cả file V66 — vừa kiểm
 * phần cấp quyền, vừa kiểm file chạy lại được như nó cam kết.
 */
@RequiresTestDatabase
@DisplayName("V66: cấp mã quyền nhân sự cho vai trò đang có")
class QuyenNhanSuV66IT {

    private static final long TENANT = 944L;

    @Autowired private TenantFixtures tenants;

    private CustomerScopeFixtures world;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t944");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            // Kế toán đang xem hồ sơ nhờ mã cũ EMPLOYEE_VIEW → phải giữ được bằng HR_VIEW.
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT)
                    + ", id FROM permissions WHERE code = 'EMPLOYEE_VIEW' ON CONFLICT DO NOTHING");
            String v66 = new String(getClass().getResourceAsStream("/db/migration/V66__nhan_su_vi_tri_dieu_khoan.sql")
                    .readAllBytes(), StandardCharsets.UTF_8);
            st.execute(v66);
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("Giám đốc, CEO, Quản lý tổ, Kế toán (mã cũ), Nhân viên nhận đúng phần của mình")
    void capTheoVaiTro() throws Exception {
        assertThat(quyenNhanSu(CustomerScopeFixtures.ROLE_ADMIN)).containsExactlyInAnyOrder(
                "HR_VIEW", "HR_MANAGE", "HR_PII_VIEW", "PAYROLL_VIEW", "HR_SETTINGS", "PAYROLL_APPROVE",
                "PAYROLL_CLOSE", "PAYROLL_PAY", "EARNING_ADJUST", "COMMISSION_POLICY_MANAGE",
                "COMMISSION_POLICY_APPROVE", "PAYROLL_ISSUE", "ATTENDANCE_MANAGE");
        assertThat(quyenNhanSu(CustomerScopeFixtures.ROLE_DIRECTOR)).containsExactlyInAnyOrder(
                "HR_VIEW", "HR_MANAGE", "HR_PII_VIEW", "PAYROLL_VIEW", "HR_SETTINGS", "PAYROLL_APPROVE",
                "PAYROLL_CLOSE", "PAYROLL_PAY", "EARNING_ADJUST", "COMMISSION_POLICY_MANAGE",
                "COMMISSION_POLICY_APPROVE", "ATTENDANCE_MANAGE");
        assertThat(quyenNhanSu(CustomerScopeFixtures.ROLE_LEADER))
                .containsExactlyInAnyOrder("HR_VIEW", "HR_MANAGE", "ATTENDANCE_MANAGE");
        assertThat(quyenNhanSu(CustomerScopeFixtures.ROLE_ACCOUNTANT)).containsExactly("HR_VIEW");
        assertThat(quyenNhanSu(CustomerScopeFixtures.ROLE_STAFF)).isEmpty();
        assertThat(quyenNhanSu(CustomerScopeFixtures.ROLE_COACH)).isEmpty();
    }

    /** Mã quyền nhân sự / lương / chấm công mà vai trò đang giữ (bỏ mã cũ EMPLOYEE_*). */
    private Set<String> quyenNhanSu(int vaiTro) throws Exception {
        Set<String> ra = new TreeSet<>();
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT p.code FROM app_role_permissions rp JOIN permissions p"
                     + " ON p.id = rp.permission_id WHERE rp.tenant_id = " + TENANT + " AND rp.role_id = "
                     + world.roleId(TENANT, vaiTro) + " AND (p.code LIKE 'HR\\_%' OR p.code LIKE 'PAYROLL\\_%'"
                     + " OR p.code IN ('ATTENDANCE_MANAGE', 'EARNING_ADJUST', 'COMMISSION_POLICY_MANAGE',"
                     + " 'COMMISSION_POLICY_APPROVE'))")) {
            while (rs.next()) ra.add(rs.getString(1));
        }
        return ra;
    }
}
