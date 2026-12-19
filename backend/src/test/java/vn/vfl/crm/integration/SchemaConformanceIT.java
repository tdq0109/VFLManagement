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
            /* SRS v2.1 SYS-15 (V38): hồ sơ hội viên có thêm Tạm khoá / Hết hạn, suy từ gói (trigger
               tg_memberships_dong_bo_hoi_vien). "cancelled" vẫn là trạng thái gói, không phải hồ sơ. */
            assertThat(def).contains("frozen").contains("expired").doesNotContain("cancelled");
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
            // cấp hợp đồng và phạm vi chương trình, V10 thêm catalog quyền tài khoản, V18 bảng
            // contract_documents cho PDF hợp đồng. V27.1 chatbot + v_lead_funnel, V28 quầy thu ngân /
            // lịch thông báo, V29 luật Lịch PT (pt_booking_policies), V30 danh mục mã quyền SRS v1.0,
            // V31 Lead 9 giai đoạn SRS v1.0, V32 hồ sơ khách SRS v1.0, V33 Lead Bán thêm + nhu cầu,
            // V34 huỷ phiếu thu có duyệt (payment_void_requests), V35 đợt C (biên nhận, hoàn tiền có
            // duyệt, duyệt giảm tay, hợp đồng 8 trạng thái).
            assertThat(versions).containsExactly(
                    "0", "0.1", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "27.1", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "60", "61", "62", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72", "73", "74", "75", "76", "77", "78", "79", "80", "81", "82", "83", "84", "85", "86", "87", "88", "90", "91", "92", "93");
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
                    // V23 KHAI hàm tạo công ty fn_khoi_tao_tenant: các INSERT vào bảng quyền nằm trong
                    // thân hàm, chỉ chạy khi quản trị nền tảng tạo công ty mới, và chỉ CHÉP quyền của công
                    // ty mẫu sang. Lúc migrate không cấp gì cho ai. Ngoại lệ ghi tên đích danh, không mở
                    // rộng theo mẫu: migration mới vẫn bị chặn như cũ.
                    if (file.getFileName().toString().equals("V23__tdq0109_lead_hr_tenant_admin.sql")) {
                        continue;
                    }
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
        @DisplayName("mọi mã quyền mã nguồn ĐANG đòi đều có trong catalog — quét từ source")
        void moiMaQuyenDangDoiDeuCoTrongCatalog() throws Exception {
            /* Vì sao bài test này tồn tại, khi đã có catalogCoversWhatTheCodeChecks() ngay dưới.

               Bài test dưới so catalog với một danh sách VIẾT TAY. Danh sách viết tay chỉ biết
               những mã mà ai đó nhớ thêm vào nó. Khi `DoiSoatService` (25/09) bắt đầu đòi
               `SETTINGS_MANAGE` — một mã không migration nào khai — bài test ấy vẫn xanh, và
               lỗi chỉ lộ ra ở lượt kiểm thử UI: một tài khoản giữ đủ 44/44 mã vẫn không mở
               được màn Đối soát.

               Bài test này SUY danh sách từ chính mã nguồn, nên nó đỏ ngay lần biên dịch đầu
               sau khi có ai đó đòi một mã chưa khai. Đây là lớp chặn thật; danh sách viết tay
               ở dưới giữ vai trò khác — nó ghi lại những mã mà dự án CAM KẾT phải có, kể cả
               khi tạm thời chưa chỗ nào gọi tới.

               Một mã không tồn tại trong catalog KHÔNG phải "bị hạn chế" mà là KHÔNG THỂ mở cho
               ai: không có dòng `permissions` thì không có gì để `app_role_permissions` trỏ tới. */
            java.util.Set<String> doiHoi = maQuyenTrongSource();
            assertThat(doiHoi)
                    .as("không quét được mã quyền nào từ source — regex đã hỏng, và một bài "
                            + "test luôn xanh vì không tìm thấy gì thì tệ hơn không có")
                    .hasSizeGreaterThan(20);

            java.util.Set<String> coTrongCatalog = new java.util.HashSet<>(
                    jdbcTemplate.queryForList("SELECT code FROM permissions", String.class));

            java.util.List<String> thieu = doiHoi.stream()
                    .filter(ma -> !coTrongCatalog.contains(ma))
                    .sorted()
                    .toList();

            assertThat(thieu)
                    .as("mã nguồn đòi những mã quyền này nhưng không migration nào khai chúng, "
                            + "nên hành động tương ứng không thể mở cho bất cứ ai")
                    .isEmpty();
        }

        /**
         * Quét mã quyền từ {@code src/main/java}.
         *
         * <p>Bốn hình dạng gọi, vì mã quyền vào phép kiểm theo bốn đường khác nhau:
         *
         * <ul>
         *   <li>{@code hasAuthority('X')} trong {@code @PreAuthorize}</li>
         *   <li>{@code requirePermission(..., "X", ...)} và {@code hasPermission(..., "X", ...)}</li>
         *   <li>hằng số {@code PERM_*} / {@code QUYEN_*}</li>
         *   <li>danh sách {@code List.of("A", "B")} gán cho một hằng số {@code PERM_*}/{@code QUYEN*}
         *       — hình dạng mà {@code QuyenHopDong} dùng, và đúng hình dạng mà bản đầu của bài
         *       test này bỏ sót</li>
         * </ul>
         */
        private static java.util.Set<String> maQuyenTrongSource() throws java.io.IOException {
            java.util.Set<String> ra = new java.util.TreeSet<>();
            java.nio.file.Path root = java.nio.file.Path.of("src/main/java");
            assertThat(java.nio.file.Files.isDirectory(root)).isTrue();

            /* Chỉ nhận mã nằm TRONG dấu nháy. Bản đầu quét mọi định danh chữ hoa của biểu thức
               bên phải dấu `=`, nên nó bắt cả `PERM_APPLY` ở
               `PERM_APPLY = ChangeRequestService.PERM_APPLY;` — một TÊN hằng Java, không phải
               một mã quyền. Mã quyền thật luôn xuất hiện dưới dạng chuỗi ở đâu đó. */
            java.util.regex.Pattern MA =
                    java.util.regex.Pattern.compile("\"([A-Z][A-Z0-9_]{2,})\"");
            java.util.List<java.util.regex.Pattern> khuon = java.util.List.of(
                    java.util.regex.Pattern.compile("hasAuthority\\('([A-Z][A-Z0-9_]{2,})'\\)"),
                    java.util.regex.Pattern.compile(
                            "(?:require|has)Permission\\([^;]*?\"([A-Z][A-Z0-9_]{2,})\""),
                    java.util.regex.Pattern.compile(
                            "(?:PERM|QUYEN)[A-Za-z_]*\\s*=\\s*([^;]*);",
                            java.util.regex.Pattern.DOTALL));

            try (var files = java.nio.file.Files.walk(root)) {
                for (java.nio.file.Path f : files.filter(x -> x.toString().endsWith(".java")).toList()) {
                    // Bỏ chú thích: các file này bàn về mã quyền rất nhiều, kể cả mã đã bỏ.
                    String src = java.nio.file.Files.readString(f)
                            .replaceAll("(?s)/\\*.*?\\*/", " ")
                            .replaceAll("(?m)//.*$", " ");
                    /* Hai khuôn đầu bắt ĐÚNG một mã ở nhóm 1 — lấy thẳng.

                       Khuôn thứ ba bắt cả biểu thức bên phải dấu `=`, có thể là một chuỗi đơn
                       hoặc một `List.of("A", "B")`, nên phải quét chuỗi bên trong nó. Quét theo
                       MA (đòi dấu nháy) chứ không theo mọi định danh chữ hoa: bản đầu làm thế
                       và bắt cả `PERM_APPLY` ở `PERM_APPLY = ChangeRequestService.PERM_APPLY;`. */
                    for (int i = 0; i < khuon.size(); i++) {
                        var m = khuon.get(i).matcher(src);
                        while (m.find()) {
                            if (i < 2) {
                                ra.add(m.group(1));
                            } else {
                                var trong = MA.matcher(m.group(1));
                                while (trong.find()) {
                                    ra.add(trong.group(1));
                                }
                            }
                        }
                    }
                }
            }
            /* Mã KHÔNG phải quyền nhưng khớp hình dạng, loại ra tường minh. `TENANT`/`BRANCH` là
               ScopeLevel; `NOT_READY`/`POLICY_NOT_CONFIGURED` là mã lỗi. Danh sách này phải
               ngắn — dài ra là dấu hiệu regex đang bắt quá rộng. */
            ra.removeAll(java.util.Set.of("TENANT", "BRANCH", "NOT_READY",
                    "POLICY_NOT_CONFIGURED", "MANUAL_MEMBERSHIP_DISABLED"));
            return ra;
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
