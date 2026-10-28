package vn.vfl.crm.service.hoivien;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.vfl.crm.dto.hoivien.MemberStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-03: the member profile has exactly three states that staff set by hand.
 *
 * <p>SRS v2.1 SYS-15 (V38) adds two more — {@code frozen} / {@code expired} — that are DERIVED
 * from the packages by trigger and by JOB-18, never chosen on the member screen.
 *
 * <p>The pre-BE-03 service mapped {@code tam-dung}/{@code het-han}/{@code huy} onto
 * {@code frozen}/{@code expired}/{@code cancelled} and wrote them to {@code members.status},
 * which {@code ck_members_1} rejects. These tests pin that those package states can never be
 * produced from a member-profile slug again.
 */
class MemberStatusTest {

    @Nested
    @DisplayName("FE slug to DB value")
    class FromFeSlug {

        @Test
        void mapsTheThreeDomainSlugs() {
            assertThat(MemberStatus.fromFeSlug("dang-hoat-dong")).contains(MemberStatus.ACTIVE);
            assertThat(MemberStatus.fromFeSlug("bi-khoa")).contains(MemberStatus.BLOCKED);
            assertThat(MemberStatus.fromFeSlug("luu-tru")).contains(MemberStatus.ARCHIVED);
        }

        @Test
        void mapsTheDerivedSlugs() {
            assertThat(MemberStatus.fromFeSlug("tam-khoa")).contains(MemberStatus.FROZEN);
            assertThat(MemberStatus.fromFeSlug("het-han")).contains(MemberStatus.EXPIRED);
        }

        @ParameterizedTest(name = "retired package slug \"{0}\" is rejected")
        @ValueSource(strings = {"tam-dung", "huy"})
        void rejectsRetiredPackageSlugs(String slug) {
            assertThat(MemberStatus.fromFeSlug(slug)).isEmpty();
        }

        @ParameterizedTest(name = "raw DB value \"{0}\" is not an FE slug")
        @ValueSource(strings = {"frozen", "expired", "cancelled", "active", "blocked", "archived"})
        void doesNotAcceptDbValuesAsSlugs(String value) {
            assertThat(MemberStatus.fromFeSlug(value)).isEmpty();
        }

        @Test
        void rejectsNullAndGarbage() {
            assertThat(MemberStatus.fromFeSlug(null)).isEmpty();
            assertThat(MemberStatus.fromFeSlug("")).isEmpty();
            assertThat(MemberStatus.fromFeSlug("khong-ton-tai")).isEmpty();
        }
    }

    @Nested
    @DisplayName("DB value to FE slug")
    class FromDbValue {

        @Test
        void mapsTheThreeDomainValues() {
            assertThat(MemberStatus.fromDbValue("active")).contains(MemberStatus.ACTIVE);
            assertThat(MemberStatus.fromDbValue("blocked")).contains(MemberStatus.BLOCKED);
            assertThat(MemberStatus.fromDbValue("archived")).contains(MemberStatus.ARCHIVED);
            assertThat(MemberStatus.fromDbValue("frozen")).contains(MemberStatus.FROZEN);
            assertThat(MemberStatus.fromDbValue("expired")).contains(MemberStatus.EXPIRED);
        }

        @ParameterizedTest(name = "package state \"{0}\" is out of domain, not silently active")
        @ValueSource(strings = {"cancelled", "pending"})
        void reportsPackageStatesAsOutOfDomain(String value) {
            assertThat(MemberStatus.fromDbValue(value)).isEmpty();
        }
    }

    @Test
    @DisplayName("every DB value stays inside the ck_members_1 domain")
    void allDbValuesSatisfyTheCheckConstraint() {
        assertThat(java.util.Arrays.stream(MemberStatus.values()).map(MemberStatus::dbValue))
                .containsExactlyInAnyOrder("active", "frozen", "expired", "blocked", "archived");
    }

    @Test
    @DisplayName("blocking and archiving require a reason; reactivating does not")
    void reasonRequirement() {
        assertThat(MemberStatus.ACTIVE.requiresReason()).isFalse();
        assertThat(MemberStatus.BLOCKED.requiresReason()).isTrue();
        assertThat(MemberStatus.ARCHIVED.requiresReason()).isTrue();
        assertThat(MemberStatus.FROZEN.requiresReason()).isFalse();
        assertThat(MemberStatus.EXPIRED.requiresReason()).isFalse();
    }
}
