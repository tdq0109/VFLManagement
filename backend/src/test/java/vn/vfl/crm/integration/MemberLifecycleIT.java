package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.customer.CreateCustomerRequest;
import vn.vfl.crm.dto.customer.CustomerResponse;
import vn.vfl.crm.dto.hoivien.HoiVienCreateRequest;
import vn.vfl.crm.dto.hoivien.HoiVienPageResponse;
import vn.vfl.crm.dto.hoivien.HoiVienResponse;
import vn.vfl.crm.dto.membership.GrantRequest;
import vn.vfl.crm.dto.membership.GrantResponse;
import vn.vfl.crm.dto.sales.CreateOrderRequest;
import vn.vfl.crm.dto.sales.OrderItemRequest;
import vn.vfl.crm.dto.sales.OrderResponse;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.customer.CustomerService;
import vn.vfl.crm.service.hoivien.HoiVienService;
import vn.vfl.crm.service.membership.MembershipGrantService;
import vn.vfl.crm.service.sales.OrderService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.vfl.crm.support.CustomerScopeFixtures.ROLE_LEADER;

/**
 * Customer → order → package → member, run end to end on real PostgreSQL.
 *
 * <p>BE-13 §4.4 recorded this whole chain as unverified: every earlier test mocked the
 * repositories, so the SQL behind a grant had never once reached a database. This builds the
 * order graph for real and walks it.
 *
 * <p>It also pins the two things the P01 opening is supposed to give: a member may be created
 * by hand before any package exists, and "chưa có gói" is reported as a derived flag rather
 * than smuggled into {@code members.status}, which {@code ck_members_1} would reject anyway.
 */
@RequiresTestDatabase
@DisplayName("Member lifecycle: customer, order, package, member")
class MemberLifecycleIT {

    private static final long TENANT = 941L;

    @Autowired private CustomerScopeFixtures world;
    @Autowired private CustomerService customerService;
    @Autowired private HoiVienService hoiVienService;
    @Autowired private OrderService orderService;
    @Autowired private MembershipGrantService grantService;

    private long branchId;
    private long productVersionId;

    @BeforeEach
    void seed() throws Exception {
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t941");
        world.grantMembershipPermissions(TENANT);
        world.enableManualMemberCreation(TENANT, true);
        branchId = world.branch1(TENANT);
        productVersionId = world.seedProductVersion(TENANT);
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        world.removeWorld(TENANT);
    }

    /**
     * A leader who also carries the flat sales authority.
     *
     * <p>{@code OrderService} still guards with {@code @PreAuthorize("hasAuthority('SALES_WRITE')")},
     * which reads the principal's flat authority set rather than the branch-scoped evaluator the
     * membership module uses. That inconsistency is real and outside this test's scope; the
     * principal simply carries what each module asks for.
     */
    private void actAsLeader() {
        TenantUserPrincipal principal = world.principalWithAuthorities(
                TENANT, ROLE_LEADER, Set.of("SALES_WRITE"), branchId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private CustomerResponse createCustomer(String name, String phone) {
        CreateCustomerRequest req = new CreateCustomerRequest();
        req.setFullName(name);
        req.setPhone(phone);
        req.setBranchId(branchId);
        return customerService.create(req);
    }

    private HoiVienResponse findMember(String customerName) {
        HoiVienPageResponse page = hoiVienService.list(null, null, null, 1, 50);
        return page.getItems().stream()
                .filter(m -> customerName.equals(m.getHoTen()))
                .findFirst()
                .orElse(null);
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("the whole chain: customer → order → confirm → grant → member with a package")
    void customerToMemberThroughAPackage() {
        actAsLeader();

        CustomerResponse customer = createCustomer("Nguyen Van Chain", "0901000001");
        assertThat(customer.getId()).isNotNull();

        CreateOrderRequest orderReq = new CreateOrderRequest();
        orderReq.setBranchId(branchId);
        orderReq.setCustomerId(customer.getId());
        orderReq.setChannel("pos");
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(productVersionId);
        item.setQuantity(1);
        orderReq.setItems(List.of(item));

        OrderResponse order = orderService.createOrder(orderReq);
        assertThat(order.getId()).isNotNull();

        // A package can only be granted from a confirmed order — a draft is not a sale.
        orderService.confirmOrder(order.getId());

        Long orderItemId = orderService.getById(order.getId()).getItems().get(0).getId();

        GrantRequest grantReq = new GrantRequest();
        grantReq.setOrderItemId(orderItemId);
        grantReq.setIdempotencyKey("it-chain-" + customer.getId());

        GrantResponse granted = grantService.grant(grantReq);

        assertThat(granted.getMemberships()).isNotEmpty();

        // The member profile is provisioned by the grant, from the existing customer — not a
        // second person with the same name.
        HoiVienResponse member = findMember("Nguyen Van Chain");
        assertThat(member).as("grant must provision the member profile").isNotNull();
        assertThat(member.getChuaCoGoi())
                .as("holding a package, so no longer 'chưa có gói'")
                .isFalse();
    }

    @Test
    @DisplayName("a retried grant with the same key does not mint a second package")
    void grantIsIdempotent() {
        actAsLeader();

        CustomerResponse customer = createCustomer("Tran Thi Retry", "0901000002");

        CreateOrderRequest orderReq = new CreateOrderRequest();
        orderReq.setBranchId(branchId);
        orderReq.setCustomerId(customer.getId());
        orderReq.setChannel("pos");
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(productVersionId);
        item.setQuantity(1);
        orderReq.setItems(List.of(item));

        OrderResponse order = orderService.createOrder(orderReq);
        orderService.confirmOrder(order.getId());
        Long orderItemId = orderService.getById(order.getId()).getItems().get(0).getId();

        GrantRequest req = new GrantRequest();
        req.setOrderItemId(orderItemId);
        req.setIdempotencyKey("it-retry-fixed-key");

        GrantResponse first = grantService.grant(req);
        // Same key, as a real retry would send — not a freshly generated one.
        GrantResponse replay = grantService.grant(req);

        assertThat(replay.getMemberships()).hasSameSizeAs(first.getMemberships());
        assertThat(replay.getMemberships().get(0).getId())
                .as("a retry returns the package already created, not a new one")
                .isEqualTo(first.getMemberships().get(0).getId());
    }

    @Test
    @DisplayName("bộ lọc 04/11: lọc hội viên theo loại gói / chưa có gói, lọc khách theo có-chưa hội viên")
    void listFilters() {
        actAsLeader();

        // A: có gói loại hội viên (sản phẩm DEMO-12T là 'membership').
        CustomerResponse coGoi = createCustomer("Loc Co Goi", "0901000011");
        CreateOrderRequest orderReq = new CreateOrderRequest();
        orderReq.setBranchId(branchId);
        orderReq.setCustomerId(coGoi.getId());
        orderReq.setChannel("pos");
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(productVersionId);
        item.setQuantity(1);
        orderReq.setItems(List.of(item));
        OrderResponse order = orderService.createOrder(orderReq);
        orderService.confirmOrder(order.getId());
        GrantRequest grantReq = new GrantRequest();
        grantReq.setOrderItemId(orderService.getById(order.getId()).getItems().get(0).getId());
        grantReq.setIdempotencyKey("it-loc-" + coGoi.getId());
        grantService.grant(grantReq);

        // B: hội viên tạo tay, chưa có gói. C: khách chưa là hội viên.
        CustomerResponse chuaGoi = createCustomer("Loc Chua Goi", "0901000012");
        HoiVienCreateRequest tay = new HoiVienCreateRequest();
        tay.setCustomerId(String.valueOf(chuaGoi.getId()));
        tay.setLocationId(String.valueOf(branchId));
        hoiVienService.create(tay);
        createCustomer("Loc Chua Hoi Vien", "0901000013");

        java.util.function.Function<HoiVienService.BoLoc, List<String>> hv = loc ->
                hoiVienService.list("Loc ", null, null, loc, 1, 50).getItems().stream().map(HoiVienResponse::getHoTen).toList();
        assertThat(hv.apply(new HoiVienService.BoLoc(null, "hoi-vien", null, null))).containsExactly("Loc Co Goi");
        assertThat(hv.apply(new HoiVienService.BoLoc(null, "pt", null, null))).isEmpty();
        assertThat(hv.apply(new HoiVienService.BoLoc("chua-co-goi", null, null, null))).containsExactly("Loc Chua Goi");
        assertThat(hv.apply(new HoiVienService.BoLoc(null, null, java.time.LocalDate.now().plusDays(1), null))).isEmpty();
        assertThat(hv.apply(new HoiVienService.BoLoc(null, null, java.time.LocalDate.now(), java.time.LocalDate.now())))
                .containsExactlyInAnyOrder("Loc Co Goi", "Loc Chua Goi");
        assertThatThrownBy(() -> hv.apply(new HoiVienService.BoLoc("sai", null, null, null)))
                .isInstanceOf(vn.vfl.crm.exception.FieldValidationException.class);

        java.util.function.Function<CustomerService.BoLoc, List<String>> kh = loc ->
                customerService.search("Loc ", loc, org.springframework.data.domain.PageRequest.of(0, 50)).getContent()
                        .stream().map(CustomerResponse::getFullName).toList();
        assertThat(kh.apply(new CustomerService.BoLoc(null, "chua", null, null, null, null))).containsExactly("Loc Chua Hoi Vien");
        assertThat(kh.apply(new CustomerService.BoLoc(null, "co", null, null, null, null)))
                .containsExactlyInAnyOrder("Loc Co Goi", "Loc Chua Goi");
        assertThat(kh.apply(new CustomerService.BoLoc(branchId, null, null, "thieu", null, null))).isEmpty();
        assertThat(kh.apply(new CustomerService.BoLoc(branchId, null, null, "co", null, null))).hasSize(3);
    }

    @Test
    @DisplayName("P01: a member created by hand starts with no package")
    void manualMemberStartsWithoutPackage() {
        actAsLeader();

        HoiVienCreateRequest req = new HoiVienCreateRequest();
        req.setHoTen("Le Van Thu Cong");
        req.setSoDienThoai("0901000003");
        req.setLocationId(String.valueOf(branchId));

        HoiVienResponse created = hoiVienService.create(req);

        assertThat(created.getMaHoiVien()).isNotBlank();
        assertThat(created.getTrangThai())
                .as("ck_members_1 allows only active/blocked/archived; 'no package' is not a status")
                .isEqualTo("dang-hoat-dong");
        assertThat(created.getChuaCoGoi())
                .as("no package yet, reported as a derived flag")
                .isTrue();
    }

    @Test
    @DisplayName("P01: creating from an existing customer reuses that customer")
    void manualMemberFromExistingCustomer() {
        actAsLeader();

        CustomerResponse customer = createCustomer("Pham Thi Co San", "0901000004");

        HoiVienCreateRequest req = new HoiVienCreateRequest();
        req.setCustomerId(String.valueOf(customer.getId()));
        req.setLocationId(String.valueOf(branchId));

        HoiVienResponse created = hoiVienService.create(req);

        // The customer's own details, not a second person typed in again.
        assertThat(created.getHoTen()).isEqualTo("Pham Thi Co San");
        assertThat(created.getChuaCoGoi()).isTrue();
    }

    @Test
    @DisplayName("P01: the same customer cannot be given two member profiles")
    void manualMemberRefusesDuplicate() {
        actAsLeader();

        CustomerResponse customer = createCustomer("Do Van Trung", "0901000005");

        HoiVienCreateRequest req = new HoiVienCreateRequest();
        req.setCustomerId(String.valueOf(customer.getId()));
        req.setLocationId(String.valueOf(branchId));
        hoiVienService.create(req);

        // A create that quietly returned the first profile would look like it made a second.
        assertThatThrownBy(() -> hoiVienService.create(req))
                .isInstanceOf(StateConflictException.class)
                .hasMessageContaining("đã có hồ sơ hội viên");
    }

    @Test
    @DisplayName("P01 off: manual creation is refused again, with no code change")
    void manualCreationClosesWhenSwitchedOff() throws Exception {
        world.enableManualMemberCreation(TENANT, true);
        actAsLeader();

        // Turning the setting off is all it takes — that is the point of a switch.
        clearManualCreationSetting();

        HoiVienCreateRequest req = new HoiVienCreateRequest();
        req.setHoTen("Khong Duoc Tao");
        req.setSoDienThoai("0901000006");
        req.setLocationId(String.valueOf(branchId));

        assertThatThrownBy(() -> hoiVienService.create(req))
                .isInstanceOf(PolicyViolationException.class)
                .hasMessageContaining("P01");
    }

    private void clearManualCreationSetting() throws Exception {
        // Mirrors the documented rollback in tools/enable_p01_and_demo_packages.sql.
        try (java.sql.Connection c = worldAdmin(); java.sql.Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE tenants SET settings = settings #- '{member,manualCreation}'"
                    + " WHERE id = " + TENANT);
        }
    }

    @Autowired
    private vn.vfl.crm.support.TenantFixtures tenantFixtures;

    private java.sql.Connection worldAdmin() throws Exception {
        return tenantFixtures.adminConnection();
    }
}
