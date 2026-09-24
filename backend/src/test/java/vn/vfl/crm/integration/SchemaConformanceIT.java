package vn.vfl.crm.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.vfl.crm.support.RequiresTestDatabase;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-13: the database objects every earlier ticket <em>claimed</em> to rely on actually exist.
 *
 * <p>BE-02 through BE-12 each justified a design decision by pointing at a constraint or index
 * — "a retried apply collides on {@code (tenant_id, idempotency_key)}", "{@code ck_members_1}
 * forbids a package state on a member profile", "{@code ck_usage_ledger_3} makes a consume
 * entry negative". None of those could be checked, because no migrated database existed. Each
 * assertion here corresponds to a specific claim in a specific handoff; if one fails, that
 * handoff's reasoning was wrong.
 */
@RequiresTestDatabase
@DisplayName("BE-13: schema conformance against the claims made in earlier handoffs")
class SchemaConformanceIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private boolean checkExists(String table, String constraint) {
        Boolean found = jdbcTemplate.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM pg_constraint c
                                 JOIN pg_class t ON t.oid = c.conrelid
                               WHERE t.relname = ? AND c.conname = ? AND c.contype = 'c')
                """, Boolean.class, table, constraint);
        return Boolean.TRUE.equals(found);
    }

    private boolean uniqueOn(String table, String... columns) {
        List<String> defs = jdbcTemplate.queryForList(
                "SELECT indexdef FROM pg_indexes WHERE schemaname='public' AND tablename = ?",
                String.class, table);
        return defs.stream().anyMatch(def -> {
            if (!def.contains("UNIQUE")) {
                return false;
            }
            for (String col : columns) {
                if (!def.matches(".*\\b" + col + "\\b.*")) {
                    return false;
                }
            }
            return true;
        });
    }

    @Nested
    @DisplayName("Idempotency backstops")
    class Idempotency {

        @Test
        @DisplayName("BE-05: a grant is unique on (tenant_id, order_item_id, instance_no)")
        void grantNaturalKey() {
            assertThat(uniqueOn("memberships", "tenant_id", "order_item_id", "instance_no")).isTrue();
        }

        @Test
        @DisplayName("BE-07/BE-10A: usage_ledger is unique on (tenant_id, idempotency_key)")
        void ledgerKey() {
            assertThat(uniqueOn("usage_ledger", "tenant_id", "idempotency_key")).isTrue();
        }

        @Test
        @DisplayName("BE-11: access_visits is unique on (tenant_id, idempotency_key)")
        void visitKey() {
            // This is what makes two simultaneous scans collide instead of both inserting.
            assertThat(uniqueOn("access_visits", "tenant_id", "idempotency_key")).isTrue();
        }

        @Test
        @DisplayName("BE-08: one compensating change per freeze — (tenant_id, freeze_id)")
        void freezeCompensationIsUnique() {
            assertThat(uniqueOn("membership_changes", "tenant_id", "freeze_id")).isTrue();
        }

        @Test
        @DisplayName("BE-09: change requests are unique on (tenant_id, idempotency_key)")
        void changeRequestKey() {
            assertThat(uniqueOn("membership_change_requests", "tenant_id", "idempotency_key")).isTrue();
        }

        @Test
        @DisplayName("BE-03: one member per customer — (tenant_id, customer_id)")
        void oneMemberPerCustomer() {
            assertThat(uniqueOn("members", "tenant_id", "customer_id")).isTrue();
        }

        @Test
        @DisplayName("BE-03: member code is unique per tenant, phone is NOT unique")
        void memberCodeUniquePhoneNot() {
            assertThat(uniqueOn("members", "tenant_id", "member_code")).isTrue();
            // Two people may share a phone; making it unique would break families.
            assertThat(uniqueOn("customers", "phone")).isFalse();
        }

        @Test
        @DisplayName("BE-10B: one participant seat per (membership, customer, valid_from)")
        void participantSeatIsUnique() {
            assertThat(uniqueOn("membership_participants",
                    "tenant_id", "membership_id", "customer_id", "valid_from")).isTrue();
        }
    }

    @Nested
    @DisplayName("Domain constraints")
    class DomainChecks {

        @Test
        @DisplayName("BE-03: ck_members_1 confines member status to active/blocked/archived")
        void memberStatusDomain() {
            assertThat(checkExists("members", "ck_members_1")).isTrue();
            String def = jdbcTemplate.queryForObject("""
                    SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c
                      JOIN pg_class t ON t.oid = c.conrelid
                    WHERE t.relname = 'members' AND c.conname = 'ck_members_1'
                    """, String.class);
            assertThat(def).contains("active").contains("blocked").contains("archived");
            // The package states the pre-BE-03 code tried to write must NOT be accepted here.
            assertThat(def).doesNotContain("frozen").doesNotContain("expired").doesNotContain("cancelled");
        }

        @Test
        @DisplayName("BE-07/BE-11: ledger entry types and sign rules")
        void ledgerRules() {
            assertThat(checkExists("usage_ledger", "ck_usage_ledger_1")).isTrue(); // delta <> 0
            assertThat(checkExists("usage_ledger", "ck_usage_ledger_2")).isTrue(); // entry_type domain
            assertThat(checkExists("usage_ledger", "ck_usage_ledger_3")).isTrue(); // consume < 0
            assertThat(checkExists("usage_ledger", "ck_usage_ledger_4")).isTrue(); // grant/bonus > 0

            String types = jdbcTemplate.queryForObject("""
                    SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c
                      JOIN pg_class t ON t.oid = c.conrelid
                    WHERE t.relname = 'usage_ledger' AND c.conname = 'ck_usage_ledger_2'
                    """, String.class);
            // BE-07 recorded that there is no reserve/release entry type; a hold lives on
            // bookings.reserved_units instead.
            assertThat(types).contains("grant").contains("consume").contains("reversal")
                    .contains("adjustment").contains("bonus");
            assertThat(types).doesNotContain("reserve").doesNotContain("release");
        }

        @Test
        @DisplayName("BE-08: freeze status domain has no 'pending'")
        void freezeStatusDomain() {
            String def = jdbcTemplate.queryForObject("""
                    SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c
                      JOIN pg_class t ON t.oid = c.conrelid
                    WHERE t.relname = 'membership_freezes' AND c.conname = 'ck_membership_freezes_2'
                    """, String.class);
            assertThat(def).contains("requested").contains("approved")
                    .contains("rejected").contains("cancelled");
            // The pre-BE-08 code wrote 'pending', which this rejects.
            assertThat(def).doesNotContain("pending");
        }

        @Test
        @DisplayName("BE-09/BE-10A: 'applied' is inseparable from a real change row")
        void appliedRequiresAChange() {
            assertThat(checkExists("membership_change_requests", "ck_v2_membership_change_requests_5"))
                    .isTrue();
            String def = jdbcTemplate.queryForObject("""
                    SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c
                      JOIN pg_class t ON t.oid = c.conrelid
                    WHERE t.relname = 'membership_change_requests'
                      AND c.conname = 'ck_v2_membership_change_requests_5'
                    """, String.class);
            // This is what makes a fake 'applied' unrepresentable.
            assertThat(def).contains("applied_change_id").contains("applied_at");
        }

        @Test
        @DisplayName("BE-11: access_visits cannot be checked out before checked in")
        void visitWindowIsSane() {
            assertThat(checkExists("access_visits", "ck_access_visits_1")).isTrue();
        }

        @Test
        @DisplayName("BE-11: an attempt is allowed or denied, nothing else")
        void attemptResultDomain() {
            assertThat(checkExists("access_attempts", "ck_access_attempts_1")).isTrue();
        }

        @Test
        @DisplayName("BE-05: a bearer participant has no customer, a named one must")
        void bearerRule() {
            assertThat(checkExists("membership_participants", "ck_membership_participants_1")).isTrue();
        }

        @Test
        @DisplayName("BE-12: assignment role domain and window")
        void assignmentRules() {
            assertThat(checkExists("membership_staff_assignments",
                    "ck_membership_staff_assignments_1")).isTrue();
            assertThat(checkExists("membership_staff_assignments",
                    "ck_membership_staff_assignments_2")).isTrue();
        }

        @Test
        @DisplayName("BE-10D: renewal opportunities must name their source package")
        void renewalNeedsSource() {
            assertThat(checkExists("leads", "ck_v2_lead_source")).isTrue();
        }

        @Test
        @DisplayName("BE-05: only confirmed orders exist to grant from")
        void orderStatusDomain() {
            String def = jdbcTemplate.queryForObject("""
                    SELECT pg_get_constraintdef(c.oid) FROM pg_constraint c
                      JOIN pg_class t ON t.oid = c.conrelid
                    WHERE t.relname = 'orders' AND c.conname = 'ck_orders_2'
                    """, String.class);
            assertThat(def).contains("draft").contains("confirmed").contains("cancelled");
        }
    }

    @Nested
    @DisplayName("Append-only guarantees")
    class AppendOnly {

        @Test
        @DisplayName("BE-07: the runtime role cannot UPDATE the usage ledger")
        void ledgerIsAppendOnlyForTheApp() {
            // SECTION B revokes UPDATE on the append-only sources from crm_app. A correction
            // has to be a new reversal row, which is what BE-07 built.
            Boolean canUpdate = jdbcTemplate.queryForObject("""
                    SELECT has_table_privilege('crm_app', 'public.usage_ledger', 'UPDATE')
                    """, Boolean.class);
            assertThat(canUpdate).isFalse();
        }

        @Test
        @DisplayName("BE-02/BE-03: the runtime role cannot UPDATE audit logs")
        void auditIsAppendOnlyForTheApp() {
            Boolean canUpdate = jdbcTemplate.queryForObject("""
                    SELECT has_table_privilege('crm_app', 'public.audit_logs', 'UPDATE')
                    """, Boolean.class);
            assertThat(canUpdate).isFalse();
        }

        @Test
        @DisplayName("the runtime role cannot write the tenants table")
        void tenantsAreAdminProvisioned() {
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT has_table_privilege('crm_app', 'public.tenants', 'INSERT')",
                    Boolean.class)).isFalse();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT has_table_privilege('crm_app', 'public.tenants', 'SELECT')",
                    Boolean.class)).isTrue();
        }
    }

    @Nested
    @DisplayName("Migration state")
    class MigrationState {

        @Test
        @DisplayName("the whole chain applied and is recorded")
        void migrationChainApplied() {
            List<String> versions = jdbcTemplate.queryForList(
                    "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank",
                    String.class);
            // V6 bù schema nhánh tdq0109, V7 bổ sung catalog quyền, V8 thêm nguồn giảm giá
            // cấp hợp đồng và phạm vi chương trình, V10 thêm catalog quyền tài khoản.
            assertThat(versions).containsExactly(
                    "0", "0.1", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14");
        }

        @Test
        @DisplayName("BE-03: V3 added ck_members_1 because the data was clean")
        void membersReconciliationLandedCleanly() {
            assertThat(checkExists("members", "ck_members_1")).isTrue();
            // A clean run adds the constraint and quarantines nothing.
            Integer quarantined = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM members_status_quarantine", Integer.class);
            assertThat(quarantined).isZero();
        }

        @Test
        @DisplayName("no migration grants a permission to anybody")
        void migrationsGrantNothing() throws Exception {
            // The real protection, now that V4/V5 put the vocabulary in place.
            //
            // `permissions` is global: a code existing there says the system knows the word.
            // Reach comes from app_role_permissions and from where a role is assigned, both of
            // which are per-tenant decisions. A migration that granted would decide policy for
            // every tenant at once, silently, as a side effect of a deploy — which is exactly
            // what P06 is still open about.
            //
            // Checked against the migration FILES rather than the database, so seeded demo data
            // or a locally created admin cannot make it pass or fail by accident.
            java.nio.file.Path dir = java.nio.file.Path.of("src/main/resources/db/migration");
            assertThat(java.nio.file.Files.isDirectory(dir)).isTrue();

            List<String> offenders = new java.util.ArrayList<>();
            try (var files = java.nio.file.Files.list(dir)) {
                for (java.nio.file.Path file : files.toList()) {
                    String sql = java.nio.file.Files.readString(file).toLowerCase();
                    // Strip line comments: the files discuss these tables at length on purpose.
                    String code = sql.replaceAll("(?m)^\\s*--.*$", "");
                    for (String table : new String[]{"app_role_permissions", "tenant_user_roles",
                            "user_branch_roles"}) {
                        if (code.matches("(?s).*insert\\s+into\\s+" + table + ".*")) {
                            offenders.add(file.getFileName() + " -> " + table);
                        }
                    }
                }
            }

            assertThat(offenders)
                    .as("a migration must not grant permissions; that belongs in a data script "
                            + "the project owner runs deliberately")
                    .isEmpty();
        }

        @Test
        @DisplayName("the catalog covers every code the application checks")
        void catalogCoversWhatTheCodeChecks() {
            // Before V5 the application checked 24 codes against a table holding 8. The other
            // 16 could never be granted, so those actions were unreachable rather than
            // restricted — a refusal nobody could lift.
            List<String> codes = jdbcTemplate.queryForList(
                    "SELECT code FROM permissions", String.class);

            assertThat(codes).contains(
                    "CUSTOMER_READ", "CUSTOMER_WRITE", "CUSTOMER_CREATE",
                    "CUSTOMER_READ_ASSIGNED", "CUSTOMER_WRITE_ASSIGNED", "CUSTOMER_LOOKUP",
                    "MEMBER_VIEW", "MEMBER_MANAGE",
                    "SALES_WRITE", "ORDER_CREATE", "FINANCE_WRITE",
                    "ACCESS_CHECKIN", "ACCESS_MANAGE",
                    "CRM_READ", "CRM_WRITE",
                    "BRANCH_MANAGE", "CATALOG_MANAGE", "HR_MANAGE",
                    "MEMBERSHIP_USAGE_READ", "MEMBERSHIP_USAGE_ADJUST",
                    "MEMBERSHIP_CHANGE_APPROVE", "MEMBERSHIP_CHANGE_APPLY",
                    "MEMBER_CONTACT_READ", "MEMBER_FINANCE_READ",
                    // V10: màn Tài khoản. Ba mã, không phải một — gán vai trò là mã duy nhất
                    // tạo ra được quyền mới, nên nó phải tách khỏi việc mở tài khoản.
                    "ACCOUNT_VIEW", "ACCOUNT_MANAGE", "ACCOUNT_ROLE_ASSIGN");
        }

        @Test
        @DisplayName("V7 closes the MEMBER_VIEW / MEMBER_MANAGE gap for real, not via a fixture")
        void memberCodesComeFromAMigrationNotATestFixture() {
            // Before V7 these two were checked by eight production services
            // (MemberScopeResolver.PERM_VIEW/PERM_MANAGE, MembershipGrantService,
            // ChangeRequestService, MembershipActivationService, MembershipPackageService,
            // MembershipStaffAssignmentService, MembershipManagementQueryService,
            // MembershipFreezeService) and declared by NO migration. They lived only in
            // db/seed/V999__mock_seed_data.sql — which Flyway never runs, its locations being
            // classpath:db/migration — and in CustomerScopeFixtures.seedMemberPermissions().
            //
            // So on a real database no role could hold them and the whole membership module
            // could only refuse. And catalogCoversWhatTheCodeChecks() above passed only when
            // CustomerScopeIT happened to run first and insert them: a test that depended on
            // execution order, not on the schema being right.
            //
            // Asserting against the migration FILES, not the table, is the point: a fixture
            // cannot make this pass.
            java.nio.file.Path dir = java.nio.file.Path.of("src/main/resources/db/migration");
            String allSql;
            try (var files = java.nio.file.Files.list(dir)) {
                StringBuilder sb = new StringBuilder();
                for (java.nio.file.Path f : files.toList()) {
                    sb.append(java.nio.file.Files.readString(f)).append(System.lineSeparator());
                }
                allSql = sb.toString().replaceAll("(?m)^\s*--.*$", "");
            } catch (java.io.IOException e) {
                throw new AssertionError("cannot read migrations", e);
            }

            assertThat(allSql).contains("'MEMBER_VIEW'");
            assertThat(allSql).contains("'MEMBER_MANAGE'");
        }

        @Test
        @DisplayName("the contract and promotion codes are declared too")
        void contractAndPromotionCodesAreInTheCatalog() {
            List<String> codes = jdbcTemplate.queryForList(
                    "SELECT code FROM permissions", String.class);

            assertThat(codes).contains(
                    "PROMOTION_READ", "PROMOTION_APPLY", "PROMOTION_MANAGE",
                    "CONTRACT_DISCOUNT_MANUAL",
                    "PAYMENT_COLLECT", "PAYMENT_CONFIRM",
                    "LEAD_VIEW", "LEAD_CREATE", "LEAD_ASSIGN",
                    "PRODUCT_VIEW", "PRODUCT_MANAGE", "PRODUCT_SET_FLOOR");

            // CONTRACT_READ / CONTRACT_WRITE / CONTRACT_COMPLETE are deliberately absent: no
            // endpoint checks them yet, and a code nothing checks is dead vocabulary that makes
            // the permission model look more complete than it is. See D-SPEC-06.
            assertThat(codes).doesNotContain(
                    "CONTRACT_READ", "CONTRACT_WRITE", "CONTRACT_COMPLETE");
        }
    }
}
