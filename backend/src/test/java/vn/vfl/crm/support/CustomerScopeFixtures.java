package vn.vfl.crm.support;

import org.springframework.stereotype.Component;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A complete two-tenant, two-branch world for the customer permission tests.
 *
 * <p>Seeded through a <strong>superuser</strong> connection: SECTION B sets FORCE ROW LEVEL
 * SECURITY, so even the schema owner is subject to the tenant policies, and {@code tenants} has
 * INSERT revoked from the runtime role. A tenant is provisioned out of band by an
 * administrator, and seeding this way mirrors that.
 *
 * <p>Ids are derived from the tenant id ({@code tenant*100 + n}) so both tenants can exist at
 * once with no collisions, and so a failing assertion names an id you can look up by hand.
 *
 * <p>Each tenant gets:
 * <ul>
 *   <li>two branches, B1 and B2;</li>
 *   <li>the six demo roles, with the same role→permission grants as
 *       {@code tools/demo_role_grants.sql} — if the two drift apart the tests stop describing
 *       the shipped configuration, so they are written to match deliberately;</li>
 *   <li>one user per role, each linked to an employee;</li>
 *   <li>two customers, one at each branch;</li>
 *   <li>one care assignment: the staff employee looks after the B1 customer.</li>
 * </ul>
 */
@Component
public class CustomerScopeFixtures {

    /** Role slots, offset from the tenant's id base. */
    public static final int ROLE_STAFF = 11;
    public static final int ROLE_LEADER = 12;
    public static final int ROLE_ACCOUNTANT = 13;
    public static final int ROLE_DIRECTOR = 14;
    public static final int ROLE_COACH = 15;
    public static final int ROLE_ADMIN = 16;

    private static final Map<Integer, String> ROLE_CODES = Map.of(
            ROLE_STAFF, "STAFF",
            ROLE_LEADER, "LEADER",
            ROLE_ACCOUNTANT, "ACCOUNTANT",
            ROLE_DIRECTOR, "DIRECTOR",
            ROLE_COACH, "COACH",
            ROLE_ADMIN, "ADMIN");

    /**
     * Role → customer permissions. Mirrors tools/demo_role_grants.sql exactly.
     *
     * <p>ADMIN is absent on purpose: it must reach nothing it was not granted, like any other
     * role. A test that ADMIN cannot read customers is only meaningful if ADMIN really holds
     * no customer permission here.
     */
    private static final Map<String, List<String>> ROLE_PERMISSIONS = Map.of(
            "STAFF", List.of("CUSTOMER_CREATE", "CUSTOMER_READ_ASSIGNED",
                    "CUSTOMER_WRITE_ASSIGNED", "CUSTOMER_LOOKUP"),
            "LEADER", List.of("CUSTOMER_CREATE", "CUSTOMER_READ", "CUSTOMER_WRITE",
                    "CUSTOMER_LOOKUP"),
            "ACCOUNTANT", List.of("CUSTOMER_READ"),
            "DIRECTOR", List.of("CUSTOMER_CREATE", "CUSTOMER_READ", "CUSTOMER_WRITE",
                    "CUSTOMER_LOOKUP"),
            "COACH", List.of("CUSTOMER_READ_ASSIGNED"),
            "ADMIN", List.of());

    private final TenantFixtures tenants;

    public CustomerScopeFixtures(TenantFixtures tenants) {
        this.tenants = tenants;
    }

    // ── id arithmetic ────────────────────────────────────────────────

    public long branch1(long tenantId) { return tenantId * 100 + 1; }
    public long branch2(long tenantId) { return tenantId * 100 + 2; }
    public long roleId(long tenantId, int slot) { return tenantId * 100 + slot; }
    public long userId(long tenantId, int slot) { return tenantId * 100 + slot + 10; }
    public long employeeId(long tenantId, int slot) { return tenantId * 100 + slot + 10; }
    /** Customer at branch 1 — the one the staff member is assigned to. */
    public long customerAtB1(long tenantId) { return tenantId * 100 + 31; }
    /** Customer at branch 2 — nobody is assigned to this one. */
    public long customerAtB2(long tenantId) { return tenantId * 100 + 32; }

    // ── seeding ──────────────────────────────────────────────────────

    public void seedWorld(long tenantId, String tenantCode) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO tenants (id, code, name, status, timezone, currency, settings)"
                    + " VALUES (" + tenantId + ", '" + tenantCode.toUpperCase() + "', 'Tenant " + tenantId
                    + "', 'active', 'Asia/Ho_Chi_Minh', 'VND', '{}') ON CONFLICT (id) DO NOTHING");

            for (int b = 1; b <= 2; b++) {
                st.executeUpdate("INSERT INTO branches (id, tenant_id, code, name, timezone, is_active)"
                        + " VALUES (" + (tenantId * 100 + b) + ", " + tenantId + ", '"
                        + tenantCode + "-b" + b + "', 'Branch " + b
                        + "', 'Asia/Ho_Chi_Minh', true) ON CONFLICT (id) DO NOTHING");
            }

            for (Map.Entry<Integer, String> role : ROLE_CODES.entrySet()) {
                long rid = roleId(tenantId, role.getKey());
                st.executeUpdate("INSERT INTO app_roles (id, tenant_id, code, name) VALUES ("
                        + rid + ", " + tenantId + ", '" + role.getValue() + "', '"
                        + role.getValue() + "') ON CONFLICT (id) DO NOTHING");

                for (String perm : ROLE_PERMISSIONS.getOrDefault(role.getValue(), List.of())) {
                    st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                            + " SELECT " + tenantId + ", " + rid + ", p.id FROM permissions p"
                            + " WHERE p.code = '" + perm + "'"
                            + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
                }

                long uid = userId(tenantId, role.getKey());
                long eid = employeeId(tenantId, role.getKey());
                st.executeUpdate("INSERT INTO employees (id, tenant_id, employee_code, home_branch_id,"
                        + " full_name, hire_date) VALUES (" + eid + ", " + tenantId + ", 'E"
                        + eid + "', " + branch1(tenantId) + ", '" + role.getValue() + " "
                        + tenantId + "', DATE '2025-01-01') ON CONFLICT (id) DO NOTHING");
                st.executeUpdate("INSERT INTO users (id, tenant_id, login, is_active, employee_id)"
                        + " VALUES (" + uid + ", " + tenantId + ", '" + role.getValue().toLowerCase()
                        + "-" + tenantId + "', true, " + eid + ") ON CONFLICT (id) DO NOTHING");
                st.executeUpdate("INSERT INTO tenant_user_roles (tenant_id, user_id, role_id) VALUES ("
                        + tenantId + ", " + uid + ", " + rid + ") ON CONFLICT DO NOTHING");
            }

            // Customers: one per branch, so "my branch" and "the other branch" are both real.
            seedCustomer(st, tenantId, customerAtB1(tenantId), "C1", branch1(tenantId));
            seedCustomer(st, tenantId, customerAtB2(tenantId), "C2", branch2(tenantId));

            // The staff member looks after the B1 customer, and nobody else is assigned.
            st.executeUpdate("INSERT INTO customer_care_assignments (tenant_id, customer_branch_id,"
                    + " employee_id, valid_from, assigned_by, reason)"
                    + " SELECT " + tenantId + ", cb.id, " + employeeId(tenantId, ROLE_STAFF)
                    + ", now() - interval '1 day', " + userId(tenantId, ROLE_DIRECTOR)
                    + ", 'fixture' FROM customer_branches cb"
                    + " WHERE cb.tenant_id = " + tenantId
                    + " AND cb.customer_id = " + customerAtB1(tenantId)
                    + " AND NOT EXISTS (SELECT 1 FROM customer_care_assignments a"
                    + "                 WHERE a.tenant_id = cb.tenant_id AND a.customer_branch_id = cb.id)");
        }
    }

    private void seedCustomer(Statement st, long tenantId, long customerId, String label, long branchId)
            throws Exception {
        st.executeUpdate("INSERT INTO customers (id, tenant_id, customer_code, full_name, phone)"
                + " VALUES (" + customerId + ", " + tenantId + ", 'CUS-" + customerId + "', '"
                + label + " of " + tenantId + "', '0900" + customerId + "')"
                + " ON CONFLICT (id) DO NOTHING");
        st.executeUpdate("INSERT INTO customer_branches (tenant_id, customer_id, branch_id, status)"
                + " VALUES (" + tenantId + ", " + customerId + ", " + branchId + ", 'active')"
                + " ON CONFLICT DO NOTHING");
    }

    public void removeWorld(long tenantId) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : new String[]{
                    // Audit rows reference users; the app role may never delete these (the
                    // ledger is append-only) but the fixture runs as a superuser and must
                    // clear its own trail or the user delete below hits fk_v2_012.
                    "DELETE FROM audit_logs WHERE tenant_id = " + tenantId,
                    // V88 — contract import history points at branches and users.
                    "DELETE FROM contract_import_batches WHERE tenant_id = " + tenantId,
                    // V63 — nhật ký take care trỏ vào members / employees.
                    "DELETE FROM member_take_cares WHERE tenant_id = " + tenantId,
                    // V69 — punch log: sessions point at punches, punches point at face device events, and events
                    // point back at sessions. Break the cycle before deleting any of them.
                    "UPDATE employee_attendance SET first_punch_id = NULL, last_punch_id = NULL WHERE tenant_id = " + tenantId,
                    "DELETE FROM attendance_punches WHERE tenant_id = " + tenantId,
                    // V60 — máy khuôn mặt: nhật ký trỏ vào lượt vào / chấm công / khách / nhân viên; máy trỏ vào users.
                    "DELETE FROM face_device_events WHERE tenant_id = " + tenantId,
                    "DELETE FROM face_device_commands WHERE tenant_id = " + tenantId,
                    "DELETE FROM face_profile_photos WHERE tenant_id = " + tenantId,
                    "DELETE FROM face_profiles WHERE tenant_id = " + tenantId,
                    "DELETE FROM face_device_persons WHERE tenant_id = " + tenantId,
                    "DELETE FROM face_devices WHERE tenant_id = " + tenantId,
                    "DELETE FROM employee_attendance WHERE tenant_id = " + tenantId,
                    "DELETE FROM employee_shifts WHERE tenant_id = " + tenantId,
                    // Child-before-parent, derived from the foreign keys that reference
                    // memberships / orders / customers. Getting this order wrong shows up as a
                    // cleanup failure on an unrelated test, so it is written out in full.
                    // Vé trải nghiệm (V36) trỏ vào orders / customers / products, và
                    // bookings.trial_pass_id trỏ ngược vào vé — gỡ trước mọi thứ khác.
                    "DELETE FROM trial_pass_uses WHERE tenant_id = " + tenantId,
                    "UPDATE bookings SET trial_pass_id = NULL WHERE tenant_id = " + tenantId,
                    "DELETE FROM trial_passes WHERE tenant_id = " + tenantId,
                    "DELETE FROM lead_tasks WHERE tenant_id = " + tenantId,
                    // Đợt B/C (V28, V34, V35): biên nhận, yêu cầu hoàn / huỷ phiếu, duyệt giảm tay trỏ vào
                    // payments / contracts — gỡ trước; ca thu ngân gỡ sau payments.
                    // V46 (SRS v2.2): đăng ký lớp / thông báo gỡ trước memberships / users; phiếu thu gỡ SAU payments
                    // (không UPDATE payments: trigger ngày đã chốt chặn sửa phiếu của ca cũ).
                    "DELETE FROM class_registrations WHERE tenant_id = " + tenantId,
                    "DELETE FROM notifications WHERE tenant_id = " + tenantId,
                    "DELETE FROM receipts WHERE tenant_id = " + tenantId,
                    "DELETE FROM refund_requests WHERE tenant_id = " + tenantId,
                    "DELETE FROM payment_void_requests WHERE tenant_id = " + tenantId,
                    "DELETE FROM discount_approval_requests WHERE tenant_id = " + tenantId,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + tenantId,
                    // V40: lượt ngoại lệ trỏ vào lượt bị từ chối, lượt (từ chối / đạt) trỏ vào lượt vào.
                    "UPDATE access_visits SET denied_attempt_id = NULL WHERE tenant_id = " + tenantId,
                    "DELETE FROM access_attempts WHERE tenant_id = " + tenantId,
                    "DELETE FROM access_visits WHERE tenant_id = " + tenantId,
                    "DELETE FROM bookings WHERE tenant_id = " + tenantId,
                    "DELETE FROM club_visits WHERE tenant_id = " + tenantId,
                    "DELETE FROM membership_branch_access WHERE tenant_id = " + tenantId,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + tenantId,
                    "DELETE FROM membership_participants WHERE tenant_id = " + tenantId,
                    "DELETE FROM membership_staff_assignments WHERE tenant_id = " + tenantId,
                    "DELETE FROM membership_freezes WHERE tenant_id = " + tenantId,
                    "DELETE FROM membership_change_requests WHERE tenant_id = " + tenantId,
                    "DELETE FROM membership_changes WHERE tenant_id = " + tenantId,
                    "DELETE FROM memberships WHERE tenant_id = " + tenantId,
                    "DELETE FROM members WHERE tenant_id = " + tenantId,
                    "DELETE FROM sales_attributions WHERE tenant_id = " + tenantId,
                    "DELETE FROM payment_allocations WHERE tenant_id = " + tenantId,
                    "DELETE FROM payment_installments WHERE tenant_id = " + tenantId,
                    "DELETE FROM payments WHERE tenant_id = " + tenantId,
                    "DELETE FROM phieu_thu_anh_bill WHERE tenant_id = " + tenantId,
                    "DELETE FROM phieu_thu WHERE tenant_id = " + tenantId,
                    "DELETE FROM phieu_thu_counters WHERE tenant_id = " + tenantId,
                    "DELETE FROM doi_soat_thang WHERE tenant_id = " + tenantId,
                    "DELETE FROM cash_month_summaries WHERE tenant_id = " + tenantId,
                    "DELETE FROM cash_day_closings WHERE tenant_id = " + tenantId,
                    "DELETE FROM cash_sessions WHERE tenant_id = " + tenantId,
                    "DELETE FROM receipt_counters WHERE tenant_id = " + tenantId,
                    "DELETE FROM credit_note_items WHERE tenant_id = " + tenantId,
                    "DELETE FROM credit_notes WHERE tenant_id = " + tenantId,
                    "DELETE FROM contracts WHERE tenant_id = " + tenantId,
                    "DELETE FROM order_items WHERE tenant_id = " + tenantId,
                    "DELETE FROM orders WHERE tenant_id = " + tenantId,
                    "DELETE FROM plan_benefits WHERE tenant_id = " + tenantId,
                    "DELETE FROM plan_branch_access WHERE tenant_id = " + tenantId,
                    "DELETE FROM product_versions WHERE tenant_id = " + tenantId,
                    "DELETE FROM products WHERE tenant_id = " + tenantId,
                    // Buổi tập / lịch dùng dịch vụ (service_types) — dọn trước khi xoá tenant.
                    "DELETE FROM session_staff WHERE tenant_id = " + tenantId,
                    "DELETE FROM sessions WHERE tenant_id = " + tenantId,
                    "DELETE FROM service_types WHERE tenant_id = " + tenantId,
                    "DELETE FROM consultation_appointments WHERE tenant_id = " + tenantId,
                    "DELETE FROM lead_activities WHERE tenant_id = " + tenantId,
                    "DELETE FROM lead_stage_history WHERE tenant_id = " + tenantId,
                    "DELETE FROM leads WHERE tenant_id = " + tenantId,
                    "DELETE FROM customer_care_assignments WHERE tenant_id = " + tenantId,
                    "DELETE FROM customer_branches WHERE tenant_id = " + tenantId,
                    "DELETE FROM customers WHERE tenant_id = " + tenantId,
                    "DELETE FROM user_permissions WHERE tenant_id = " + tenantId,
                    "DELETE FROM user_branch_roles WHERE tenant_id = " + tenantId,
                    "DELETE FROM tenant_user_roles WHERE tenant_id = " + tenantId,
                    "DELETE FROM app_role_permissions WHERE tenant_id = " + tenantId,
                    "DELETE FROM users WHERE tenant_id = " + tenantId,
                    "DELETE FROM employees WHERE tenant_id = " + tenantId,
                    "DELETE FROM app_roles WHERE tenant_id = " + tenantId,
                    "DELETE FROM branches WHERE tenant_id = " + tenantId,
                    "DELETE FROM tenants WHERE id = " + tenantId}) {
                st.executeUpdate(sql);
            }
        }
    }

    // ── principals ───────────────────────────────────────────────────

    /**
     * A principal holding one role at the given branches.
     *
     * <p>Passing no branch makes the role tenant-scoped, because
     * {@code PermissionEvaluator} treats a role that appears in no branch mapping as held at
     * TENANT level. That is the same mechanic the demo director relies on, so exercising it
     * here exercises the real rule rather than a test-only shortcut.
     */
    public TenantUserPrincipal principal(long tenantId, int roleSlot, Long... branchIds) {
        String roleCode = ROLE_CODES.get(roleSlot);
        Map<Long, Set<String>> branchRoles = new java.util.LinkedHashMap<>();
        for (Long branchId : branchIds) {
            branchRoles.put(branchId, Set.of(roleCode));
        }
        return new TenantUserPrincipal(
                userId(tenantId, roleSlot),
                roleCode.toLowerCase() + "-" + tenantId,
                null, true,
                List.of(new TenantUserPrincipal.TenantInfo(tenantId, "t" + tenantId, "Tenant " + tenantId)),
                tenantId, "t" + tenantId,
                Set.of(roleCode),
                Set.of(),
                branchRoles);
    }

    // ── membership flow extras ───────────────────────────────────────

    /**
     * Grant the membership permissions to LEADER and make sure the codes exist.
     *
     * <p>{@code MEMBER_VIEW} / {@code MEMBER_MANAGE} are not in any migration — they come from
     * the V999 mock seed, which this database has never run. The test seeds what it needs
     * rather than assuming a demo file was applied, so it describes the code under test and not
     * somebody's local setup.
     */
    public void grantMembershipPermissions(long tenantId) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String code : new String[]{"MEMBER_VIEW", "MEMBER_MANAGE"}) {
                st.executeUpdate("INSERT INTO permissions (code, description, created_at, updated_at)"
                        + " VALUES ('" + code + "', 'test', now(), now()) ON CONFLICT (code) DO NOTHING");
                st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                        + " SELECT " + tenantId + ", " + roleId(tenantId, ROLE_LEADER) + ", p.id"
                        + " FROM permissions p WHERE p.code = '" + code + "'"
                        + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            }
        }
    }

    /** Switch P01 on for this tenant, the same shape tools/enable_p01_and_demo_packages.sql writes. */
    public void enableManualMemberCreation(long tenantId, boolean allowNewCustomer) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE tenants SET settings = COALESCE(settings, '{}'::jsonb)"
                    + " || jsonb_build_object('member', jsonb_build_object('manualCreation',"
                    + " jsonb_build_object('configured', true, 'allowed', true,"
                    + " 'allowNewCustomer', " + allowNewCustomer + ")))"
                    + " WHERE id = " + tenantId);
        }
    }

    /**
     * A sellable package: one product with one current price version.
     *
     * @return the product_version id, which is what an order item points at
     */
    public long seedProductVersion(long tenantId) throws Exception {
        long productId = tenantId * 100 + 61;
        long versionId = tenantId * 100 + 62;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO products (id, tenant_id, code, name, product_type,"
                    + " revenue_category, is_active, created_at, updated_at) VALUES ("
                    + productId + ", " + tenantId + ", 'DEMO-12T', 'Goi demo 12 thang',"
                    + " 'membership', 'MBS', true, now(), now()) ON CONFLICT (id) DO NOTHING");
            st.executeUpdate("INSERT INTO product_versions (id, tenant_id, product_id, version_no,"
                    + " valid_from, list_price_gross, tax_rate, duration_months, duration_days,"
                    + " max_participants, activation_payment_ratio, cancel_cutoff_minutes,"
                    + " deduct_late_cancel, deduct_no_show, created_at, updated_at) VALUES ("
                    + versionId + ", " + tenantId + ", " + productId + ", 1, date_trunc('day', now()),"
                    + " 12000000, 0.08, 12, 0, 1, 0, 240, true, true, now(), now())"
                    + " ON CONFLICT (id) DO NOTHING");
        }
        return versionId;
    }

    /** A principal that also carries flat JWT authorities, for modules still using @PreAuthorize. */
    public TenantUserPrincipal principalWithAuthorities(long tenantId, int roleSlot,
                                                        Set<String> authorities, Long... branchIds) {
        TenantUserPrincipal base = principal(tenantId, roleSlot, branchIds);
        return new TenantUserPrincipal(
                base.getUserId(), base.getLogin(), null, true,
                base.getTenants(), tenantId, base.getActiveTenantCode(),
                base.getRoles(), authorities, base.getBranchRoles());
    }

    /**
     * Grant every catalog permission to one role, the way tools/create_admin_account.sql does.
     *
     * <p>Driven off {@code permissions} rather than a list, so it stays "everything" as the
     * catalog grows.
     */
    public void grantAllPermissions(long tenantId, int roleSlot) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                    + " SELECT " + tenantId + ", " + roleId(tenantId, roleSlot) + ", p.id FROM permissions p"
                    + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
        }
    }
}
