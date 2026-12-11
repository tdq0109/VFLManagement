package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.sales.CreateOrderRequest;
import vn.vfl.crm.dto.sales.OrderItemParticipantRequest;
import vn.vfl.crm.dto.sales.OrderItemRequest;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PUT /api/v1/contracts/{id} — sửa báo giá: thay toàn bộ dòng, người tham gia và nguồn giảm của
 * hợp đồng {@code draft}, tính lại tiền qua đúng đường của lệnh tạo.
 *
 * <p>Ngoài đường chính, bốn cửa chặn được kiểm vì chúng là lý do thiết kế: đã chốt bán
 * (FL07), đã có phiếu thu (tiền đã chia xuống dòng), thiếu quyền lập tại CLB bán, và
 * {@code quoteDigest} cũ — khi đó KHÔNG gì thay đổi, kể cả hồ sơ người đi kèm mới.
 */
@RequiresTestDatabase
@DisplayName("Sửa hợp đồng nháp: thay dòng + người tham gia + nguồn giảm trong một transaction")
class ContractDraftEditIT {

    private static final long TENANT = 918L;

    @Autowired private TenantFixtures tenants;
    @Autowired private HopDongCommandService commandService;
    @Autowired private vn.vfl.crm.service.hr.PiiCipher pii;

    private CustomerScopeFixtures world;
    private long versionId;
    private long familyVersionId;
    private long buyer;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t918");
        buyer = world.customerAtB1(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            vn.vfl.crm.support.HoSoHopDongDayDu.dien(st, pii, buyer);
        }
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String code : List.of("SALES_WRITE", "ORDER_CREATE", "PAYMENT_COLLECT",
                    "CONTRACT_DISCOUNT_MANUAL")) {
                st.executeUpdate("INSERT INTO permissions (code, description, created_at, updated_at)"
                        + " VALUES ('" + code + "', '" + code + "', now(), now()) ON CONFLICT (code) DO NOTHING");
                st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                        + " SELECT " + TENANT + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF)
                        + ", id FROM permissions WHERE code = '" + code + "'"
                        + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            }
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-ED', 'Gói 1 tháng', 'membership', 'MBS') RETURNING id");
            versionId = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", "
                    + sp + ", 1, now() - interval '1 day', 1000000, 0, 1, 0) RETURNING id");
            long spf = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-EDF', 'Gói Family 3 người', 'membership', 'MBS') RETURNING id");
            familyVersionId = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days, max_participants) VALUES ("
                    + TENANT + ", " + spf + ", 1, now() - interval '1 day', 3000000, 0, 1, 0, 3) RETURNING id");
        }
        TenantUserPrincipal p = world.principalWithAuthorities(TENANT, CustomerScopeFixtures.ROLE_STAFF,
                Set.of("SALES_WRITE", "ORDER_CREATE", "CUSTOMER_CREATE", "CUSTOMER_READ_ASSIGNED"),
                world.branch1(TENANT));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("thay gói lẻ + giảm tay bằng gói Family có người đi kèm mới; nguồn giảm cũ bị gỡ")
    void thayDongVaNguoiThamGia() throws Exception {
        var tao = goiLe();
        tao.setDiscountSource("manual");
        tao.setManualAmount("100000");
        tao.setManualReason("Khách quen");
        var hd = commandService.tao(tao, null);
        long id = Long.parseLong(hd.id());
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT count(*) FROM contract_discounts WHERE tenant_id = " + TENANT))
                    .as("tiền đề: có nguồn giảm tay").isEqualTo("1");
        }

        var sua = goiFamily("Bé Mới Sửa");
        sua.setContractType("renew");
        sua.setNotes("đã đổi sang Family");
        var sau = commandService.capNhat(id, sua);

        assertThat(sau.id()).isEqualTo(hd.id());
        assertThat(sau.trangThai()).isEqualTo("bao-gia");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            String donId = chuoi(st, "SELECT order_id FROM contracts WHERE id = " + id);
            assertThat(chuoi(st, "SELECT count(*) || '|' || min(product_version_id) || '|' || sum(gross_amount)"
                    + " FROM order_items WHERE order_id = " + donId))
                    .isEqualTo("1|" + familyVersionId + "|3000000.00");
            assertThat(chuoi(st, "SELECT string_agg(cu.full_name || ':' || coalesce(p.relationship_label, '-'),"
                    + " ',' ORDER BY p.seat_no) FROM order_item_participants p JOIN customers cu ON cu.id = p.customer_id"
                    + " JOIN order_items oi ON oi.id = p.order_item_id WHERE oi.order_id = " + donId))
                    .endsWith(":-,Bé Mới Sửa:Con");
            assertThat(chuoi(st, "SELECT count(*) FROM leads l JOIN customers cu ON cu.id = l.customer_id"
                    + " WHERE l.tenant_id = " + TENANT + " AND cu.full_name = 'Bé Mới Sửa'"))
                    .as("03/11: người dùng gói mới không sinh lead (trigger customers_auto_lead bị tắt)").isEqualTo("0");
            assertThat(chuoi(st, "SELECT count(*) FROM contract_discounts WHERE order_id = " + donId))
                    .as("nguồn giảm cũ bị gỡ khi báo giá mới không giảm").isEqualTo("0");
            assertThat(chuoi(st, "SELECT contract_type || '|' || workflow_status FROM contracts WHERE id = " + id))
                    .isEqualTo("renew|draft");
            assertThat(chuoi(st, "SELECT notes FROM orders WHERE id = " + donId)).isEqualTo("đã đổi sang Family");
            assertThat(chuoi(st, "SELECT count(*) FROM audit_logs WHERE entity_type = 'Contract'"
                    + " AND action = 'UPDATE' AND entity_id = " + id)).isEqualTo("1");
        }
    }

    @Test
    @DisplayName("31/10: hai khuyến mãi nối tiếp → hai dòng program (V52), sửa còn một thì còn một dòng")
    void nhieuKhuyenMai() throws Exception {
        long km10;
        long km5;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            km10 = mot(st, "INSERT INTO promotions (tenant_id, code, name, discount_kind, discount_value, starts_on,"
                    + " ends_on, applies_new, applies_renew) VALUES (" + TENANT + ", 'KM10', 'Giảm 10%', 'percent', 10,"
                    + " current_date - 1, current_date + 30, true, true) RETURNING id");
            km5 = mot(st, "INSERT INTO promotions (tenant_id, code, name, discount_kind, discount_value, starts_on,"
                    + " ends_on, applies_new, applies_renew) VALUES (" + TENANT + ", 'KM5', 'Giảm 5%', 'percent', 5,"
                    + " current_date - 1, current_date + 30, true, true) RETURNING id");
        }
        var tao = goiLe();
        tao.setDiscountSource("program");
        tao.setPromotionIds(List.of(String.valueOf(km10), String.valueOf(km5)));
        var hd = commandService.tao(tao, null);
        long id = Long.parseLong(hd.id());
        assertThat(hd.promotionIds()).containsExactly(String.valueOf(km10), String.valueOf(km5));

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            String donId = chuoi(st, "SELECT order_id FROM contracts WHERE id = " + id);
            // 1.000.000 × 10% = 100.000; còn 900.000 × 5% = 45.000
            assertThat(chuoi(st, "SELECT string_agg(promotion_code_snapshot || ':' || source_discount, ','"
                    + " ORDER BY id) FROM contract_discounts WHERE source = 'program' AND order_id = " + donId))
                    .isEqualTo("KM10:100000.00,KM5:45000.00");
            assertThat(chuoi(st, "SELECT sum(gross_amount) FROM order_items WHERE order_id = " + donId))
                    .isEqualTo("855000.00");
        }

        var sua = goiLe();
        sua.setDiscountSource("program");
        sua.setPromotionIds(List.of(String.valueOf(km5)));
        commandService.capNhat(id, sua);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            String donId = chuoi(st, "SELECT order_id FROM contracts WHERE id = " + id);
            assertThat(chuoi(st, "SELECT string_agg(promotion_code_snapshot || ':' || source_discount, ',')"
                    + " FROM contract_discounts WHERE order_id = " + donId))
                    .isEqualTo("KM5:50000.00");
        }
    }

    @Test
    @DisplayName("Bug log #12: programme gift days + hand-typed months/days add up; the typed part is kept apart")
    void giftDaysAndTypedGifts() throws Exception {
        long km;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            km = mot(st, "INSERT INTO promotions (tenant_id, code, name, discount_kind, discount_value, gift_days,"
                    + " starts_on, ends_on, applies_new, applies_renew) VALUES (" + TENANT + ", 'NGAY10',"
                    + " 'Tặng 10 ngày', 'gift', 0, 10, current_date - 1, current_date + 30, true, true) RETURNING id");
        }
        var tao = goiLe();
        tao.setDiscountSource("program");
        tao.setPromotionIds(List.of(String.valueOf(km)));
        tao.getItems().get(0).setBonusMonths(2);
        tao.getItems().get(0).setBonusDays(5);
        long id = Long.parseLong(commandService.tao(tao, null).id());

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            String donId = chuoi(st, "SELECT order_id FROM contracts WHERE id = " + id);
            assertThat(chuoi(st, "SELECT bonus_months || '|' || bonus_days || '|' || manual_bonus_months || '|'"
                    + " || manual_bonus_days FROM order_items WHERE order_id = " + donId))
                    .isEqualTo("2|15|2|5");
        }

        // A gift session on a membership line is refused: it would never be used.
        var sai = goiLe();
        sai.getItems().get(0).setBonusSessions(1);
        assertThatThrownBy(() -> commandService.capNhat(id, sai))
                .isInstanceOf(vn.vfl.crm.exception.FieldValidationException.class)
                .hasMessageContaining("gói PT");
    }

    @Test
    @DisplayName("sau chốt bán: 409 INVALID_TRANSITION")
    void sauChotBan() {
        long id = Long.parseLong(commandService.tao(goiLe(), null).id());
        commandService.chuyenTrangThai(id, new HopDongCommandService.ChuyenTrangThai("cho-thu-tien", null, null), null);

        assertThatThrownBy(() -> commandService.capNhat(id, goiFamily("Ai Đó")))
                .isInstanceOf(StateConflictException.class)
                .hasMessageContaining("update");
    }

    @Test
    @DisplayName("đã có phiếu thu: 409 BLOCK_WHILE_OPEN")
    void daCoPhieuThu() {
        long id = Long.parseLong(commandService.tao(goiLe(), null).id());
        /* Chuyển khoản: từ V34 / đợt B, phiếu TIỀN MẶT phải vào ca thu ngân đang mở (PAY-15), còn
           bài này chỉ cần "đã có một phiếu thu". */
        commandService.thuTien(id, new HopDongCommandService.ThuTien(200000L, "chuyen-khoan", null), "it-918");

        assertThatThrownBy(() -> commandService.capNhat(id, goiFamily("Ai Đó")))
                .isInstanceOf(StateConflictException.class)
                .hasMessageContaining("phiếu thu");
    }

    @Test
    @DisplayName("thiếu quyền lập hợp đồng tại CLB bán: 403")
    void thieuQuyen() throws Exception {
        long id = Long.parseLong(commandService.tao(goiLe(), null).id());
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM app_role_permissions WHERE tenant_id = " + TENANT
                    // SALES_WRITE cũng phải gỡ: mã cũ này được tính là giữ luôn ORDER_CREATE (MaQuyenSrs).
                    + " AND permission_id IN (SELECT id FROM permissions"
                    + " WHERE code IN ('ORDER_CREATE', 'CONTRACT_CREATE', 'SALES_WRITE'))");
        }
        assertThatThrownBy(() -> commandService.capNhat(id, goiLe()))
                .isInstanceOf(InsufficientScopeException.class);
    }

    @Test
    @DisplayName("quoteDigest cũ: QUOTE_CHANGED và không gì đổi, kể cả hồ sơ người đi kèm mới")
    void digestCuThiLuiHet() throws Exception {
        long id = Long.parseLong(commandService.tao(goiLe(), null).id());
        var sua = goiFamily("Không Được Tạo");
        sua.setQuoteDigest("digest-bia");

        assertThatThrownBy(() -> commandService.capNhat(id, sua))
                .isInstanceOf(StateConflictException.class)
                .hasMessageContaining("Giá đã thay đổi");

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT count(*) || '|' || min(oi.product_version_id) FROM order_items oi"
                    + " JOIN contracts k ON k.order_id = oi.order_id WHERE k.id = " + id))
                    .isEqualTo("1|" + versionId);
            assertThat(chuoi(st, "SELECT count(*) FROM customers WHERE full_name = 'Không Được Tạo'"))
                    .isEqualTo("0");
        }
    }

    @Test
    @DisplayName("crm_app được xoá đúng ba bảng mà lệnh sửa thay thế")
    void quyenXoaCuaVaiTroRuntime() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String bang : List.of("order_items", "order_item_participants", "contract_discounts")) {
                assertThat(chuoi(st, "SELECT has_table_privilege('crm_app', 'public." + bang + "', 'DELETE')"))
                        .as(bang).isEqualTo("t");
            }
            assertThat(chuoi(st, "SELECT has_table_privilege('crm_app', 'public.orders', 'DELETE')"))
                    .as("đơn hàng thì không").isEqualTo("f");
        }
    }

    // ═══════════════════════════════════════════════════════════════

    private CreateOrderRequest goiLe() {
        CreateOrderRequest req = new CreateOrderRequest();
        req.setBranchId(world.branch1(TENANT));
        req.setCustomerId(buyer);
        req.setChannel("contract");
        req.setContractType("new");
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(versionId);
        item.setQuantity(1);
        item.setSaleType("new");
        req.setItems(new ArrayList<>(List.of(item)));
        req.setDiscountSource("none");
        // 31/10: hợp đồng bắt buộc có người bán (người lập không tự động là người bán).
        req.setSaleBanIds(List.of(String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF))));
        return req;
    }

    private CreateOrderRequest goiFamily(String tenNguoiMoi) {
        CreateOrderRequest req = goiLe();
        var item = req.getItems().get(0);
        item.setProductVersionId(familyVersionId);
        var con = new OrderItemParticipantRequest();
        con.setRelationshipLabel("Con");
        con.setNewCustomer(new OrderItemParticipantRequest.NguoiMoi(
                tenNguoiMoi, null, java.time.LocalDate.of(2016, 5, 1), "nam"));
        item.setParticipants(new ArrayList<>(List.of(new OrderItemParticipantRequest(buyer, null), con)));
        return req;
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : List.of(
                    "DELETE FROM payment_allocations WHERE tenant_id = " + TENANT,
                    "DELETE FROM payments WHERE tenant_id = " + TENANT,
                    "DELETE FROM contract_documents WHERE tenant_id = " + TENANT,
                    "DELETE FROM contract_discounts WHERE tenant_id = " + TENANT,
                    "DELETE FROM operation_requests WHERE tenant_id = " + TENANT,
                    "DELETE FROM contracts WHERE tenant_id = " + TENANT,
                    "DELETE FROM order_item_participants WHERE tenant_id = " + TENANT,
                    "DELETE FROM sales_attributions WHERE tenant_id = " + TENANT,
                    "DELETE FROM order_items WHERE tenant_id = " + TENANT,
                    "DELETE FROM orders WHERE tenant_id = " + TENANT,
                    "DELETE FROM promotions WHERE tenant_id = " + TENANT,
                    "DELETE FROM audit_logs WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(sql);
                } catch (java.sql.SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private static long mot(Statement st, String sql) throws java.sql.SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static String chuoi(Statement st, String sql) throws java.sql.SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
