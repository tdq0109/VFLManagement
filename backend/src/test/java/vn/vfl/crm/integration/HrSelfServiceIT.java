package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.hr.HrParameterViews;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.dto.nhanvien.XepCaViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.auth.UserProfileService;
import vn.vfl.crm.service.hr.HrParameterService;
import vn.vfl.crm.service.hr.MyHrService;
import vn.vfl.crm.service.hr.NghiPhepService;
import vn.vfl.crm.service.hr.NhanVienService;
import vn.vfl.crm.service.hr.XepCaService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S-06 / S-08 on the real schema with RLS: HR parameters by effective date and club, leave rules read from them,
 * the direct manager approves leave, own leave without HR_VIEW ("Của tôi"), generated shift template codes,
 * and a direct manager without HR_VIEW sees only their direct reports (HR_TEAM_VIEW).
 */
@RequiresTestDatabase
@DisplayName("HR parameters, direct-manager approval, own leave, generated shift codes")
class HrSelfServiceIT {

    private static final long TENANT = 968L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private HrParameterService parameters;
    @Autowired private NghiPhepService leave;
    @Autowired private MyHrService me;
    @Autowired private XepCaService shifts;
    @Autowired private NhanVienService employees;
    @Autowired private UserProfileService profiles;

    private CustomerScopeFixtures world;
    private long b1;
    private long staff;
    private long coach;
    private LocalDate today;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        cleanup();
        world.seedWorld(TENANT, "t968");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        staff = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        coach = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        today = LocalDate.now(VN);
        long role = number("INSERT INTO job_roles (tenant_id, code, name) VALUES (" + TENANT + ", 'SALE', 'Sale') RETURNING id");
        admin("INSERT INTO employee_job_roles (tenant_id, employee_id, job_role_id, branch_id, manager_employee_id,"
                + " is_primary, valid_from) VALUES (" + TENANT + ", " + staff + ", " + role + ", " + b1 + ", " + coach
                + ", true, DATE '2025-01-01')");
        signIn(CustomerScopeFixtures.ROLE_ADMIN, "HR_VIEW", "HR_MANAGE", "HR_SETTINGS");
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        admin("DELETE FROM hr_parameters WHERE tenant_id = " + TENANT);
        admin("DELETE FROM leave_requests WHERE tenant_id = " + TENANT);
        admin("DELETE FROM shift_templates WHERE tenant_id = " + TENANT);
        admin("DELETE FROM employee_job_roles WHERE tenant_id = " + TENANT);
        admin("DELETE FROM job_roles WHERE tenant_id = " + TENANT);
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("parameters: club row before company row before default; append-only from today; range checked")
    void parameters() {
        assertThat(parameters.integer(TENANT, b1, HrParameterService.ANNUAL_LEAVE_DAYS, today)).isEqualTo(12);

        var list = parameters.save(new HrParameterViews.NewVersion(HrParameterService.ANNUAL_LEAVE_DAYS, 14.0, null, null));
        assertThat(list.canEdit()).isTrue();
        assertThat(list.items()).filteredOn(p -> p.key().equals(HrParameterService.ANNUAL_LEAVE_DAYS)).singleElement()
                .satisfies(p -> {
                    assertThat(p.value()).isEqualTo(14.0);
                    assertThat(p.source()).isEqualTo("company");
                });
        parameters.save(new HrParameterViews.NewVersion(HrParameterService.ANNUAL_LEAVE_DAYS, 10.0, null, String.valueOf(b1)));
        assertThat(parameters.integer(TENANT, b1, HrParameterService.ANNUAL_LEAVE_DAYS, today)).isEqualTo(10);
        assertThat(parameters.integer(TENANT, world.branch2(TENANT), HrParameterService.ANNUAL_LEAVE_DAYS, today)).isEqualTo(14);
        parameters.save(new HrParameterViews.NewVersion(HrParameterService.OFF_REGISTER_DEADLINE, 4.0, null, null));
        assertThat(parameters.integer(TENANT, b1, HrParameterService.OFF_REGISTER_DEADLINE, today)).isEqualTo(4);

        assertThatThrownBy(() -> parameters.save(new HrParameterViews.NewVersion(
                HrParameterService.ANNUAL_LEAVE_DAYS, 15.0, null, null)))
                .as("same start date twice").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(409);
        assertThatThrownBy(() -> parameters.save(new HrParameterViews.NewVersion(
                HrParameterService.ANNUAL_LEAVE_DAYS, 15.0, today.minusDays(1).toString(), null)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);
        assertThatThrownBy(() -> parameters.save(new HrParameterViews.NewVersion(
                HrParameterService.ANNUAL_LEAVE_DAYS, 99.0, today.plusDays(1).toString(), null)))
                .isInstanceOf(ProblemException.class).extracting("errors").asString().contains("value");
    }

    @Test
    @DisplayName("own leave without HR_VIEW follows the parameters; the direct manager approves, a peer cannot")
    void ownLeaveAndDirectManager() throws Exception {
        parameters.save(new HrParameterViews.NewVersion(HrParameterService.ANNUAL_LEAVE_DAYS, 2.0, null, null));
        String from = today.plusDays(40).toString();

        signIn(CustomerScopeFixtures.ROLE_STAFF);
        assertThatThrownBy(() -> leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "annual_paid", from,
                today.plusDays(42).toString(), "nghỉ", null)))
                .as("3 days > 2-day quota").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);
        var request = leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "annual_paid", from, from, "nghỉ", null));
        assertThatThrownBy(() -> leave.taoDonPhep(new NhanSuViews.DonPhepInput(
                String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_LEADER)), "unpaid", from, from, null, null)))
                .as("acting for someone else needs HR_VIEW (out of scope reads as not found)")
                .isInstanceOf(ProblemException.class).extracting("status").isIn(403, 404);

        var mine = me.myLeave();
        assertThat(mine.balance().annualDays()).isEqualTo(2);
        assertThat(mine.items()).singleElement().satisfies(i -> {
            assertThat(i.status()).isEqualTo("requested");
            assertThat(i.canCancel()).isTrue();
        });
        assertThat(me.myAttendance(null).punches()).isEmpty();

        signIn(CustomerScopeFixtures.ROLE_ACCOUNTANT, "HR_VIEW");
        assertThatThrownBy(() -> leave.quyetDinh(request.id(), new NhanSuViews.QuyetDinh("duyet", null)))
                .as("not the manager, no HR_MANAGE").isInstanceOf(ProblemException.class)
                .extracting("status").isEqualTo(403);

        signIn(CustomerScopeFixtures.ROLE_COACH, "HR_VIEW");
        assertThat(leave.choDuyet()).extracting(NhanSuViews.DonNghi::id).containsExactly(request.id());
        assertThat(leave.quyetDinh(request.id(), new NhanSuViews.QuyetDinh("duyet", null)).trangThai())
                .as("same level, but the direct manager").isEqualTo("approved");
    }

    @Test
    @DisplayName("direct manager without HR_VIEW: sign-in grants HR_TEAM_VIEW; sees and decides only direct reports")
    void directManagerSeesOnlyDirectReports() throws Exception {
        long leader = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_LEADER);
        assertThat(profiles.managesDirectReports(TENANT, world.userId(TENANT, CustomerScopeFixtures.ROLE_COACH))).isTrue();
        assertThat(profiles.managesDirectReports(TENANT, world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF))).isFalse();

        String from = today.plusDays(40).toString();
        signIn(CustomerScopeFixtures.ROLE_STAFF);
        var staffRequest = leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "unpaid", from, from, "việc nhà", null));
        signIn(CustomerScopeFixtures.ROLE_LEADER);
        var leaderRequest = leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "unpaid", from, from, "việc nhà", null));

        signIn(CustomerScopeFixtures.ROLE_COACH, "HR_TEAM_VIEW");
        assertThat(employees.list(1, 50, null, null, null, null, null).items())
                .as("the direct report and the manager themself")
                .extracting(vn.vfl.crm.dto.nhanvien.NhanVienViews.NhanVien::id)
                .containsExactlyInAnyOrder(String.valueOf(staff), String.valueOf(coach));
        assertThat(employees.detail(String.valueOf(staff)).id()).isEqualTo(String.valueOf(staff));
        assertThatThrownBy(() -> employees.detail(String.valueOf(leader)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(404);

        assertThat(leave.danhSach(null, null, null, null, null)).extracting(NhanSuViews.DonNghi::id)
                .containsExactly(staffRequest.id());
        assertThat(leave.danhSach(String.valueOf(staff), null, null, null, null)).hasSize(1);
        assertThat(leave.choDuyet()).extracting(NhanSuViews.DonNghi::id).containsExactly(staffRequest.id());
        assertThatThrownBy(() -> leave.quyetDinh(leaderRequest.id(), new NhanSuViews.QuyetDinh("duyet", null)))
                .as("not their report").isInstanceOf(ProblemException.class).extracting("status").isIn(403, 404);
        assertThat(leave.quyetDinh(staffRequest.id(), new NhanSuViews.QuyetDinh("duyet", null)).trangThai())
                .isEqualTo("approved");

        signIn(CustomerScopeFixtures.ROLE_ACCOUNTANT);
        assertThatThrownBy(() -> employees.list(1, 50, null, null, null, null, null))
                .as("neither HR_VIEW nor a manager").isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test
    @DisplayName("half-day leave: morning and afternoon of one day, 0.5 day each, not on a multi-day request")
    void halfDayLeave() {
        signIn(CustomerScopeFixtures.ROLE_STAFF);
        String day = today.toString(); // the balance counts the current year
        var morning = leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "annual_paid", day, day, null, "morning"));
        assertThat(morning.soNgay()).isEqualTo(0.5);
        assertThat(morning.dayPart()).isEqualTo("morning");
        var afternoon = leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "unpaid", day, day, null, "afternoon"));
        assertThat(afternoon.dayPart()).as("the other half of the same day is free").isEqualTo("afternoon");
        assertThatThrownBy(() -> leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "unpaid", day, day, null, "morning")))
                .as("same half twice").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(409);
        assertThatThrownBy(() -> leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "unpaid", day, day, null, null)))
                .as("full day over two halves").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(409);
        assertThatThrownBy(() -> leave.taoDonPhep(new NhanSuViews.DonPhepInput(null, "unpaid", day,
                today.plusDays(1).toString(), null, "morning")))
                .as("half day on a two-day request").isInstanceOf(ProblemException.class)
                .extracting("errors").asString().contains("dayPart");
        assertThat(me.myLeave().balance().used() + me.myLeave().balance().remaining())
                .as("the pending morning counts 0.5 in the balance").isEqualTo(11.5);
    }

    @Test
    @DisplayName("shift template without a code gets one from its hours, unique in the club")
    void generatedShiftCode() {
        XepCaViews.Mau first = shifts.luuMau(null, new XepCaViews.LuuMau(String.valueOf(b1), null, "Sáng", "06:00",
                "14:00", false, 0));
        XepCaViews.Mau second = shifts.luuMau(null, new XepCaViews.LuuMau(String.valueOf(b1), "", "Sáng 2", "06:00",
                "14:00", false, 0));
        assertThat(first.ma()).isEqualTo("0600-1400");
        assertThat(second.ma()).isEqualTo("0600-1400-2");
    }

    /* ─────────────── helpers ─────────────── */

    private void signIn(int role, String... authorities) {
        TenantUserPrincipal p = world.principalWithAuthorities(TENANT, role, Set.of(authorities), b1);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void admin(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate(sql);
        }
    }

    private long number(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
