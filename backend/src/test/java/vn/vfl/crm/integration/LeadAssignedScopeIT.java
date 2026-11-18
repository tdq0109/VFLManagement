package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.crm.lead.LeadCommandService;
import vn.vfl.crm.service.crm.lead.LeadQueryService;
import vn.vfl.crm.service.customer.CustomerService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * LEAD_VIEW_ASSIGNED (V19): sale thấy lead giao cho mình — và khách của lead đó — chứ không
 * thấy mọi lead của CLB. LEAD_VIEW (trưởng nhóm) vẫn thấy cả CLB.
 */
@RequiresTestDatabase
@DisplayName("Lead: sale chỉ thấy lead và khách mình phụ trách")
class LeadAssignedScopeIT {

    private static final long TENANT = 908L;

    @Autowired private TenantFixtures tenants;
    @Autowired private LeadCommandService commands;
    @Autowired private LeadQueryService queries;
    @Autowired private CustomerService customers;

    private CustomerScopeFixtures world;
    private long sourceId;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t908");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            cap(st, CustomerScopeFixtures.ROLE_STAFF, "LEAD_CREATE", "LEAD_VIEW_ASSIGNED");
            cap(st, CustomerScopeFixtures.ROLE_LEADER, "LEAD_CREATE", "LEAD_VIEW", "LEAD_ASSIGN");
            try (ResultSet rs = st.executeQuery("INSERT INTO lead_sources (tenant_id, code, name) VALUES ("
                    + TENANT + ", 'WALKIN', 'Vãng lai') RETURNING id")) {
                rs.next();
                sourceId = rs.getLong(1);
            }
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("sale tạo lead → tự giao cho mình, thấy lead và thấy khách; không thấy lead của người khác")
    void saleChiThayCuaMinh() {
        dongVai(CustomerScopeFixtures.ROLE_STAFF, Set.of("LEAD_CREATE", "LEAD_VIEW_ASSIGNED",
                "CUSTOMER_CREATE", "CUSTOMER_READ_ASSIGNED"));
        var cuaSale = commands.create(taoLead("Khách Của Sale", "0913000001")).lead();
        assertThat(cuaSale.saleId()).as("lead tự giao cho người tạo").isNotNull();

        dongVai(CustomerScopeFixtures.ROLE_LEADER, Set.of("LEAD_CREATE", "LEAD_VIEW", "LEAD_ASSIGN"));
        var cuaNguoiKhac = commands.create(taoLead("Khách Của Leader", "0913000002")).lead();
        assertThat(cuaNguoiKhac.saleId()).as("leader xem cả CLB: không tự giao").isNull();
        assertThat(ids(queries)).as("leader thấy cả hai").contains(cuaSale.id(), cuaNguoiKhac.id());

        dongVai(CustomerScopeFixtures.ROLE_STAFF, Set.of("LEAD_CREATE", "LEAD_VIEW_ASSIGNED",
                "CUSTOMER_CREATE", "CUSTOMER_READ_ASSIGNED"));
        assertThat(ids(queries)).as("sale chỉ thấy lead của mình").containsExactly(cuaSale.id());
        assertThat(queries.detail(cuaSale.id()).lead().id()).isEqualTo(cuaSale.id());
        assertThatThrownBy(() -> queries.detail(cuaNguoiKhac.id()))
                .isInstanceOf(ProblemException.class).hasMessageContaining("Không tìm thấy lead");

        var khach = customers.search("0913000001", PageRequest.of(0, 10)).getContent();
        assertThat(khach).as("sale thấy khách của lead mình phụ trách").hasSize(1);
        assertThat(customers.search("0913000002", PageRequest.of(0, 10)).getContent())
                .as("không thấy khách của lead người khác").isEmpty();
    }

    @Test
    @DisplayName("leader giao lead cho sale → sale thấy lead đó và khách của nó")
    void giaoChoSale() {
        dongVai(CustomerScopeFixtures.ROLE_LEADER, Set.of("LEAD_CREATE", "LEAD_VIEW", "LEAD_ASSIGN"));
        var lead = commands.create(new LeadCommands.TaoLead("Khách Được Giao", "0913000003", null, null,
                String.valueOf(sourceId), null, null, null, String.valueOf(world.branch1(TENANT)),
                String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF)), false, null, null, null)).lead();

        dongVai(CustomerScopeFixtures.ROLE_STAFF, Set.of("LEAD_CREATE", "LEAD_VIEW_ASSIGNED",
                "CUSTOMER_CREATE", "CUSTOMER_READ_ASSIGNED"));
        assertThat(ids(queries)).containsExactly(lead.id());
        assertThat(customers.search("0913000003", PageRequest.of(0, 10)).getContent()).hasSize(1);
    }

    @Test
    @DisplayName("F13: tiếp nhận lead kèm email, quan tâm, mục tiêu, ngân sách, hồ sơ mở rộng — lưu ngay; ô sai báo đúng ô, không tạo lead")
    void tiepNhanKemHoSo() {
        dongVai(CustomerScopeFixtures.ROLE_LEADER, Set.of("LEAD_CREATE", "LEAD_VIEW", "LEAD_ASSIGN"));
        var ct = commands.create(taoLeadDu("Khách Đủ Hồ Sơ", "0913000004", " Khach@Mail.VN ", List.of("gym", "pt"),
                List.of("giam-can"), 1_500_000L, Map.of("gioiTinh", "nu", "vanDe", "Đau lưng", "khuVuc", "Quận 7")));
        var l = ct.lead();
        assertThat(l.khachHang().email()).as("email chuẩn hoá chữ thường").isEqualTo("khach@mail.vn");
        assertThat(l.quanTam()).containsExactly("gym", "pt");
        assertThat(l.mucTieu()).containsExactly("giam-can");
        assertThat(l.nganSachThang()).isEqualTo(1_500_000L);
        assertThat(ct.hoSoMoRong().giaTri()).containsEntry("gioiTinh", "nu").containsEntry("vanDe", "Đau lưng")
                .containsEntry("khuVuc", "Quận 7");

        // Bỏ trống các ô mới: vẫn tạo như cũ.
        var trong = commands.create(taoLeadDu("Khách Tối Thiểu", "0913000005", null, null, null, null, null)).lead();
        assertThat(trong.quanTam()).isEmpty();
        assertThat(trong.nganSachThang()).isNull();

        // Ô sai: lỗi gắn đúng tên ô, không tạo khách / lead nửa vời.
        assertThatThrownBy(() -> commands.create(taoLeadDu("Khách Email Sai", "0913000006", "khong-phai-email",
                null, null, null, null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getErrors().toString()).contains("email"));
        assertThatThrownBy(() -> commands.create(taoLeadDu("Khách Mã Lạ", "0913000007", null, List.of("khong-co"),
                null, null, null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getErrors().toString()).contains("quanTam"));
        assertThatThrownBy(() -> commands.create(taoLeadDu("Khách Giới Tính Lạ", "0913000008", null, null, null, null,
                Map.of("gioiTinh", "xyz"))))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getErrors().toString()).contains("gioiTinh"));
        assertThat(customers.search("0913000006", PageRequest.of(0, 10)).getContent()).isEmpty();
        assertThat(customers.search("0913000007", PageRequest.of(0, 10)).getContent()).isEmpty();
    }

    private LeadCommands.TaoLead taoLeadDu(String ten, String sdt, String email, List<String> quanTam,
                                           List<String> mucTieu, Long nganSach, Map<String, Object> hoSo) {
        return new LeadCommands.TaoLead(ten, sdt, null, null, String.valueOf(sourceId), null, null, null,
                String.valueOf(world.branch1(TENANT)), null, false, null, null, null, email, quanTam, mucTieu, nganSach,
                hoSo == null ? null : new LeadCommands.HoSoMoRong(hoSo, null));
    }

    // ═══════════════════════════════════════════════════════════════

    private void dongVai(int roleSlot, Set<String> authorities) {
        TenantUserPrincipal p = world.principalWithAuthorities(TENANT, roleSlot, authorities, world.branch1(TENANT));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private LeadCommands.TaoLead taoLead(String ten, String sdt) {
        return new LeadCommands.TaoLead(ten, sdt, null, null, String.valueOf(sourceId), null, null, null,
                String.valueOf(world.branch1(TENANT)), null, false, null, null, null);
    }

    private static List<String> ids(LeadQueryService q) {
        return q.list(new LeadQueryService.ListParams(1, 50, null, null, null, null, null, null, null, null, null))
                .items().stream().map(l -> l.id()).toList();
    }

    private void cap(Statement st, int roleSlot, String... codes) throws java.sql.SQLException {
        for (String code : codes) {
            st.executeUpdate("INSERT INTO permissions (code, description, created_at, updated_at)"
                    + " VALUES ('" + code + "', '" + code + "', now(), now()) ON CONFLICT (code) DO NOTHING");
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                    + " SELECT " + TENANT + ", " + world.roleId(TENANT, roleSlot) + ", id FROM permissions"
                    + " WHERE code = '" + code + "' ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : List.of(
                    "DELETE FROM lead_activities WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_owner_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM club_visits WHERE tenant_id = " + TENANT,
                    "DELETE FROM leads WHERE tenant_id = " + TENANT,
                    "UPDATE customers SET source_id = NULL, source_detail_id = NULL WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_sources WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(sql);
                } catch (java.sql.SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }
}
