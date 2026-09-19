package vn.vfl.crm.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MemberRepository;
import vn.vfl.crm.support.RequiresTestDatabase;

import java.util.List;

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
}
