package vn.vfl.crm.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MemberRepository;
import vn.vfl.crm.support.RequiresTestDatabase;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * BE-13 follow-up: the search queries execute against real PostgreSQL.
 *
 * <p>These exist because {@code GET /api/v1/memberships} returned 500 for every unfiltered
 * list. {@code CONCAT('%', :search, '%')} with a null {@code :search} sends an untyped null;
 * PostgreSQL cannot then resolve {@code '%' || $1 || '%'}, because {@code ||} is overloaded
 * for text, bytea and arrays, so it picks bytea and the statement dies with
 * {@code function lower(bytea) does not exist}.
 *
 * <p>The failure is at statement-preparation time, so it needs no fixture data at all — an
 * empty result set is a pass and a malformed statement is a failure. That is also why the
 * whole unit-test suite missed it: a mocked repository never prepares a statement, and this
 * query's SQL had never once reached a database.
 *
 * <p>{@code @Transactional} keeps each case on one connection and rolls back after it.
 */
@RequiresTestDatabase
@DisplayName("BE-13: search queries run on real PostgreSQL")
@Transactional
class SearchQueryIT {

    private static final long TENANT = 1L;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ContractRepository contractRepository;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    // ── Accent-insensitive search (V79 vfl_fold) ──────────────────────────

    @Test
    @DisplayName("vfl_fold strips Vietnamese marks in upper, lower and decomposed form")
    void foldStripsVietnameseMarks() {
        Object[] row = (Object[]) em.createNativeQuery("""
                select vfl_fold('Nguyễn Văn Ấn'), vfl_fold('ĐẶNG THỊ HƯƠNG'),
                       vfl_fold(normalize('Lê Thùy', NFD)), vfl_fold(null) is null
                """).getSingleResult();
        assertThat(row[0]).isEqualTo("nguyen van an");
        assertThat(row[1]).isEqualTo("dang thi huong");
        assertThat(row[2]).isEqualTo("le thuy");
        assertThat(row[3]).isEqualTo(true);
    }

    @Test
    @DisplayName("vfl_fold is callable from JPQL and matches a plain-letter search term")
    void foldWorksInJpql() {
        Boolean matched = em.createQuery(
                        "select vfl_fold('Trần Đức Mạnh') like vfl_fold(concat('%', :q, '%'))", Boolean.class)
                .setParameter("q", "duc manh")
                .getSingleResult();
        assertThat(matched).isTrue();
    }

    @Test
    @DisplayName("member search with no search term (the 500 in production)")
    void memberSearchWithNullTerm() {
        assertThatCode(() -> memberRepository.search(
                TENANT, null, null, null, PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("member search with a term still works")
    void memberSearchWithTerm() {
        assertThatCode(() -> memberRepository.search(
                TENANT, "nguyen", null, null, PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("member search combining a null term with a status and a branch scope")
    void memberSearchNullTermWithOtherFilters() {
        // The branch-scoped path is a different SQL shape (it adds the EXISTS subquery), so a
        // cast that fixed only the simple case would slip through.
        assertThatCode(() -> memberRepository.search(
                TENANT, null, "active", List.of(1L, 2L), PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("member search with a term and a branch scope")
    void memberSearchTermWithBranchScope() {
        assertThatCode(() -> memberRepository.search(
                TENANT, "0901", "active", List.of(1L), PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("customer search with a null term")
    void customerSearchWithNullTerm() {
        // Same CONCAT shape, same untyped-null hazard.
        assertThatCode(() -> customerRepository.search(
                TENANT, null, PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("customer search with a term")
    void customerSearchWithTerm() {
        assertThatCode(() -> customerRepository.search(
                TENANT, "an", PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
    }

    // ── Bộ lọc thêm 04/11/2026 ────────────────────────────────────────────

    @Test
    @DisplayName("member search: every package-state filter, with and without a package type")
    void memberSearchPackageFilters() {
        var bayGio = java.time.OffsetDateTime.now();
        for (String goi : new String[] {null, "dang-dung", "bao-luu", "cho-kich-hoat", "sap-het-han", "het-buoi", "chua-co-goi"}) {
            for (String loai : new String[] {null, "membership", "pt_package"}) {
                assertThatCode(() -> memberRepository.search(
                        TENANT, null, null, List.of(1L), goi, loai, bayGio, bayGio.plusDays(30),
                        bayGio.minusYears(1), bayGio.plusDays(1), PageRequest.of(0, 20)))
                        .as("goi=%s loai=%s", goi, loai)
                        .doesNotThrowAnyException();
            }
        }
    }

    @Test
    @DisplayName("member search: package filter with no branch scope and a search term")
    void memberSearchPackageFilterTenantWide() {
        var bayGio = java.time.OffsetDateTime.now();
        assertThatCode(() -> memberRepository.search(
                TENANT, "an", "active", null, "sap-het-han", "pt_package", bayGio, bayGio.plusDays(30),
                MemberRepository.MOC_DAU, MemberRepository.MOC_CUOI, PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("customer search in reach: every filter, alone and combined")
    void customerSearchInReachFilters() {
        var tu = java.time.OffsetDateTime.now().minusYears(1);
        var den = java.time.OffsetDateTime.now().plusDays(1);
        assertThatCode(() -> customerRepository.searchInReach(
                TENANT, true, List.of(-1L), List.of(-1L), null, PageRequest.of(0, 20)))
                .doesNotThrowAnyException();
        for (String hoiVien : new String[] {null, "co", "chua"}) {
            for (String sdt : new String[] {null, "co", "thieu"}) {
                assertThatCode(() -> customerRepository.searchInReach(
                        TENANT, false, List.of(1L, 2L), List.of(-1L), "an", 1L, hoiVien, 1L, sdt, tu, den,
                        PageRequest.of(0, 20)))
                        .as("hoiVien=%s sdt=%s", hoiVien, sdt)
                        .doesNotThrowAnyException();
            }
        }
    }

    @Test
    @DisplayName("contract list (native SQL): every date basis, time window, payment state and combination")
    void contractListFilters() {
        for (String theo : new String[] {"lap", "ban", "ky", "kich-hoat"}) {
            for (String thanhToan : new String[] {"", "chua-thu", "con-no", "da-du"}) {
                assertThatCode(() -> contractRepository.timKiem(
                        TENANT, false, List.of(1L, 2L), "", 0L, "", "%%", theo, true,
                        "2026-01-01", "2026-12-31", 1320, 360, "pt_package", 1L, thanhToan, PageRequest.of(0, 20)))
                        .as("theo=%s thanhToan=%s", theo, thanhToan)
                        .doesNotThrowAnyException();
            }
        }
        assertThatCode(() -> contractRepository.timKiem(
                TENANT, true, List.of(-1L), "completed", 1L, "an", "%an%", "lap", false,
                "1900-01-01", "9999-12-31", 0, 1439, "", 0L, "", PageRequest.of(1, 20)))
                .doesNotThrowAnyException();
    }
}
