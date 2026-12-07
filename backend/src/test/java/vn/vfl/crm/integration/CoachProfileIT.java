package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.hr.ProSkillService;
import vn.vfl.crm.service.lichpt.LichPtService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S-26: coach profile without teaching rates, work experience, and the pay-free coach card for booking.
 * S-13B: the coach week schedule carries club opening hours.
 */
@RequiresTestDatabase
@DisplayName("Coach profile (Pro Skill) and booking card")
class CoachProfileIT {

    private static final long TENANT = 969L;

    @Autowired private TenantFixtures tenants;
    @Autowired private ProSkillService proSkill;
    @Autowired private LichPtService lichPt;

    private CustomerScopeFixtures world;
    private String coach;
    private String staff;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        admin("DELETE FROM staff_pro_skills WHERE tenant_id = " + TENANT);
        admin("DELETE FROM branch_operating_hours WHERE tenant_id = " + TENANT);
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t969");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        coach = String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH));
        staff = String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        signIn(world.principalWithAuthorities(TENANT, CustomerScopeFixtures.ROLE_ADMIN,
                Set.of("HR_VIEW", "HR_MANAGE", "PAYROLL_VIEW")));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        admin("DELETE FROM staff_pro_skills WHERE tenant_id = " + TENANT);
        admin("DELETE FROM branch_operating_hours WHERE tenant_id = " + TENANT);
        world.removeWorld(TENANT);
    }

    private static NhanSuViews.ProSkillInput input(List<NhanSuViews.Experience> experience) {
        return new NhanSuViews.ProSkillInput(null, List.of(), List.of("Giảm mỡ"),
                List.of(new NhanSuViews.BangCap("NASM CPT", "NASM", "2020", "https://example.com/cpt.pdf")),
                new NhanSuViews.GioiThieu("Huấn luyện viên", "5", "Tiếng Việt", null, "Tập đúng trước, tập nặng sau",
                        List.of("Top PT 2024"), experience),
                null, null);
    }

    @Test
    @DisplayName("saving keeps work experience inside bio; the profile carries no rate even when one is stored")
    void experienceSavedWithoutRates() throws Exception {
        var saved = proSkill.luu(coach, input(List.of(
                new NhanSuViews.Experience("California Fitness", "PT", "2018", "2021"),
                new NhanSuViews.Experience("VFL", "PT Senior", "2021", null),
                new NhanSuViews.Experience(null, null, null, null))));
        assertThat(saved.gioiThieu().experience())
                .as("blank rows are dropped")
                .containsExactly(new NhanSuViews.Experience("California Fitness", "PT", "2018", "2021"),
                        new NhanSuViews.Experience("VFL", "PT Senior", "2021", null));

        admin("UPDATE staff_pro_skills SET rate_class = 300000, rate_sgt = 200000 WHERE tenant_id = " + TENANT);
        assertThat(proSkill.chiTiet(coach).gioiThieu().experience()).hasSize(2);
        assertThat(NhanSuViews.ProSkill.class.getRecordComponents())
                .extracting(c -> c.getName())
                .doesNotContain("donGiaLop", "donGiaSgt");
    }

    @Test
    @DisplayName("experience: place required, 4-digit years, end not before start")
    void experienceValidated() {
        assertThatThrownBy(() -> proSkill.luu(coach, input(List.of(
                new NhanSuViews.Experience(null, "PT", "2018", null),
                new NhanSuViews.Experience("Gym", "PT", "18", null),
                new NhanSuViews.Experience("Gym", "PT", "2020", "2019")))))
                .isInstanceOfSatisfying(ProblemException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(400);
                    assertThat(e.getErrors()).containsKeys("gioiThieu.experience.0.place",
                            "gioiThieu.experience.1.fromYear", "gioiThieu.experience.2.toYear");
                });
    }

    @Test
    @DisplayName("booking card: profile fields, no file links; coach without profile; non-coach is 404")
    void bookingCard() {
        LichPtViews.CoachCard empty = lichPt.coachCard(coach);
        assertThat(empty.hasProfile()).isFalse();
        assertThat(empty.fullName()).isNotBlank();

        proSkill.luu(coach, input(List.of(new NhanSuViews.Experience("VFL", "PT Senior", "2021", null))));
        LichPtViews.CoachCard card = lichPt.coachCard(coach);
        assertThat(card.hasProfile()).isTrue();
        assertThat(card.title()).isEqualTo("Huấn luyện viên");
        assertThat(card.yearsOfExperience()).isEqualTo("5");
        assertThat(card.specialties()).containsExactly("Giảm mỡ");
        assertThat(card.certificates()).containsExactly(new LichPtViews.CoachCertificate("NASM CPT", "NASM", "2020"));
        assertThat(card.experience()).containsExactly(new LichPtViews.CoachExperience("VFL", "PT Senior", "2021", null));
        assertThat(card.philosophy()).isEqualTo("Tập đúng trước, tập nặng sau");

        assertThatThrownBy(() -> lichPt.coachCard(staff))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.getStatus()).isEqualTo(404));
        assertThatThrownBy(() -> lichPt.coachCard("abc"))
                .isInstanceOfSatisfying(ProblemException.class, e -> assertThat(e.getStatus()).isEqualTo(404));
    }

    @Test
    @DisplayName("week schedule: opening hours per day of the chosen club, closed days flagged, undeclared days left out")
    void weekScheduleOpeningHours() throws Exception {
        long club = world.branch1(TENANT);
        admin("INSERT INTO branch_operating_hours (tenant_id, branch_id, day_of_week, opens_at, closes_at) VALUES ("
                + TENANT + ", " + club + ", 1, '06:00', '22:00')");
        admin("INSERT INTO branch_operating_hours (tenant_id, branch_id, day_of_week, is_closed) VALUES ("
                + TENANT + ", " + club + ", 2, true)");

        /* Mon 07/12/2026 .. Wed 09/12/2026: Wednesday has no declared hours. */
        LichPtViews.Lich week = lichPt.lich("2026-12-07", "2026-12-09", String.valueOf(club), null);
        assertThat(week.openingHours()).hasSize(2);
        LichPtViews.OpeningHours monday = week.openingHours().get(0);
        assertThat(monday.date()).isEqualTo("2026-12-07");
        assertThat(monday.closed()).isFalse();
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        assertThat(Instant.parse(monday.opensAt()))
                .isEqualTo(LocalDate.of(2026, 12, 7).atTime(6, 0).atZone(zone).toInstant());
        assertThat(Instant.parse(monday.closesAt()))
                .isEqualTo(LocalDate.of(2026, 12, 7).atTime(22, 0).atZone(zone).toInstant());
        LichPtViews.OpeningHours tuesday = week.openingHours().get(1);
        assertThat(tuesday.date()).isEqualTo("2026-12-08");
        assertThat(tuesday.closed()).isTrue();
        assertThat(tuesday.opensAt()).isNull();
    }

    private void signIn(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void admin(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate(sql);
        }
    }
}
