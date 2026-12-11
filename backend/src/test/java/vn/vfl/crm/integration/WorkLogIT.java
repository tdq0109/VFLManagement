package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.worklog.WorkLogViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.worklog.WorkLogService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Daily work log and daily plan on the real schema with RLS (V83). */
@RequiresTestDatabase
@DisplayName("Work log and daily plan: draft, submit, carry-over tasks, own tasks only, team view")
class WorkLogIT {

    private static final long TENANT = 990L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private WorkLogService service;

    private CustomerScopeFixtures world;
    private long b1;
    private LocalDate today;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        cleanup();
        world.seedWorld(TENANT, "t990");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        today = LocalDate.now(VN);
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        admin("DELETE FROM daily_tasks WHERE tenant_id = " + TENANT);
        admin("DELETE FROM work_logs WHERE tenant_id = " + TENANT);
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("a log is saved as a draft, needs text to submit, and stays submitted when saved again")
    void logLifecycle() {
        signIn(CustomerScopeFixtures.ROLE_STAFF);
        assertThat(service.myLog(null).status()).isEqualTo("none");

        assertThatThrownBy(() -> service.submitLog(new WorkLogViews.SubmitInput(today.toString())))
                .as("nothing written yet").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);

        var draft = service.saveLog(new WorkLogViews.WorkLogInput(today.toString(), "  Tư vấn 3 khách  ", null));
        assertThat(draft.status()).isEqualTo("draft");
        assertThat(draft.workDone()).isEqualTo("Tư vấn 3 khách");

        var sent = service.submitLog(new WorkLogViews.SubmitInput(today.toString()));
        assertThat(sent.status()).isEqualTo("submitted");
        assertThat(sent.submittedAt()).isNotNull();

        var again = service.saveLog(new WorkLogViews.WorkLogInput(today.toString(), "Tư vấn 4 khách", "Cần thêm brochure"));
        assertThat(again.status()).as("saving does not reopen a submitted log").isEqualTo("submitted");
        assertThat(service.myLog(today.toString()).workDone()).isEqualTo("Tư vấn 4 khách");

        assertThatThrownBy(() -> service.saveLog(new WorkLogViews.WorkLogInput(today.plusDays(1).toString(), "x", null)))
                .as("future day").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);
    }

    @Test
    @DisplayName("an overdue open task carries over to today; only its owner can change it")
    void planAndOwnership() {
        signIn(CustomerScopeFixtures.ROLE_STAFF);
        var late = service.addTask(new WorkLogViews.TaskInput("Gọi lại khách A", today.minusDays(2).toString()));
        service.addTask(new WorkLogViews.TaskInput("Dọn quầy", today.toString()));
        service.addTask(new WorkLogViews.TaskInput("Việc tuần sau", today.plusDays(5).toString()));
        assertThatThrownBy(() -> service.addTask(new WorkLogViews.TaskInput("   ", null)))
                .isInstanceOf(ProblemException.class).extracting("status").isEqualTo(400);

        var plan = service.myPlan();
        assertThat(plan.tasks()).extracting(WorkLogViews.TaskItem::content).containsExactly("Gọi lại khách A", "Dọn quầy");
        assertThat(plan.overdueCount()).isEqualTo(1);
        assertThat(plan.tasks().getFirst().overdue()).isTrue();

        signIn(CustomerScopeFixtures.ROLE_COACH);
        assertThatThrownBy(() -> service.setTaskDone(late.id(), true))
                .as("someone else's task").isInstanceOf(ProblemException.class).extracting("status").isEqualTo(404);
        assertThat(service.myPlan().tasks()).isEmpty();

        signIn(CustomerScopeFixtures.ROLE_STAFF);
        assertThat(service.setTaskDone(late.id(), true).done()).isTrue();
        var after = service.myPlan();
        assertThat(after.overdueCount()).isZero();
        assertThat(after.doneToday()).isEqualTo(1);
        assertThat(after.tasks()).extracting(WorkLogViews.TaskItem::content).containsExactly("Dọn quầy");
    }

    @Test
    @DisplayName("the team view needs HR_VIEW and shows who submitted and who has overdue tasks")
    void teamView() {
        signIn(CustomerScopeFixtures.ROLE_STAFF);
        service.saveLog(new WorkLogViews.WorkLogInput(today.toString(), "Làm việc", null));
        service.submitLog(new WorkLogViews.SubmitInput(today.toString()));
        service.addTask(new WorkLogViews.TaskInput("Việc trễ", today.minusDays(1).toString()));
        assertThatThrownBy(() -> service.team(String.valueOf(b1), null))
                .as("no HR_VIEW").isInstanceOf(org.springframework.security.access.AccessDeniedException.class);

        signIn(CustomerScopeFixtures.ROLE_ADMIN, "HR_VIEW");
        var team = service.team(String.valueOf(b1), today.toString());
        assertThat(team.submitted()).isEqualTo(1);
        assertThat(team.rows()).filteredOn(r -> r.status().equals("submitted")).singleElement()
                .satisfies(r -> {
                    assertThat(r.overdueCount()).isEqualTo(1);
                    assertThat(r.workDone()).isEqualTo("Làm việc");
                });
        assertThat(team.rows()).as("everyone of the club is listed, written or not")
                .anySatisfy(r -> assertThat(r.status()).isEqualTo("none"));

        signIn(CustomerScopeFixtures.ROLE_STAFF, "HR_VIEW");
        assertThatThrownBy(() -> service.team(String.valueOf(world.branch2(TENANT)), null))
                .as("club outside the caller's scope").isInstanceOf(ProblemException.class)
                .extracting("status").isEqualTo(403);
    }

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
}
