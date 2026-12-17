package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.vfl.crm.dto.admin.TaiKhoanViews;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.admin.TaiKhoanService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.vfl.crm.support.CustomerScopeFixtures.ROLE_ADMIN;
import static vn.vfl.crm.support.CustomerScopeFixtures.ROLE_COACH;
import static vn.vfl.crm.support.CustomerScopeFixtures.ROLE_DIRECTOR;
import static vn.vfl.crm.support.CustomerScopeFixtures.ROLE_LEADER;
import static vn.vfl.crm.support.CustomerScopeFixtures.ROLE_STAFF;

/**
 * Cấp và quản lý tài khoản, chứng minh trên hai tenant và hai CLB dữ liệu thật.
 *
 * <p>Các bảng {@code users}, {@code app_roles}, {@code tenant_user_roles},
 * {@code user_branch_roles} <strong>không</strong> bật row-level security, khác với bảng
 * nghiệp vụ. Nghĩa là toàn bộ cách ly tenant ở đường này nằm trong mã Java: không có lưới đỡ
 * nào ở tầng dưới bắt hộ một điều kiện bị quên. Vì thế các ca tenant chéo dưới đây không phải
 * phần phụ — chúng là phần chính.
 */
@RequiresTestDatabase
@DisplayName("Màn Tài khoản: cấp lối vào, gán vai trò, và những điều bị từ chối")
class TaiKhoanProvisioningIT {

    private static final long TENANT_A = 941L;
    private static final long TENANT_B = 942L;

    @Autowired
    private TaiKhoanService service;

    @Autowired
    private CustomerScopeFixtures world;

    @Autowired
    private TenantFixtures fixtureAdmin;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void seed() throws Exception {
        world.removeWorld(TENANT_A);
        world.removeWorld(TENANT_B);
        world.seedWorld(TENANT_A, "t941");
        world.seedWorld(TENANT_B, "t942");
        // ADMIN cầm cả ba mã ACCOUNT_*; migration V10 chỉ khai từ vựng, việc cấp là dữ liệu.
        world.grantAllPermissions(TENANT_A, ROLE_ADMIN);
        world.grantAllPermissions(TENANT_B, ROLE_ADMIN);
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

    private TenantUserPrincipal admin(long tenantId) {
        return world.principal(tenantId, ROLE_ADMIN);
    }

    private String roleId(long tenantId, int slot) {
        return String.valueOf(world.roleId(tenantId, slot));
    }

    private TaiKhoanViews.TaoTaiKhoan taoMoi(String login, List<Long> vaiTroTenantIds) {
        return new TaiKhoanViews.TaoTaiKhoan(login, "mat-khau-manh-1", null,
                vaiTroTenantIds, List.of(), null);
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("sanity: ADMIN của tenant thật sự cầm ba mã ACCOUNT_*")
    void adminHoldsTheAccountCodes() throws Exception {
        // Không có dòng này thì mọi ca "được phép" bên dưới có thể xanh vì lý do sai.
        try (Connection c = fixtureAdmin.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT count(*) FROM app_role_permissions arp"
                             + " JOIN permissions p ON p.id = arp.permission_id"
                             + " WHERE arp.tenant_id = " + TENANT_A
                             + " AND arp.role_id = " + world.roleId(TENANT_A, ROLE_ADMIN)
                             + " AND p.code LIKE 'ACCOUNT\\_%'")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("Quyền là grant thật, không phải tên vai trò")
    class Quyen {

        @Test
        @DisplayName("STAFF không đọc được danh sách tài khoản")
        void staffCannotRead() {
            actingAs(world.principal(TENANT_A, ROLE_STAFF, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> service.list(1, 20, null, null))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("STAFF không cấp được tài khoản")
        void staffCannotProvision() {
            actingAs(world.principal(TENANT_A, ROLE_STAFF, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> service.tao(taoMoi("le-tan-1", List.of())))
                    .isInstanceOf(InsufficientScopeException.class);
        }

        @Test
        @DisplayName("ACCOUNT_VIEW chỉ tính ở cấp tenant: LEADER có grant tại MỘT CLB vẫn bị từ chối")
        void branchScopedGrantDoesNotReachATenantWideAction() throws Exception {
            /* Tài khoản không thuộc về một CLB — nó thuộc về đơn vị. Service gọi
               requirePermission(..., null), và ở phạm vi null chỉ vai trò cấp tenant được
               tính. Bài test này khoá lại điều đó: cấp ACCOUNT_VIEW cho LEADER rồi trao LEADER
               ở đúng một CLB — vẫn phải là từ chối. */
            try (Connection c = fixtureAdmin.adminConnection(); Statement st = c.createStatement()) {
                st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                        + " SELECT " + TENANT_A + ", " + world.roleId(TENANT_A, ROLE_LEADER) + ", p.id"
                        + " FROM permissions p WHERE p.code = 'ACCOUNT_VIEW'"
                        + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            }
            actingAs(world.principal(TENANT_A, ROLE_LEADER, world.branch1(TENANT_A)));

            assertThatThrownBy(() -> service.list(1, 20, null, null))
                    .isInstanceOf(InsufficientScopeException.class);
        }
    }

    @Nested
    @DisplayName("Cấp tài khoản")
    class Cap {

        @Test
        @DisplayName("ADMIN cấp được tài khoản kèm vai trò, và nó xuất hiện ở danh sách")
        void provisionsAndLists() {
            actingAs(admin(TENANT_A));

            TaiKhoanViews.TaiKhoan moi = service.tao(
                    taoMoi("le-tan-a", List.of(world.roleId(TENANT_A, ROLE_STAFF))));

            assertThat(moi.dangNhap()).isEqualTo("le-tan-a");
            assertThat(moi.dangHoatDong()).isTrue();
            assertThat(moi.vaiTroTenant()).extracting(TaiKhoanViews.VaiTro::ma).containsExactly("STAFF");

            assertThat(service.list(1, 50, "le-tan-a", null).items())
                    .extracting(TaiKhoanViews.TaiKhoan::dangNhap)
                    .containsExactly("le-tan-a");
        }

        @Test
        @DisplayName("mở màn mà KHÔNG gõ tìm kiếm — ca đã để lọt một lỗi 500 lên runtime")
        void listWithoutSearchTerm() {
            /* Mọi ca có quyền trước đây đều truyền một chuỗi tìm kiếm khác null, nên nhánh
               `search = null` — đúng cái xảy ra khi người dùng vừa mở màn — chưa bao giờ chạm
               tới database. Nó trả 500 trên máy thật:

                   ERROR: function lower(bytea) does not exist

               PostgreSQL không suy được kiểu của tham số null bên trong `concat`. Xem javadoc
               `UserRepository.timTaiKhoan`. */
            actingAs(admin(TENANT_A));
            service.tao(taoMoi("khong-tim-kiem", List.of()));

            var trang = service.list(1, 50, null, null);

            assertThat(trang.items()).extracting(TaiKhoanViews.TaiKhoan::dangNhap)
                    .contains("khong-tim-kiem");
            assertThat(trang.total()).isPositive();
        }

        @Test
        @DisplayName("chuỗi tìm kiếm rỗng cũng phải đi cùng đường với null")
        void listWithBlankSearchTerm() {
            actingAs(admin(TENANT_A));
            service.tao(taoMoi("tim-kiem-rong", List.of()));

            assertThat(service.list(1, 50, "   ", null).items())
                    .extracting(TaiKhoanViews.TaiKhoan::dangNhap)
                    .contains("tim-kiem-rong");
        }

        @Test
        @DisplayName("tìm theo tên nhân viên, không chỉ theo tên đăng nhập")
        void searchesEmployeeFields() {
            /* Dùng tài khoản fixture dựng sẵn thay vì tạo mới: mỗi vai trò trong fixture đã
               gắn một nhân viên, nên tạo thêm sẽ bị ACCOUNT_EXISTS từ chối — đúng như thiết
               kế "một nhân viên một lối vào". Fixture đặt login `coach-<tenant>` và tên nhân
               viên `COACH <tenant>`, nên tìm "COACH" phải ra nó qua trường HỌ TÊN. */
            actingAs(admin(TENANT_A));

            assertThat(service.list(1, 50, "COACH", null).items())
                    .extracting(TaiKhoanViews.TaiKhoan::dangNhap)
                    .contains("coach-" + TENANT_A);
        }

        @Test
        @DisplayName("mật khẩu được băm, không lưu thô và không rời khỏi backend")
        void passwordIsHashed() throws Exception {
            actingAs(admin(TENANT_A));
            TaiKhoanViews.TaiKhoan moi = service.tao(taoMoi("thu-ngan-a", List.of()));

            try (Connection c = fixtureAdmin.adminConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT password_hash FROM users WHERE id = " + moi.id())) {
                rs.next();
                String hash = rs.getString(1);
                assertThat(hash).isNotEqualTo("mat-khau-manh-1");
                assertThat(passwordEncoder.matches("mat-khau-manh-1", hash)).isTrue();
            }
        }

        @Test
        @DisplayName("tên đăng nhập trùng trong cùng đơn vị bị từ chối")
        void duplicateLoginRefused() {
            actingAs(admin(TENANT_A));
            service.tao(taoMoi("trung-ten", List.of()));

            assertThatThrownBy(() -> service.tao(taoMoi("trung-ten", List.of())))
                    .isInstanceOf(FieldValidationException.class);
        }

        @Test
        @DisplayName("nhưng cùng tên đăng nhập ở đơn vị KHÁC thì được — login chỉ duy nhất trong tenant")
        void sameLoginInAnotherTenantIsFine() {
            actingAs(admin(TENANT_A));
            service.tao(taoMoi("chung-ten", List.of()));

            actingAs(admin(TENANT_B));
            TaiKhoanViews.TaiKhoan b = service.tao(taoMoi("chung-ten", List.of()));

            assertThat(b.dangNhap()).isEqualTo("chung-ten");
        }

        @Test
        @DisplayName("một nhân viên chỉ gắn được một tài khoản")
        void employeeCannotHoldTwoAccounts() {
            actingAs(admin(TENANT_A));
            long nhanVien = world.employeeId(TENANT_A, ROLE_STAFF);

            assertThatThrownBy(() -> service.tao(new TaiKhoanViews.TaoTaiKhoan(
                    "trung-nhan-vien", "mat-khau-manh-1", nhanVien, List.of(), List.of(), null)))
                    .isInstanceOfSatisfying(StateConflictException.class,
                            e -> assertThat(e.getCode()).isEqualTo("ACCOUNT_EXISTS"));
        }

        @Test
        @DisplayName("tài khoản không gắn nhân viên là trạng thái hợp lệ")
        void technicalAccountNeedsNoEmployee() {
            actingAs(admin(TENANT_A));

            TaiKhoanViews.TaiKhoan tichHop = service.tao(taoMoi("tich-hop", List.of()));

            assertThat(tichHop.nhanVienId()).isNull();
            assertThat(tichHop.vaiTroTenant()).isEmpty();
        }

        @Test
        @DisplayName("V87: a desk account gets the reception role at its club and no employee")
        void deskAccount() throws Exception {
            long reception = TENANT_A * 100 + 20;
            try (java.sql.Connection c = fixtureAdmin.adminConnection(); java.sql.Statement st = c.createStatement()) {
                st.executeUpdate("INSERT INTO app_roles (id, tenant_id, code, name) VALUES (" + reception + ", "
                        + TENANT_A + ", 'RECEPTION', 'Lễ tân') ON CONFLICT (id) DO NOTHING");
            }
            actingAs(admin(TENANT_A));
            long b1 = world.branch1(TENANT_A);

            TaiKhoanViews.TaiKhoan quay = service.tao(new TaiKhoanViews.TaoTaiKhoan(
                    "quay-b1", "mat-khau-manh-1", null, List.of(world.roleId(TENANT_A, ROLE_DIRECTOR)),
                    List.of(), b1));

            assertThat(quay.deskLocationId()).isEqualTo(String.valueOf(b1));
            assertThat(quay.nhanVienId()).isNull();
            assertThat(quay.vaiTroTenant()).as("role fields are ignored for a desk account").isEmpty();
            assertThat(quay.vaiTroClb()).singleElement().satisfies(clb -> {
                assertThat(clb.locationId()).isEqualTo(String.valueOf(b1));
                assertThat(clb.vaiTro()).extracting(TaiKhoanViews.VaiTro::ma).containsExactly("RECEPTION");
            });

            long nhanVien = world.employeeId(TENANT_A, ROLE_COACH);
            assertThatThrownBy(() -> service.tao(new TaiKhoanViews.TaoTaiKhoan(
                    "quay-co-nhan-vien", "mat-khau-manh-1", nhanVien, List.of(), List.of(), b1)))
                    .isInstanceOf(FieldValidationException.class);
        }
    }

    @Nested
    @DisplayName("Không gán được thứ của đơn vị khác")
    class TenantCheo {

        @Test
        @DisplayName("vai trò của tenant khác bị từ chối, không phải gán im lặng")
        void roleFromAnotherTenantRefused() {
            actingAs(admin(TENANT_A));
            long vaiTroCuaB = world.roleId(TENANT_B, ROLE_STAFF);

            assertThatThrownBy(() -> service.tao(taoMoi("muon-vai-tro", List.of(vaiTroCuaB))))
                    .isInstanceOf(FieldValidationException.class);
        }

        @Test
        @DisplayName("CLB của tenant khác bị từ chối")
        void branchFromAnotherTenantRefused() {
            actingAs(admin(TENANT_A));
            var cum = new TaiKhoanViews.GanVaiTroClb(world.branch1(TENANT_B),
                    List.of(world.roleId(TENANT_A, ROLE_STAFF)));

            assertThatThrownBy(() -> service.tao(new TaiKhoanViews.TaoTaiKhoan(
                    "muon-clb", "mat-khau-manh-1", null, List.of(), List.of(cum), null)))
                    .isInstanceOf(FieldValidationException.class);
        }

        @Test
        @DisplayName("nhân viên của tenant khác bị từ chối")
        void employeeFromAnotherTenantRefused() {
            actingAs(admin(TENANT_A));
            long nhanVienCuaB = world.employeeId(TENANT_B, ROLE_COACH);

            assertThatThrownBy(() -> service.tao(new TaiKhoanViews.TaoTaiKhoan(
                    "muon-nhan-vien", "mat-khau-manh-1", nhanVienCuaB, List.of(), List.of(), null)))
                    .isInstanceOf(FieldValidationException.class);
        }

        @Test
        @DisplayName("ADMIN của A không đọc được tài khoản của B")
        void cannotReadAnotherTenantsAccount() {
            actingAs(admin(TENANT_B));
            TaiKhoanViews.TaiKhoan cuaB = service.tao(taoMoi("chi-cua-b", List.of()));

            actingAs(admin(TENANT_A));
            // 404, không phải 403: trả 403 là xác nhận rằng id đó tồn tại ở đâu đó.
            assertThatThrownBy(() -> service.detail(Long.valueOf(cuaB.id())))
                    .isInstanceOf(ResourceNotFoundException.class);
            assertThat(service.list(1, 50, "chi-cua-b", null).items()).isEmpty();
        }
    }

    @Nested
    @DisplayName("Gán vai trò")
    class GanVaiTro {

        @Test
        @DisplayName("đặt lại THAY THẾ, không cộng dồn — và danh sách rỗng gỡ hết")
        void assignmentReplaces() {
            actingAs(admin(TENANT_A));
            TaiKhoanViews.TaiKhoan tk = service.tao(
                    taoMoi("doi-vai-tro", List.of(world.roleId(TENANT_A, ROLE_STAFF))));
            Long id = Long.valueOf(tk.id());

            TaiKhoanViews.TaiKhoan sau = service.doiVaiTro(id, new TaiKhoanViews.DoiVaiTro(
                    List.of(world.roleId(TENANT_A, ROLE_LEADER)), List.of()));
            assertThat(sau.vaiTroTenant()).extracting(TaiKhoanViews.VaiTro::ma).containsExactly("LEADER");

            TaiKhoanViews.TaiKhoan trong = service.doiVaiTro(id,
                    new TaiKhoanViews.DoiVaiTro(List.of(), List.of()));
            assertThat(trong.vaiTroTenant()).isEmpty();
            assertThat(trong.vaiTroClb()).isEmpty();
        }

        @Test
        @DisplayName("gán lại ĐÚNG vai trò đang có không vỡ vì unique index")
        void reassigningTheSameRoleWorks() {
            // Xoá rồi chèn lại trong một transaction: nếu không ép flush giữa hai bước,
            // (tenant_id, user_id, role_id) sẽ bắt phải chính bản ghi sắp bị xoá.
            actingAs(admin(TENANT_A));
            TaiKhoanViews.TaiKhoan tk = service.tao(
                    taoMoi("gan-lai", List.of(world.roleId(TENANT_A, ROLE_STAFF))));

            TaiKhoanViews.TaiKhoan sau = service.doiVaiTro(Long.valueOf(tk.id()),
                    new TaiKhoanViews.DoiVaiTro(List.of(world.roleId(TENANT_A, ROLE_STAFF)), List.of()));

            assertThat(sau.vaiTroTenant()).extracting(TaiKhoanViews.VaiTro::ma).containsExactly("STAFF");
        }

        @Test
        @DisplayName("vai trò cấp CLB hiện kèm CLB, tách khỏi vai trò cấp đơn vị")
        void branchRolesStayBranchScoped() {
            actingAs(admin(TENANT_A));
            TaiKhoanViews.TaiKhoan tk = service.tao(taoMoi("theo-clb", List.of()));

            TaiKhoanViews.TaiKhoan sau = service.doiVaiTro(Long.valueOf(tk.id()),
                    new TaiKhoanViews.DoiVaiTro(List.of(), List.of(
                            new TaiKhoanViews.GanVaiTroClb(world.branch2(TENANT_A),
                                    List.of(world.roleId(TENANT_A, ROLE_LEADER))))));

            assertThat(sau.vaiTroTenant()).isEmpty();
            assertThat(sau.vaiTroClb()).hasSize(1);
            assertThat(sau.vaiTroClb().get(0).locationId())
                    .isEqualTo(String.valueOf(world.branch2(TENANT_A)));
            assertThat(sau.vaiTroClb().get(0).vaiTro())
                    .extracting(TaiKhoanViews.VaiTro::ma).containsExactly("LEADER");
        }

        @Test
        @DisplayName("ACCOUNT_MANAGE một mình KHÔNG gán được vai trò")
        void manageAloneCannotAssignRoles() throws Exception {
            /* Đây là lý do ba mã tách nhau. Gán vai trò là thao tác duy nhất tạo ra quyền mới,
               nên nó phải là một grant riêng — nếu không thì "cho phép mở tài khoản" đồng nghĩa
               với "cho phép leo thang lên bất cứ quyền nào". */
            try (Connection c = fixtureAdmin.adminConnection(); Statement st = c.createStatement()) {
                st.executeUpdate("DELETE FROM app_role_permissions arp"
                        + " USING permissions p WHERE p.id = arp.permission_id"
                        + " AND arp.tenant_id = " + TENANT_A
                        + " AND arp.role_id = " + world.roleId(TENANT_A, ROLE_ADMIN)
                        + " AND p.code = 'ACCOUNT_ROLE_ASSIGN'");
            }
            actingAs(admin(TENANT_A));

            // Mở tài khoản trần: vẫn được.
            TaiKhoanViews.TaiKhoan tk = service.tao(taoMoi("chi-mo-duoc", List.of()));
            assertThat(tk.vaiTroTenant()).isEmpty();

            // Kèm vai trò, hoặc gán sau: đều bị từ chối.
            assertThatThrownBy(() -> service.tao(
                    taoMoi("kem-vai-tro", List.of(world.roleId(TENANT_A, ROLE_STAFF)))))
                    .isInstanceOf(InsufficientScopeException.class);
            assertThatThrownBy(() -> service.doiVaiTro(Long.valueOf(tk.id()),
                    new TaiKhoanViews.DoiVaiTro(List.of(world.roleId(TENANT_A, ROLE_STAFF)), List.of())))
                    .isInstanceOf(InsufficientScopeException.class);
        }
    }

    @Nested
    @DisplayName("Hai điều không tự làm với chính mình")
    class ChinhMinh {

        @Test
        @DisplayName("không tự khoá tài khoản đang đăng nhập")
        void cannotLockSelfOut() {
            TenantUserPrincipal toi = admin(TENANT_A);
            actingAs(toi);

            assertThatThrownBy(() -> service.doiTrangThai(toi.getUserId(),
                    new TaiKhoanViews.DoiTrangThai(false)))
                    .isInstanceOfSatisfying(StateConflictException.class,
                            e -> assertThat(e.getCode()).isEqualTo("SELF_LOCKOUT"));
        }

        @Test
        @DisplayName("không tự đổi vai trò của chính mình")
        void cannotChangeOwnRoles() {
            TenantUserPrincipal toi = admin(TENANT_A);
            actingAs(toi);

            assertThatThrownBy(() -> service.doiVaiTro(toi.getUserId(),
                    new TaiKhoanViews.DoiVaiTro(List.of(world.roleId(TENANT_A, ROLE_LEADER)), List.of())))
                    .isInstanceOfSatisfying(StateConflictException.class,
                            e -> assertThat(e.getCode()).isEqualTo("SELF_ROLE_CHANGE"));
        }

        @Test
        @DisplayName("nhưng tự đặt lại mật khẩu của mình thì được")
        void mayResetOwnPassword() {
            TenantUserPrincipal toi = admin(TENANT_A);
            actingAs(toi);

            service.datLaiMatKhau(toi.getUserId(), new TaiKhoanViews.DoiMatKhau("mat-khau-khac-2"));

            assertThat(service.detail(toi.getUserId()).dangHoatDong()).isTrue();
        }
    }

    @Nested
    @DisplayName("Khoá và mở lại")
    class TrangThai {

        @Test
        @DisplayName("khoá là ghi cờ, không xoá dòng — lịch sử kiểm toán còn nguyên")
        void disableKeepsTheRow() throws Exception {
            actingAs(admin(TENANT_A));
            TaiKhoanViews.TaiKhoan tk = service.tao(taoMoi("se-bi-khoa", List.of()));
            Long id = Long.valueOf(tk.id());

            TaiKhoanViews.TaiKhoan daKhoa = service.doiTrangThai(id,
                    new TaiKhoanViews.DoiTrangThai(false));
            assertThat(daKhoa.dangHoatDong()).isFalse();

            try (Connection c = fixtureAdmin.adminConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT count(*) FROM users WHERE id = " + id)) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }

            assertThat(service.doiTrangThai(id, new TaiKhoanViews.DoiTrangThai(true)).dangHoatDong())
                    .isTrue();
        }

        @Test
        @DisplayName("lọc theo trạng thái tách được tài khoản đã khoá ra khỏi danh sách")
        void statusFilterWorks() {
            actingAs(admin(TENANT_A));
            TaiKhoanViews.TaiKhoan tk = service.tao(taoMoi("loc-trang-thai", List.of()));
            service.doiTrangThai(Long.valueOf(tk.id()), new TaiKhoanViews.DoiTrangThai(false));

            assertThat(service.list(1, 50, "loc-trang-thai", true).items()).isEmpty();
            assertThat(service.list(1, 50, "loc-trang-thai", false).items())
                    .extracting(TaiKhoanViews.TaiKhoan::dangNhap)
                    .containsExactly("loc-trang-thai");
        }
    }

    @Test
    @DisplayName("nhật ký kiểm toán che mật khẩu thô")
    void auditMasksThePassword() throws Exception {
        /* `AuditService.SENSITIVE_FIELDS` so khớp TÊN TRƯỜNG chính xác, và DTO ở đây đặt tên
           tiếng Việt (`matKhau`). Thiếu tên đó trong danh sách che thì mật khẩu thô của mọi
           lần cấp tài khoản nằm nguyên văn trong `audit_logs.after_data`. */
        actingAs(admin(TENANT_A));
        TaiKhoanViews.TaiKhoan tk = service.tao(taoMoi("ghi-nhat-ky", List.of()));

        try (Connection c = fixtureAdmin.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT after_data::text FROM audit_logs WHERE tenant_id = " + TENANT_A
                             + " AND entity_type = 'User' AND entity_id = " + tk.id()
                             + " AND action = 'CREATE'")) {
            assertThat(rs.next()).as("audit row for the new account").isTrue();
            String after = rs.getString(1);
            assertThat(after).doesNotContain("mat-khau-manh-1");
            assertThat(after).contains("MASKED");
        }
    }
}
