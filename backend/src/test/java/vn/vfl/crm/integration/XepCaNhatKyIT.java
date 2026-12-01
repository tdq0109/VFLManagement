package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.nhanvien.XepCaViews;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.hr.XepCaService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Xếp ca, chép tuần, chặn giờ đều ghi được nhật ký (audit_logs.entity_id bắt buộc). */
@RequiresTestDatabase
@DisplayName("Xếp ca — ghi được nhật ký")
class XepCaNhatKyIT {

    private static final long T = 998L;

    @Autowired private TenantFixtures tenants;
    @Autowired private XepCaService xepCa;

    private CustomerScopeFixtures world;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(T, "t998");
        world.grantAllPermissions(T, CustomerScopeFixtures.ROLE_ADMIN);
        // HR gates check permission codes since S-03 (V66), not role names.
        TenantUserPrincipal p = world.principalWithAuthorities(T, CustomerScopeFixtures.ROLE_ADMIN,
                java.util.Set.of("HR_VIEW", "HR_MANAGE"));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("Xếp ca, chặn giờ, chép tuần lưu được và có nhật ký trỏ đúng dòng")
    void ghiNhatKy() throws Exception {
        String clb = String.valueOf(world.branch1(T));
        String nv = String.valueOf(world.employeeId(T, CustomerScopeFixtures.ROLE_COACH));
        LocalDate thuHai = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"))
                .plusWeeks(1).with(DayOfWeek.MONDAY);

        assertThat(xepCa.taoCa(new XepCaViews.TaoCa(clb, List.of(nv),
                List.of(thuHai.toString(), thuHai.plusDays(1).toString()), null, "08:00", "16:00", false, 0))
                .daTao()).isEqualTo(2);
        assertThat(xepCa.taoChan(new XepCaViews.TaoChan(clb, List.of(nv), List.of(thuHai.toString()),
                "12:00", "13:00", "personal_busy", "Việc riêng", true)).daTao()).isEqualTo(1);
        assertThat(xepCa.chepTuan(new XepCaViews.ChepTuan(clb, thuHai.toString(), thuHai.plusWeeks(1).toString()))
                .daTao()).isEqualTo(2);

        assertThat(nhatKy("XEP_CA", "employee_shifts")).isEqualTo(1);
        assertThat(nhatKy("TAO_LICH_CHAN", "employee_busy_blocks")).isEqualTo(1);
        assertThat(nhatKy("CHEP_TUAN", "employee_shifts")).isEqualTo(1);
    }

    private long nhatKy(String hanhDong, String bang) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM audit_logs a JOIN " + bang + " x ON x.id = a.entity_id"
                     + " AND x.tenant_id = a.tenant_id WHERE a.tenant_id = " + T + " AND a.action = '" + hanhDong + "'")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM employee_busy_blocks WHERE tenant_id = " + T);
            st.executeUpdate("DELETE FROM employee_shifts WHERE tenant_id = " + T);
        }
        world.removeWorld(T);
    }
}
