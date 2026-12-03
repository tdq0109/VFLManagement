package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.customer.CreateCustomerRequest;
import vn.vfl.crm.dto.customer.CustomerResponse;
import vn.vfl.crm.dto.customer.UpdateCustomerRequest;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.customer.CustomerService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.vfl.crm.support.CustomerScopeFixtures.*;

/**
 * Customer permissions, proved against two tenants and two branches of real data.
 *
 * <p>Written <strong>before</strong> the customer screen is switched on, because a permission
 * model is only worth what its refusals are worth, and a refusal that was never executed is a
 * guess. Every case here runs the real service through Spring, so the tenant GUC is set by
 * {@code TenantContextAspect} and row-level security is in force exactly as in production.
 *
 * <p>The seeded world, per tenant: branches B1 and B2, one customer at each, and the staff
 * member assigned to the B1 customer only.
 */
@RequiresTestDatabase
@DisplayName("Customer scope: two tenants, two branches, permission by action")
class CustomerScopeIT {

    private static final long TENANT_A = 931L;
    private static final long TENANT_B = 932L;

    @Autowired
    private CustomerService customerService;

    @Autowired
    private CustomerScopeFixtures world;

    @Autowired
    private vn.vfl.crm.support.TenantFixtures fixtureAdmin;

    @BeforeEach
    void seed() throws Exception {
        world.removeWorld(TENANT_A);
        world.removeWorld(TENANT_B);
        world.seedWorld(TENANT_A, "t931");
        world.seedWorld(TENANT_B, "t932");
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT_A);
        world.removeWorld(TENANT_B);
    }

    private void actingAs(TenantUserPrincipal principal) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private List<Long> visibleIds() {
        Page<CustomerResponse> page = customerService.list(PageRequest.of(0, 50));
        return page.getContent().stream().map(CustomerResponse::getId).toList();
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("fixture sanity: the seeded world really exists")
    void fixtureIsSeeded() throws Exception {
        // Guards against a silently empty world making every refusal below pass for the wrong
        // reason. A permission test on no data proves nothing.
        try (java.sql.Connection c = fixtureAdmin.adminConnection();
             java.sql.Statement st = c.createStatement()) {
            for (String[] check : new String[][]{
                    {"app_roles", "SELECT count(*) FROM app_roles WHERE tenant_id = " + TENANT_A, "6"},
                    {"app_role_permissions",
                            "SELECT count(*) FROM app_role_permissions WHERE tenant_id = " + TENANT_A, "14"},
                    {"customers", "SELECT count(*) FROM customers WHERE tenant_id = " + TENANT_A, "2"},
                    {"assignments",
                            "SELECT count(*) FROM customer_care_assignments WHERE tenant_id = " + TENANT_A, "1"}}) {
                try (java.sql.ResultSet rs = st.executeQuery(check[1])) {
                    rs.next();
                    assertThat(rs.getInt(1)).as(check[0]).isEqualTo(Integer.parseInt(check[2]));
                }
            }
        }
    }

    @Nested
    @DisplayName("Reading is bounded by reach")
    class Reading {

        @Test
        @DisplayName("LEADER at B1 sees B1's customer and not B2's")
        void leaderSeesOwnBranchOnly() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));

            assertThat(visibleIds())
                    .contains(world.customerAtB1(TENANT_A))
                    .doesNotContain(world.customerAtB2(TENANT_A));
        }

        @Test
        @DisplayName("LEADER at both branches sees both")
        void leaderAtBothBranches() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER,
                    world.branch1(TENANT_A), world.branch2(TENANT_A)));

            assertThat(visibleIds())
                    .contains(world.customerAtB1(TENANT_A), world.customerAtB2(TENANT_A));
        }

        @Test
        @DisplayName("DIRECTOR assigned at tenant level sees the whole tenant")
        void directorSeesTenantWide() {
            // No branch mapping: the role is held at TENANT scope, which is what "explicitly
            // assigned" means for a director.
            actingAs(world.principal(TENANT_A, ROLE_DIRECTOR));

            assertThat(visibleIds())
                    .contains(world.customerAtB1(TENANT_A), world.customerAtB2(TENANT_A));
        }

        @Test
        @DisplayName("STAFF sees only the customer assigned to them, not their whole branch")
        void staffSeesAssignedOnly() {
            // Holds CUSTOMER_CREATE at B1 but only READ_ASSIGNED, so creating at the branch
            // does not turn into reading the branch.
            actingAs(world.principal(TENANT_A, ROLE_STAFF, world.branch1(TENANT_A)));

            assertThat(visibleIds())
                    .containsExactly(world.customerAtB1(TENANT_A));
        }

        @Test
        @DisplayName("COACH sees only assigned customers, and is assigned none")
        void coachWithNoAssignmentReachesNothing() {
            actingAs(world.principal(TENANT_A, ROLE_COACH, world.branch1(TENANT_A)));

            // Refused outright rather than handed an empty page: "you may not look" must stay
            // distinguishable from "there is nothing here".
            assertThatThrownBy(() -> customerService.list(PageRequest.of(0, 50)))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("ACCOUNTANT reads within its branches")
        void accountantReadsInBranch() {
            actingAs(world.principal(TENANT_A, ROLE_ACCOUNTANT, world.branch2(TENANT_A)));

            assertThat(visibleIds())
                    .contains(world.customerAtB2(TENANT_A))
                    .doesNotContain(world.customerAtB1(TENANT_A));
        }

        @Test
        @DisplayName("a customer at another branch reads as 404, not 403")
        void outOfBranchDetailIsNotFound() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.getById(world.customerAtB2(TENANT_A)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("ADMIN has no bypass")
    class NoAdminBypass {

        @Test
        @DisplayName("ADMIN holding no customer permission reads nothing")
        void adminCannotRead() {
            actingAs(world.principal(TENANT_A, ROLE_ADMIN, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.list(PageRequest.of(0, 50)))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("ADMIN cannot open a customer by id either")
        void adminCannotReadDetail() {
            actingAs(world.principal(TENANT_A, ROLE_ADMIN, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.getById(world.customerAtB1(TENANT_A)))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("ADMIN reaches everything once the rows exist — power is the grants, not the name")
        void adminIsPowerfulOnlyThroughExplicitGrants() throws Exception {
            // The bookend to the refusals above, and the shape tools/create_admin_account.sql
            // creates: the same role, unchanged code, now holding every catalog permission at
            // tenant scope. Nothing about the name "ADMIN" changed — only the rows.
            world.grantAllPermissions(TENANT_A, ROLE_ADMIN);
            actingAs(world.principal(TENANT_A, ROLE_ADMIN));

            assertThat(visibleIds())
                    .contains(world.customerAtB1(TENANT_A), world.customerAtB2(TENANT_A));
            // Still confined to its own tenant: a full grant is not a way out of the tenant.
            assertThat(visibleIds())
                    .doesNotContain(world.customerAtB1(TENANT_B));
        }

        @Test
        @DisplayName("ADMIN cannot create")
        void adminCannotCreate() {
            actingAs(world.principal(TENANT_A, ROLE_ADMIN, world.branch1(TENANT_A)));

            CreateCustomerRequest req = new CreateCustomerRequest();
            req.setFullName("Nguoi Moi");
            req.setPhone("0911000111");
            req.setBranchId(world.branch1(TENANT_A));

            assertThatThrownBy(() -> customerService.create(req))
                    .isInstanceOf(InsufficientScopeException.class);
        }
    }

    @Nested
    @DisplayName("Tenants cannot see each other")
    class TenantIsolation {

        @Test
        @DisplayName("a tenant-wide director of A sees nothing belonging to B")
        void directorOfAseesNoB() {
            actingAs(world.principal(TENANT_A, ROLE_DIRECTOR));

            assertThat(visibleIds())
                    .doesNotContain(world.customerAtB1(TENANT_B), world.customerAtB2(TENANT_B));
        }

        @Test
        @DisplayName("an id from the other tenant is 404")
        void crossTenantIdIsNotFound() {
            actingAs(world.principal(TENANT_A, ROLE_DIRECTOR));

            assertThatThrownBy(() -> customerService.getById(world.customerAtB1(TENANT_B)))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("holding LEADER in tenant A grants nothing in tenant B")
        void roleDoesNotCrossTenants() {
            // Same role code, same branch slot number, different tenant.
            actingAs(world.principal(TENANT_B, ROLE_LEADER, world.branch1(TENANT_B)));

            assertThat(visibleIds())
                    .contains(world.customerAtB1(TENANT_B))
                    .doesNotContain(world.customerAtB1(TENANT_A), world.customerAtB2(TENANT_A));
        }
    }

    @Nested
    @DisplayName("Writing is bounded separately from reading")
    class Writing {

        private UpdateCustomerRequest rename(String name) {
            UpdateCustomerRequest req = new UpdateCustomerRequest();
            req.setFullName(name);
            return req;
        }

        @Test
        @DisplayName("STAFF may edit the customer assigned to them")
        void staffEditsAssigned() {
            actingAs(world.principal(TENANT_A, ROLE_STAFF, world.branch1(TENANT_A)));

            CustomerResponse updated = customerService.update(
                    world.customerAtB1(TENANT_A), rename("Da sua boi staff"));

            assertThat(updated.getFullName()).isEqualTo("Da sua boi staff");
        }

        @Test
        @DisplayName("STAFF may not edit an unassigned customer at the same branch's tenant")
        void staffCannotEditUnassigned() {
            actingAs(world.principal(TENANT_A, ROLE_STAFF, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.update(
                    world.customerAtB2(TENANT_A), rename("Khong duoc phep")))
                    .isInstanceOf(ResourceNotFoundException.class);
        }

        @Test
        @DisplayName("ACCOUNTANT can read but cannot edit")
        void accountantIsReadOnly() {
            actingAs(world.principal(TENANT_A, ROLE_ACCOUNTANT, world.branch1(TENANT_A)));

            // Reading works...
            assertThat(customerService.getById(world.customerAtB1(TENANT_A))).isNotNull();
            // ...writing does not.
            assertThatThrownBy(() -> customerService.update(
                    world.customerAtB1(TENANT_A), rename("Ke toan sua")))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("LEADER edits within its branch")
        void leaderEditsInBranch() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));

            assertThat(customerService.update(world.customerAtB1(TENANT_A), rename("Leader sua"))
                    .getFullName()).isEqualTo("Leader sua");

            assertThatThrownBy(() -> customerService.update(
                    world.customerAtB2(TENANT_A), rename("Ngoai CLB")))
                    .isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("Contract party B details can be completed on edit")
    class ContractDetails {

        @Test
        @DisplayName("emergency contact and ID number are saved; only the last 4 digits come back")
        void savesEmergencyContactAndIdNumber() throws Exception {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));
            UpdateCustomerRequest req = new UpdateCustomerRequest();
            req.setEmergencyContactName("Nguyen Thi Binh");
            req.setEmergencyContactPhone("0909 876 543");
            req.setCccd("079 095 001 234");
            req.setNgayCapCccd("2021-08-15");

            CustomerResponse out = customerService.update(world.customerAtB1(TENANT_A), req);
            assertThat(out.getNgayCapCccd()).isEqualTo(java.time.LocalDate.of(2021, 8, 15));

            assertThat(out.getEmergencyContactName()).isEqualTo("Nguyen Thi Binh");
            assertThat(out.getEmergencyContactPhone()).isEqualTo("0909876543");
            assertThat(out.getCccdCuoi4()).isEqualTo("1234");
            try (java.sql.Connection c = fixtureAdmin.adminConnection();
                 java.sql.Statement st = c.createStatement();
                 java.sql.ResultSet rs = st.executeQuery("SELECT identity_number_encrypted, identity_lookup_hash "
                         + "FROM customers WHERE id = " + world.customerAtB1(TENANT_A))) {
                rs.next();
                assertThat(rs.getString(1)).startsWith("v1:").doesNotContain("079095001234");
                assertThat(rs.getString(2)).isNotBlank();
            }
        }

        @Test
        @DisplayName("a malformed ID number is refused on its field")
        void malformedIdNumber() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));
            UpdateCustomerRequest req = new UpdateCustomerRequest();
            req.setCccd("12345");
            UpdateCustomerRequest tuongLai = new UpdateCustomerRequest();
            tuongLai.setNgayCapCccd(java.time.LocalDate.now().plusDays(5).toString());
            assertThatThrownBy(() -> customerService.update(world.customerAtB1(TENANT_A), tuongLai))
                    .isInstanceOfSatisfying(vn.vfl.crm.exception.ProblemException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(400));

            assertThatThrownBy(() -> customerService.update(world.customerAtB1(TENANT_A), req))
                    .isInstanceOfSatisfying(vn.vfl.crm.exception.ProblemException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(400));
        }

        @Test
        @DisplayName("replacing a stored ID number needs a reason; another profile's number is refused")
        void changeNeedsReasonAndNoDuplicates() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));
            UpdateCustomerRequest first = new UpdateCustomerRequest();
            first.setCccd("079095001234");
            customerService.update(world.customerAtB1(TENANT_A), first);

            UpdateCustomerRequest again = new UpdateCustomerRequest();
            again.setCccd("079095009999");
            assertThatThrownBy(() -> customerService.update(world.customerAtB1(TENANT_A), again))
                    .isInstanceOfSatisfying(vn.vfl.crm.exception.ProblemException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(400));

            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch2(TENANT_A)));
            UpdateCustomerRequest dup = new UpdateCustomerRequest();
            dup.setCccd("079095001234");
            assertThatThrownBy(() -> customerService.update(world.customerAtB2(TENANT_A), dup))
                    .isInstanceOfSatisfying(vn.vfl.crm.exception.ProblemException.class,
                            e -> assertThat(e.getStatus()).isEqualTo(409));
        }
    }

    @Nested
    @DisplayName("Creating checks the receiving branch")
    class Creating {

        private CreateCustomerRequest newCustomer(Long branchId) {
            CreateCustomerRequest req = new CreateCustomerRequest();
            req.setFullName("Khach Moi");
            req.setPhone("0912345000");
            req.setBranchId(branchId);
            return req;
        }

        @Test
        @DisplayName("a branch is required — a customer with none is reachable by nobody")
        void branchIsRequired() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.create(newCustomer(null)))
                    .isInstanceOf(FieldValidationException.class);
        }

        @Test
        @DisplayName("STAFF may take on a customer at their own branch")
        void staffCreatesAtOwnBranch() {
            actingAs(world.principal(TENANT_A, ROLE_STAFF, world.branch1(TENANT_A)));

            CustomerResponse created = customerService.create(newCustomer(world.branch1(TENANT_A)));

            assertThat(created.getId()).isNotNull();
            // The creator is assigned, so an assignment-scoped reader still sees it afterwards.
            assertThat(visibleIds()).contains(created.getId());
        }

        @Test
        @DisplayName("STAFF may not take on a customer at another branch")
        void staffCannotCreateElsewhere() {
            actingAs(world.principal(TENANT_A, ROLE_STAFF, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.create(newCustomer(world.branch2(TENANT_A))))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("COACH cannot create at all")
        void coachCannotCreate() {
            actingAs(world.principal(TENANT_A, ROLE_COACH, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.create(newCustomer(world.branch1(TENANT_A))))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("creating into the other tenant's branch is refused")
        void cannotCreateIntoAnotherTenant() {
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> customerService.create(newCustomer(world.branch1(TENANT_B))))
                    .isInstanceOf(InsufficientScopeException.class);
        }
    }
}
