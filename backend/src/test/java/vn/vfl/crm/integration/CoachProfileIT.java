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
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** S-26: coach profile without teaching rates, work experience, and the pay-free coach card for booking. */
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
