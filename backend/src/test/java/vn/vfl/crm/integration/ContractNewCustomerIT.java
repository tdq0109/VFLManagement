package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.sales.CreateOrderRequest;
import vn.vfl.crm.dto.sales.OrderItemRequest;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.customer.CustomerService;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FN03 / FL02 — lập hợp đồng cho KHÁCH MỚI: một lần lưu tạo khách + lead + đơn + hợp đồng.
 *
 * <p>Chạy với vai trò STAFF của {@link CustomerScopeFixtures} (CUSTOMER_CREATE +
 * CUSTOMER_READ_ASSIGNED tại CLB 1), đúng kiểu tài khoản sale. Ngoài việc bốn bản ghi có mặt, hai
 * điều được kiểm là lý do của thiết kế: người lập THẤY khách vừa tạo ở màn Khách hàng (phạm vi
 * theo phân công), và SĐT trùng làm lùi TẤT CẢ — không để lại khách hay lead mồ côi.
 */
@RequiresTestDatabase
@DisplayName("Hợp đồng cho khách mới: khách + lead + đơn + hợp đồng trong một transaction")
class ContractNewCustomerIT {

    private static final long TENANT = 907L;

    @Autowired private vn.vfl.crm.service.sales.contract.SaleBanHopDong saleSellers;
    @Autowired private TenantFixtures tenants;
    @Autowired private HopDongCommandService commandService;
    @Autowired private CustomerService customerService;
    @Autowired private vn.vfl.crm.service.sales.contract.HopDongQueryService queryService;
    @Autowired private vn.vfl.crm.service.contractimport.ContractImportPreviewService importPreview;
    @Autowired private vn.vfl.crm.service.contractimport.ContractImportService importer;
    @Autowired private vn.vfl.crm.service.contractimport.ContractImportHistoryService importHistory;
    @Autowired private vn.vfl.crm.service.hr.PiiCipher pii;

    private CustomerScopeFixtures world;
    private long sourceId;
    private long versionId;
    private long familyVersionId;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t907");
        /* Sale lập hợp đồng cho khách mới cần thêm quyền Lead và bán hàng tại CLB — module Lead
           xét CLB theo GRANT trong DB, không theo authority trên token. */
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String code : List.of("LEAD_CREATE", "LEAD_VIEW", "SALES_WRITE", "PAYMENT_COLLECT")) {
                st.executeUpdate("INSERT INTO permissions (code, description, created_at, updated_at)"
                        + " VALUES ('" + code + "', '" + code + "', now(), now()) ON CONFLICT (code) DO NOTHING");
                st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                        + " SELECT " + TENANT + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF)
                        + ", id FROM permissions WHERE code = '" + code + "'"
                        + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            }
        }
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            sourceId = mot(st, "INSERT INTO lead_sources (tenant_id, code, name) VALUES ("
                    + TENANT + ", 'WALKIN', 'Khách vãng lai') RETURNING id");
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-NC', 'Gói khách mới 1 tháng', 'membership', 'MBS') RETURNING id");
            versionId = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", "
                    + sp + ", 1, now() - interval '1 day', 1000000, 0, 1, 0) RETURNING id");
            long spf = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-FAM', 'Gói Family 3 người', 'membership', 'MBS') RETURNING id");
            familyVersionId = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days, max_participants) VALUES ("
                    + TENANT + ", " + spf + ", 1, now() - interval '1 day', 3000000, 0, 1, 0, 3) RETURNING id");
            st.executeUpdate("INSERT INTO plan_branch_access (tenant_id, product_version_id, branch_id)"
                    + " VALUES (" + TENANT + ", " + versionId + ", " + world.branch1(TENANT) + ")"
                    + " ON CONFLICT DO NOTHING");
        } catch (java.sql.SQLException e) {
            // plan_branch_access có thể có cột bắt buộc khác ở schema này; bán không cần nó thì bỏ qua.
            if (!e.getMessage().contains("plan_branch_access")) throw e;
        }
        TenantUserPrincipal p = world.principalWithAuthorities(TENANT, CustomerScopeFixtures.ROLE_STAFF,
                Set.of("LEAD_CREATE", "SALES_WRITE", "CUSTOMER_CREATE", "CUSTOMER_READ_ASSIGNED"),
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
    @DisplayName("tạo khách + lead new_sale + đơn gắn lead + hợp đồng draft; người lập thấy khách")
    void taoDuBon() throws Exception {
        var hd = commandService.tao(yeuCau("Nguyễn Khách Mới", "0912345678"), null);

        assertThat(hd.trangThai()).isEqualTo("bao-gia");
        long customerId = Long.parseLong(hd.customerId());

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT full_name FROM customers WHERE id = " + customerId))
                    .isEqualTo("Nguyễn Khách Mới");
            assertThat(chuoi(st, "SELECT email || '|' || address FROM customers WHERE id = " + customerId))
                    .as("trường hồ sơ ngoài họ tên/SĐT").isEqualTo("moi@example.test|12 Lê Lợi");
            assertThat(chuoi(st, "SELECT opportunity_type || '|' || branch_id || '|' || source_id FROM leads"
                    + " WHERE customer_id = " + customerId))
                    .isEqualTo("new_sale|" + world.branch1(TENANT) + "|" + sourceId);
            assertThat(chuoi(st, "SELECT count(*) FROM orders o JOIN leads l ON l.id = o.lead_id"
                    + " WHERE o.customer_id = " + customerId)).as("đơn gắn lead").isEqualTo("1");
            assertThat(chuoi(st, "SELECT count(*) FROM customer_care_assignments a JOIN customer_branches cb"
                    + " ON cb.id = a.customer_branch_id WHERE cb.customer_id = " + customerId
                    + " AND a.employee_id = " + world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF)))
                    .as("người lập được gán phụ trách").isEqualTo("1");
        }

        var ds = customerService.search("0912345678", PageRequest.of(0, 10)).getContent();
        assertThat(ds).as("sale thấy khách mình vừa lập ở màn Khách hàng")
                .extracting(x -> x.getId()).containsExactly(customerId);
    }

    @Test
    @DisplayName("SĐT đã thuộc khách khác: 409 và KHÔNG còn khách/lead/đơn nào mới")
    void trungSdtThiLuiHet() throws Exception {
        commandService.tao(yeuCau("Khách Một", "0912000111"), null);
        int khach, lead, don;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            khach = Integer.parseInt(chuoi(st, "SELECT count(*) FROM customers WHERE tenant_id = " + TENANT));
            lead = Integer.parseInt(chuoi(st, "SELECT count(*) FROM leads WHERE tenant_id = " + TENANT));
            don = Integer.parseInt(chuoi(st, "SELECT count(*) FROM orders WHERE tenant_id = " + TENANT));
        }

        assertThatThrownBy(() -> commandService.tao(yeuCau("Khách Hai", "0912000111"), null))
                .hasMessageContaining("Số điện thoại đã có hồ sơ khác");

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT count(*) FROM customers WHERE tenant_id = " + TENANT)).isEqualTo(String.valueOf(khach));
            assertThat(chuoi(st, "SELECT count(*) FROM leads WHERE tenant_id = " + TENANT)).isEqualTo(String.valueOf(lead));
            assertThat(chuoi(st, "SELECT count(*) FROM orders WHERE tenant_id = " + TENANT)).isEqualTo(String.valueOf(don));
        }
    }

    @Test
    @DisplayName("gửi cả customerId lẫn newCustomer bị từ chối")
    void khongGuiCaHai() {
        var req = yeuCau("Ai Đó", "0912000222");
        req.setCustomerId(world.customerAtB1(TENANT));
        assertThatThrownBy(() -> commandService.tao(req, null)).hasMessageContaining("không gửi cả hai");
    }

    @Test
    @DisplayName("under 18: the contract is made, the guardian is listed as missing and the lead's Sale gets a task")
    void underAgeIsNotRefused() throws Exception {
        var req = yeuCau("Bé Mười Lăm", "0914000015");
        req.getNewCustomer().setDateOfBirth(
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusYears(15));
        var hd = commandService.tao(req, null);
        long khach = Long.parseLong(hd.customerId());
        assertThat(queryService.detail(Long.parseLong(hd.id())).thongTinKhachThieu()).contains("người giám hộ");

        String task = "SELECT count(*) FROM lead_tasks t JOIN leads l ON l.id = t.lead_id WHERE l.customer_id = " + khach
                + " AND t.status = 'open' AND t.title = '"
                + vn.vfl.crm.service.customer.HoSoKhachService.GUARDIAN_TASK_TITLE + "'";
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, task)).as("reminder in the Sale's tasks").isEqualTo("1");
            st.executeUpdate("UPDATE customers SET guardian_name = 'Nguyễn Thị Mẹ' WHERE id = " + khach);
        }
        assertThat(queryService.detail(Long.parseLong(hd.id())).thongTinKhachThieu())
                .as("guardian added: no longer missing").doesNotContain("người giám hộ");
    }

    @Test
    @DisplayName("new customer under 18 with the guardian typed in the contract form: stored on the profile, no task")
    void underAgeWithGuardian() throws Exception {
        var req = yeuCau("Bé Có Giám Hộ", "0914000017");
        req.getNewCustomer().setDateOfBirth(
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusYears(12));
        req.getNewCustomer().setGuardianName("Trần Văn Bố");
        req.getNewCustomer().setGuardianPhone("+84 912 000 018");
        req.getNewCustomer().setGuardianIdNumber("gd 777888");
        req.getNewCustomer().setGuardianRelation("Bố");
        var hd = commandService.tao(req, null);
        long khach = Long.parseLong(hd.customerId());
        assertThat(queryService.detail(Long.parseLong(hd.id())).thongTinKhachThieu())
                .doesNotContain("người giám hộ", "họ tên");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT guardian_name || '|' || guardian_phone || '|' || guardian_relation"
                    + " || '|' || (guardian_id_number_encrypted IS NOT NULL) FROM customers WHERE id = " + khach))
                    .isEqualTo("Trần Văn Bố|+84912000018|Bố|true");
            assertThat(chuoi(st, "SELECT count(*) FROM lead_tasks t JOIN leads l ON l.id = t.lead_id"
                    + " WHERE l.customer_id = " + khach)).as("no reminder").isEqualTo("0");
        }
    }

    @Test
    @DisplayName("Family: khách mới + người đi kèm CHƯA có hồ sơ → tạo hồ sơ cho cả hai, đủ chỗ ngồi")
    void familyNguoiMoi() throws Exception {
        var req = yeuCau("Bố Mới", "0914000001");
        var item = req.getItems().get(0);
        item.setProductVersionId(familyVersionId);
        var con = new vn.vfl.crm.dto.sales.OrderItemParticipantRequest();
        con.setRelationshipLabel("Con");
        con.setNewCustomer(new vn.vfl.crm.dto.sales.OrderItemParticipantRequest.NguoiMoi(
                "Bé Tập Lần Đầu", null, java.time.LocalDate.of(2015, 3, 1), "nu"));
        item.setParticipants(new java.util.ArrayList<>(List.of(con)));

        var hd = commandService.tao(req, null);
        long buyer = Long.parseLong(hd.customerId());

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT string_agg(cu.full_name || ':' || coalesce(p.relationship_label, '-'),"
                    + " ',' ORDER BY p.seat_no) FROM order_item_participants p JOIN customers cu ON cu.id = p.customer_id"
                    + " JOIN order_items oi ON oi.id = p.order_item_id JOIN orders o ON o.id = oi.order_id"
                    + " WHERE o.customer_id = " + buyer))
                    .isEqualTo("Bố Mới:-,Bé Tập Lần Đầu:Con");
            assertThat(chuoi(st, "SELECT count(*) FROM customer_branches cb JOIN customers cu ON cu.id = cb.customer_id"
                    + " WHERE cu.full_name = 'Bé Tập Lần Đầu' AND cb.branch_id = " + world.branch1(TENANT)))
                    .as("người mới gắn vào CLB bán").isEqualTo("1");
            assertThat(chuoi(st, "SELECT guardian_customer_id FROM customers WHERE full_name = 'Bé Tập Lần Đầu'"
                    + " AND tenant_id = " + TENANT))
                    .as("người đi kèm mới dưới 18 tuổi nhận người mua làm người giám hộ (SYS-08)")
                    .isEqualTo(String.valueOf(buyer));
        }
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("lập từ Lead: đơn gắn đúng lead; lead chưa có CLB nhận CLB bán")
    void lapTuLeadGanLeadVaClb() throws Exception {
        var dau = commandService.tao(yeuCau("Khách Lead", "0911111111"), null);
        long customerId = Long.parseLong(dau.customerId());
        long leadId;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            leadId = mot(st, "SELECT id FROM leads WHERE customer_id = " + customerId);
            /* tdq0109: lead mới có thể chưa gắn CLB (kho chung) — V23 bỏ NOT NULL. */
            st.executeUpdate("UPDATE leads SET branch_id = NULL WHERE id = " + leadId);
        }

        var hd = commandService.tao(yeuCauChoKhach(customerId, leadId), null);

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT lead_id FROM orders WHERE id = (SELECT order_id FROM contracts WHERE id = "
                    + hd.id() + ")")).isEqualTo(String.valueOf(leadId));
            assertThat(chuoi(st, "SELECT branch_id FROM leads WHERE id = " + leadId))
                    .as("lead nhận CLB bán — lead Won bắt buộc có CLB")
                    .isEqualTo(String.valueOf(world.branch1(TENANT)));
        }
    }

    @Test
    @DisplayName("màn Hợp đồng: khách đang có lead chưa xong → báo lead đó, lưu không gửi leadId vẫn gắn đơn vào lead")
    void khachCoLeadMoThiGanVaoLead() throws Exception {
        var dau = commandService.tao(yeuCau("Khách Đang Chăm", "0944444444"), null);
        long customerId = Long.parseLong(dau.customerId());
        long leadId;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            leadId = mot(st, "SELECT id FROM leads WHERE customer_id = " + customerId);
            st.executeUpdate("UPDATE leads SET stage = 'contacted' WHERE id = " + leadId);
        }

        var mo = queryService.leadDangMo(customerId, world.branch1(TENANT));
        assertThat(mo).isNotNull();
        assertThat(mo.id()).isEqualTo(String.valueOf(leadId));
        assertThat(mo.giaiDoan()).isEqualTo("contacted");

        CreateOrderRequest req = yeuCauChoKhach(customerId, 0);
        req.setLeadId(null);
        var hd = commandService.tao(req, null);

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT lead_id FROM orders WHERE id = (SELECT order_id FROM contracts WHERE id = "
                    + hd.id() + ")"))
                    .as("đơn gắn lead đang mở → thu tiền xác nhận là lead Thành công, doanh thu tính cho lead")
                    .isEqualTo(String.valueOf(leadId));
            // Lead đã đóng thì không còn gì để báo hay gắn.
            st.executeUpdate("UPDATE leads SET stage = 'lost', closed_at = now(), lost_reason = 'test' WHERE id = " + leadId);
        }
        assertThat(queryService.leadDangMo(customerId, world.branch1(TENANT))).isNull();
    }

    @Test
    @DisplayName("lập từ Lead: leadId của KHÁCH KHÁC bị từ chối, không gắn bừa")
    void leadCuaKhachKhacBiTuChoi() throws Exception {
        var a = commandService.tao(yeuCau("Khách A", "0922222222"), null);
        var b = commandService.tao(yeuCau("Khách B", "0933333333"), null);
        long leadA;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            leadA = mot(st, "SELECT id FROM leads WHERE customer_id = " + a.customerId());
        }
        long khachB = Long.parseLong(b.customerId());

        assertThatThrownBy(() -> commandService.tao(yeuCauChoKhach(khachB, leadA), null))
                .isInstanceOf(vn.vfl.crm.exception.FieldValidationException.class)
                .hasMessageContaining("Lead không thuộc khách");
    }

    @Test
    @DisplayName("khách mới thiếu CCCD / ngày cấp / email: vẫn lập được hợp đồng, chi tiết liệt kê phần bổ sung sau")
    void thieuThongTinCaNhanBoSungSau() throws Exception {
        var req = yeuCau("Khách Thiếu", "0955000111");
        req.getNewCustomer().setCccd(null);
        req.getNewCustomer().setNgayCapCccd(null);
        req.getNewCustomer().setEmail(null);

        var hd = commandService.tao(req, null);

        assertThat(queryService.detail(Long.valueOf(hd.id())).thongTinKhachThieu())
                .contains("số CCCD", "ngày cấp CCCD", "email")
                .doesNotContain("họ tên", "số điện thoại");
    }

    @Test
    @DisplayName("nhập Excel — xem trước: dòng sẵn sàng, lỗi, bỏ qua, ghép cọc + hoàn thiện, trùng số hợp đồng")
    void nhapExcelXemTruoc() throws Exception {
        var hd = commandService.tao(yeuCau("Khách Đã Có", "0977000111"), null);
        String daCo;
        String tenSale;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            daCo = chuoi(st, "SELECT contract_no FROM contracts WHERE id = " + hd.id());
            tenSale = chuoi(st, "SELECT full_name FROM employees WHERE id = "
                    + world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        }
        String b1 = String.valueOf(world.branch1(TENANT));
        var rows = List.of(
                dong(1, "Khách Mới Một", "0901000001", "HD-NHAP-1", "MBS", "SP-NC", "PAY FULL", "KÍCH HOẠT", tenSale),
                dong(2, "Khách Thiếu TT", "0901000002", "HD-NHAP-2", "MBS", "SP-NC", "PAY FULL", null, tenSale),
                dong(3, "DAILY", "X", "x", "BÁN LẺ", "DAILY", "PAY FULL", "KÍCH HOẠT", null),
                // Deposit + completion add up to what was sold (16/12/2026: above the list price is refused).
                doiDoanhSo(dong(4, "Khách Cọc", "0901000004", "ĐẶT CỌC", "MBS", "SP-NC", "ĐẶT CỌC", "KÍCH HOẠT", tenSale), "300000"),
                doiDoanhSo(dong(5, "Khách Cọc", "0901000004", "HD-NHAP-5", "MBS", "SP-NC", "HOÀN THIỆN HỢP ĐỒNG", "KÍCH HOẠT", tenSale), "600000"),
                dong(6, "Khách Đã Có", "0977000111", daCo, "MBS", "SP-NC", "PAY FULL", "KÍCH HOẠT", tenSale),
                dong(7, "Khách Sai Mã", "0901000007", "HD-NHAP-7", "MBS", "KHONG-CO", "PAY FULL", "KÍCH HOẠT", tenSale));

        var kq = importPreview.preview(new vn.vfl.crm.dto.contractimport.ContractImportViews.PreviewRequest(b1, rows));

        var theoDong = new java.util.HashMap<Integer, vn.vfl.crm.dto.contractimport.ContractImportViews.PreviewRow>();
        kq.rows().forEach(r -> theoDong.put(r.rowNo(), r));
        assertThat(theoDong.get(1).status()).isEqualTo("ready");
        assertThat(theoDong.get(1).customer().isNew()).isTrue();
        assertThat(theoDong.get(1).sellers()).singleElement().satisfies(x -> assertThat(x.employeeId()).isNotNull());
        assertThat(theoDong.get(2).status()).isEqualTo("error");
        assertThat(theoDong.get(3).kind()).as("bán lẻ nhập ở đợt 2").isEqualTo("retail");
        assertThat(theoDong.get(4).groupKey()).as("cọc ghép với hoàn thiện").isEqualTo(theoDong.get(5).groupKey());
        assertThat(theoDong.get(4).contractNo()).isEqualTo("HD-NHAP-5");
        assertThat(theoDong.get(6).status()).isEqualTo("duplicate");
        assertThat(theoDong.get(6).customer().isNew()).as("khách cũ tìm theo SĐT").isFalse();
        assertThat(theoDong.get(6).duplicate().fields()).filteredOn(f -> f.label().equals("Khách"))
                .singleElement().satisfies(f -> assertThat(f.same()).isTrue());
        assertThat(theoDong.get(7).errors()).anySatisfy(e -> assertThat(e).contains("KHONG-CO"));
        assertThat(kq.ready()).isEqualTo(3);
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow dong(int no, String ten, String sdt,
            String soHd, String loaiThe, String maGoi, String thanhToan, String trangThai, String sale) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(no, "2026-11-02", ten, sdt, null, null,
                "WALK IN", "BẢNG BIỂN", "100" + no, soHd, loaiThe, maGoi, "NEW", thanhToan, "CHUYỂN KHOẢN",
                new java.math.BigDecimal("1000000"), new java.math.BigDecimal("900000"), sale, null, null, null,
                null, null, null, "2026-11-03", null, null, trangThai, null, null, null);
    }

    @Test
    @DisplayName("nhập Excel — ghi: hợp đồng đã bán xong (thu tự xác nhận, gói chạy từ ngày bắt đầu), cọc + hoàn thiện, trùng giữ nguyên, giảm vượt hạn mức lệnh nhập tự duyệt có nhật ký")
    void nhapExcelGhi() throws Exception {
        var daCoHd = commandService.tao(yeuCau("Khách Trùng Số", "0977000222"), null);
        String daCo;
        String tenSale;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            // Gói kích hoạt được: chính sách P02 tính từ lúc kích hoạt + gói có quyền lợi.
            st.executeUpdate("UPDATE tenants SET settings = COALESCE(settings, '{}'::jsonb) || jsonb_build_object("
                    + "'membership', jsonb_build_object('activation', jsonb_build_object('configured', true,"
                    + " 'startDateRule', 'ACTIVATION_TIME'))) WHERE id = " + TENANT);
            long dichVu = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'CLASS', 'Lớp nhóm', true, now(), now()) RETURNING id");
            st.executeUpdate("INSERT INTO plan_benefits (tenant_id, product_version_id, service_type_id, usage_kind,"
                    + " total_units) VALUES (" + TENANT + ", " + versionId + ", " + dichVu + ", 'class', 10)");
            // Đợt 2: vé ngày bán lẻ và phí chuyển nhượng (tìm theo loại phí, không theo mã).
            long daily = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'DAILY', 'Vé ngày', 'day_pass', 'RETAIL') RETURNING id");
            st.executeUpdate("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate) VALUES (" + TENANT + ", " + daily
                    + ", 1, now() - interval '1 day', 150000, 0.08)");
            long phi = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category,"
                    + " service_fee_kind) VALUES (" + TENANT + ", 'PHI-CN', 'Phí chuyển nhượng', 'service_fee', 'MBS',"
                    + " 'transfer') RETURNING id");
            st.executeUpdate("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate) VALUES (" + TENANT + ", " + phi
                    + ", 1, now() - interval '1 day', 500000, 0.08)");
            // 16/12/2026: a package with VAT — the sheet's DOANH SỐ includes it, the list price does not.
            long spVat = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-VAT', 'Gói có VAT', 'membership', 'MBS') RETURNING id");
            long vatVersion = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + spVat
                    + ", 1, now() - interval '1 day', 1000000, 0.08, 1, 0) RETURNING id");
            st.executeUpdate("INSERT INTO plan_benefits (tenant_id, product_version_id, service_type_id, usage_kind,"
                    + " total_units) VALUES (" + TENANT + ", " + vatVersion + ", " + dichVu + ", 'class', 10)");
            daCo = chuoi(st, "SELECT contract_no FROM contracts WHERE id = " + daCoHd.id());
            // 17/12/2026: the existing customer has an ID number on file (row 16 carries it under another name).
            st.executeUpdate("UPDATE customers SET identity_lookup_hash = '" + pii.bam("012345678901") + "'"
                    + " WHERE id = (SELECT o.customer_id FROM contracts c JOIN orders o ON o.id = c.order_id"
                    + " WHERE c.id = " + daCoHd.id() + ")");
            tenSale = chuoi(st, "SELECT full_name FROM employees WHERE id = "
                    + world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF));
        }
        java.time.LocalDate ngay = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(10);
        var rows = List.of(
                dongGhi(1, "Khách Nhập Một", "0902000001", "HD-GHI-1", "PAY FULL", "800000", ngay, tenSale),
                dongGhi(2, "Khách Nhập Cọc", "0902000002", "ĐẶT CỌC", "ĐẶT CỌC", "300000", ngay, tenSale),
                dongGhi(3, "Khách Nhập Cọc", "0902000002", "HD-GHI-3", "HOÀN THIỆN HỢP ĐỒNG", "600000", ngay.plusDays(1), tenSale),
                dongGhi(4, "Khách Trùng Số", "0977000222", daCo, "PAY FULL", "900000", ngay, tenSale),
                dongGhi(5, "Khách Giảm Sâu", "0902000005", "HD-GHI-5", "PAY FULL", "500000", ngay, tenSale),
                dongBan(6, "DAILY", "x", "x", "BÁN LẺ", "DAILY", "162000", ngay, "TIỀN MẶT", null),
                dongBan(7, "Khách Trùng Số", "0977000222", "CN", "MBS", "CN", "540000", ngay, "CHUYỂN KHOẢN", tenSale),
                dongBan(8, "Người Lạ", "0902000099", "CN", "BÁN LẺ", "CN", "540000", ngay, "CHUYỂN KHOẢN", null),
                baoLuu(dongGhi(9, "Khách Nhập Bảo Lưu", "0902000009", "HD-GHI-9", "PAY FULL", "800000", ngay, tenSale)),
                doiGoi(dongGhi(10, "Khách Có VAT", "0902000010", "HD-GHI-10", "PAY FULL", "1080000", ngay, tenSale), "SP-VAT"),
                doiGoi(dongGhi(11, "Khách Lẻ Đồng", "0902000011", "HD-GHI-11", "PAY FULL", "900011", ngay, tenSale), "SP-VAT"),
                dongGhi(12, "Khach Trung So Go Sai", "0977000222", "HD-GHI-12", "PAY FULL", "900000", ngay, tenSale),
                // 17/12/2026: a passport number; the same new customer in two contracts; another name on that phone;
                // an ID number already on file under another name and phone.
                doiCccd(dongGhi(13, "Khách Hộ Chiếu", "0902000013", "HD-GHI-13", "PAY FULL", "800000", ngay, tenSale), "GD 472336"),
                doiCccd(dongGhi(14, "Khách Hộ Chiếu", "0902000013", "HD-GHI-14", "PAY FULL", "800000", ngay, tenSale), "GD472336"),
                dongGhi(15, "Người Chung Số", "0902000013", "HD-GHI-15", "PAY FULL", "800000", ngay, tenSale),
                doiCccd(dongGhi(16, "Tên Ghi Khác", "0902000016", "HD-GHI-16", "PAY FULL", "800000", ngay, tenSale), "012 345 678 901"),
                // 18/12/2026: a deposit with no completion row still activates the package.
                dongGhi(17, "Khách Chỉ Cọc", "0902000017", "ĐẶT CỌC", "ĐẶT CỌC", "300000", ngay, tenSale));
        // The deposit and its completion share the start date (the sale date differs).
        rows = new java.util.ArrayList<>(rows);
        rows.set(2, doiNgayBatDau(rows.get(2), ngay));

        String b1 = String.valueOf(world.branch1(TENANT));
        var xem = importPreview.preview(new vn.vfl.crm.dto.contractimport.ContractImportViews.PreviewRequest(b1, rows));
        var xemTheoDong = new java.util.HashMap<Integer, vn.vfl.crm.dto.contractimport.ContractImportViews.PreviewRow>();
        xem.rows().forEach(r -> xemTheoDong.put(r.rowNo(), r));
        assertThat(java.util.List.of(7, 8, 9)).as("16/12/2026: fee rows and a frozen contract are skipped")
                .allSatisfy(n -> assertThat(xemTheoDong.get(n).status()).isEqualTo("skipped"));
        assertThat(xemTheoDong.get(10).status()).as("DOANH SỐ with VAT = list price + VAT: not above the list price")
                .isEqualTo("ready");
        assertThat(xemTheoDong.get(12).customerOptions()).as("phone of a customer with another name: pick one")
                .singleElement().satisfies(k -> assertThat(k.name()).isEqualTo("Khách Trùng Số"));
        assertThat(xemTheoDong.get(12).issues()).anySatisfy(i -> assertThat(i.field()).isEqualTo("phone"));
        String khachTrung = xemTheoDong.get(12).customerOptions().get(0).id();
        assertThat(java.util.List.of(13, 14, 15, 16)).as("passport, repeated customer, shared phone, known ID number: all importable")
                .allSatisfy(n -> assertThat(xemTheoDong.get(n).status()).as("row " + n).isEqualTo("ready"));
        assertThat(xemTheoDong.get(15).issues()).as("another name on a phone of the file is shown")
                .anySatisfy(i -> assertThat(i.field()).isEqualTo("phone"));
        assertThat(xemTheoDong.get(16).idMatch()).as("known ID number: that customer and their packages")
                .satisfies(m -> {
                    assertThat(m.customer().id()).isEqualTo(khachTrung);
                    assertThat(m.packages()).as("that contract is unpaid: no package yet").isEmpty();
                });
        assertThat(xemTheoDong.get(16).issues()).anySatisfy(i -> assertThat(i.field()).isEqualTo("idNumber"));

        var kq = importer.commit(new vn.vfl.crm.dto.contractimport.ContractImportViews.CommitRequest(
                b1, rows, java.util.Map.of(), java.util.Map.of(), java.util.Map.of("12", khachTrung),
                "doanh-so.xlsx"));

        assertThat(kq.groups()).extracting(g -> (g.contractNo() != null ? g.contractNo() : g.kind() + g.rowNos())
                        + "=" + g.status())
                .containsExactlyInAnyOrder("HD-GHI-1=created", "HD-GHI-3=created", daCo + "=kept", "HD-GHI-5=created",
                        "retail[6]=created", "HD-GHI-10=created", "HD-GHI-11=created", "HD-GHI-12=created",
                        "HD-GHI-13=created", "HD-GHI-14=created", "HD-GHI-15=created", "HD-GHI-16=created",
                        "deposit[17]=created");
        assertThat(kq.batchId()).as("the import is kept in the history").isNotNull();
        var lichSu = importHistory.list(world.branch1(TENANT), 1, 20);
        assertThat(lichSu.items()).first().satisfies(x -> {
            assertThat(x.fileName()).isEqualTo("doanh-so.xlsx");
            assertThat(x.created()).isEqualTo(12);
        });
        var chiTiet = importHistory.detail(Long.valueOf(kq.batchId()));
        assertThat(chiTiet.rows()).hasSize(rows.size());
        assertThat(chiTiet.groups()).hasSize(kq.groups().size());
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT c.workflow_status || '|' || c.signature_mode FROM contracts c"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-1'"))
                    .as("đã bán xong, ký giấy").isEqualTo("completed|paper");
            assertThat(chuoi(st, "SELECT count(*) || '|' || sum(p.amount)::bigint || '|' || min(p.status)"
                    + " || '|' || to_char(min(p.paid_at) at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD')"
                    + " FROM payments p JOIN contracts c ON c.order_id = p.order_id"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-1'"))
                    .as("một phiếu, đã xác nhận, ngày theo sheet").isEqualTo("1|800000|confirmed|" + ngay);
            assertThat(chuoi(st, "SELECT m.status || '|' || to_char(m.valid_from at time zone 'Asia/Ho_Chi_Minh',"
                    + " 'YYYY-MM-DD') FROM memberships m JOIN order_items i ON i.id = m.order_item_id"
                    + " JOIN contracts c ON c.order_id = i.order_id"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-1'"))
                    .as("gói chạy từ ngày bắt đầu").isEqualTo("active|" + ngay);
            assertThat(chuoi(st, "SELECT count(*) || '|' || sum(p.amount)::bigint FROM payments p"
                    + " JOIN contracts c ON c.order_id = p.order_id"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-3' AND p.status = 'confirmed'"))
                    .as("cọc + hoàn thiện = một hợp đồng, hai phiếu").isEqualTo("2|900000");
            assertThat(chuoi(st, "SELECT c.workflow_status || '|' || r.status || '|' || (r.decided_by = r.requested_by)"
                    + " FROM contracts c JOIN discount_approval_requests r ON r.order_id = c.order_id"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-5'"))
                    .as("giảm 50% vượt hạn mức: lệnh nhập tự duyệt (cùng người lập)").isEqualTo("completed|approved|true");
            assertThat(chuoi(st, "SELECT count(*) FROM audit_logs a JOIN discount_approval_requests r ON r.id = a.entity_id"
                    + " JOIN contracts c ON c.order_id = r.order_id WHERE c.tenant_id = " + TENANT
                    + " AND c.contract_no = 'HD-GHI-5' AND a.action = 'DISCOUNT_APPROVE'"
                    + " AND a.entity_type = 'DiscountApprovalRequest'"
                    + " AND (a.after_data ->> 'selfDecision')::boolean AND a.after_data ->> 'source' = 'contract_import'"))
                    .as("tự duyệt có nhật ký để kiểm sau").isEqualTo("1");
            assertThat(chuoi(st, "SELECT o.order_kind || '|' || coalesce(o.customer_id::text, '-') || '|' || p.method"
                    + " || '|' || p.amount::bigint || '|' || p.status || '|' || coalesce(p.cash_session_id::text, '-')"
                    + " || '|' || to_char(o.sold_at at time zone 'Asia/Ho_Chi_Minh', 'YYYY-MM-DD')"
                    + " FROM payments p JOIN orders o ON o.id = p.order_id WHERE p.tenant_id = " + TENANT
                    + " AND p.idempotency_key LIKE 'import:%:6:DAILY:%'"))
                    .as("vé ngày: đơn bán khách vãng lai, tiền mặt không vào ca hôm nay, ngày theo sheet")
                    .isEqualTo("sale|-|cash|162000|confirmed|-|" + ngay);
            assertThat(chuoi(st, "SELECT count(*) || '|' || coalesce(sum(p.amount)::bigint, 0) || '|' || c.workflow_status"
                    + " || '|' || (SELECT count(*) FROM discount_approval_requests r WHERE r.order_id = c.order_id)"
                    + " FROM contracts c LEFT JOIN payments p ON p.order_id = c.order_id AND p.status = 'confirmed'"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-10' GROUP BY c.workflow_status, c.order_id"))
                    .as("1.080.000 with VAT 8% = list price 1.000.000: no discount, paid in full").isEqualTo("1|1080000|completed|0");
            assertThat(chuoi(st, "SELECT sum(p.amount)::bigint || '|' || c.workflow_status FROM contracts c"
                    + " JOIN payments p ON p.order_id = c.order_id AND p.status = 'confirmed'"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-11' GROUP BY c.workflow_status"))
                    .as("VAT rounding: 900.011 → 833.344 + 66.668 = 900.012, the receipt takes the extra đồng")
                    .isEqualTo("900012|completed");
            assertThat(chuoi(st, "SELECT count(*) FROM contracts c JOIN orders o ON o.id = c.order_id"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = 'HD-GHI-12' AND o.customer_id = " + khachTrung))
                    .as("the customer picked for the shared phone").isEqualTo("1");
            String khach = "SELECT c.contract_no || '=' || o.customer_id FROM contracts c JOIN orders o ON o.id = c.order_id"
                    + " WHERE c.tenant_id = " + TENANT + " AND c.contract_no = ";
            String k13 = chuoi(st, khach + "'HD-GHI-13'").split("=")[1];
            assertThat(chuoi(st, khach + "'HD-GHI-14'")).as("one customer, two contracts of the file").isEqualTo("HD-GHI-14=" + k13);
            assertThat(chuoi(st, "SELECT identity_lookup_hash FROM customers WHERE id = " + k13))
                    .as("passport number kept, normalised").isEqualTo(pii.bam("GD472336"));
            assertThat(chuoi(st, khach + "'HD-GHI-15'")).as("another name on the same phone: a second customer")
                    .isNotEqualTo("HD-GHI-15=" + k13);
            assertThat(chuoi(st, khach + "'HD-GHI-16'")).as("known ID number: the package goes to that customer")
                    .isEqualTo("HD-GHI-16=" + khachTrung);
            assertThat(chuoi(st, "SELECT c.workflow_status || '|' || (SELECT string_agg(m.status, ',') FROM memberships m"
                    + " JOIN order_items i ON i.id = m.order_item_id WHERE i.order_id = o.id)"
                    + " FROM contracts c JOIN orders o ON o.id = c.order_id JOIN customers k ON k.id = o.customer_id"
                    + " WHERE k.phone = '0902000017'"))
                    .as("deposit only: package active, balance left to collect").isEqualTo("completed|active");
        }

        long khachMot;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            khachMot = mot(st, "SELECT id FROM customers WHERE tenant_id = " + TENANT + " AND phone = '0902000001'");
        }
        var goiY = saleSellers.suggest(TENANT, khachMot);
        assertThat(goiY.source()).as("no take-care Sale yet: the seller of the latest contract").isEqualTo("last_sale");
        assertThat(goiY.employeeId()).isEqualTo(String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF)));

        var lai = importer.commit(new vn.vfl.crm.dto.contractimport.ContractImportViews.CommitRequest(
                String.valueOf(world.branch1(TENANT)), rows, java.util.Map.of(), java.util.Map.of()));
        assertThat(lai.created()).as("nhập lại cùng file không sinh trùng").isZero();
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow dongGhi(int no, String ten, String sdt,
            String soHd, String thanhToan, String doanhSo, java.time.LocalDate ngay, String sale) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(no, ngay.toString(), ten, sdt, null, null,
                "WALK IN", "BẢNG BIỂN", "200" + no, soHd, "MBS", "SP-NC", "NEW", thanhToan, "CHUYỂN KHOẢN",
                new java.math.BigDecimal("1000000"), new java.math.BigDecimal(doanhSo), sale, null, null, null,
                null, null, null, ngay.toString(), null, null, "KÍCH HOẠT", null, null, "T.Test");
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow dongBan(int no, String ten, String sdt,
            String soHd, String loaiThe, String maGoi, String doanhSo, java.time.LocalDate ngay, String hinhThuc,
            String sale) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(no, ngay.toString(), ten, sdt, null, null,
                null, null, "x", soHd, loaiThe, maGoi, "NEW", "PAY FULL", hinhThuc,
                new java.math.BigDecimal(doanhSo), new java.math.BigDecimal(doanhSo), sale, null, null, null,
                null, null, null, null, null, null, "KÍCH HOẠT", null, null, null);
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow baoLuu(
            vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow r) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(r.rowNo(), r.soldOn(), r.fullName(),
                r.phone(), r.idNumber(), r.customerCode(), r.source(), r.sourceDetail(), r.receiptNo(), r.contractNo(),
                r.cardType(), r.productCode(), r.contractType(), r.paymentStatus(), r.paymentMethod(), r.listPrice(),
                r.revenue(), r.sale1(), r.sale2(), r.pt1(), r.pt2(), r.bonusSessions(), r.bonusDays(), r.bonusMonths(),
                r.startOn(), r.endOn(), r.note(), "BẢO LƯU", r.dateOfBirth(), r.address(), r.staffNote());
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow doiCccd(
            vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow r, String cccd) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(r.rowNo(), r.soldOn(), r.fullName(),
                r.phone(), cccd, r.customerCode(), r.source(), r.sourceDetail(), r.receiptNo(), r.contractNo(),
                r.cardType(), r.productCode(), r.contractType(), r.paymentStatus(), r.paymentMethod(), r.listPrice(),
                r.revenue(), r.sale1(), r.sale2(), r.pt1(), r.pt2(), r.bonusSessions(), r.bonusDays(), r.bonusMonths(),
                r.startOn(), r.endOn(), r.note(), r.contractStatus(), r.dateOfBirth(), r.address(), r.staffNote());
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow doiDoanhSo(
            vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow r, String doanhSo) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(r.rowNo(), r.soldOn(), r.fullName(),
                r.phone(), r.idNumber(), r.customerCode(), r.source(), r.sourceDetail(), r.receiptNo(), r.contractNo(),
                r.cardType(), r.productCode(), r.contractType(), r.paymentStatus(), r.paymentMethod(), r.listPrice(),
                new java.math.BigDecimal(doanhSo), r.sale1(), r.sale2(), r.pt1(), r.pt2(), r.bonusSessions(),
                r.bonusDays(), r.bonusMonths(), r.startOn(), r.endOn(), r.note(), r.contractStatus(), r.dateOfBirth(),
                r.address(), r.staffNote());
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow doiGoi(
            vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow r, String maGoi) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(r.rowNo(), r.soldOn(), r.fullName(),
                r.phone(), r.idNumber(), r.customerCode(), r.source(), r.sourceDetail(), r.receiptNo(), r.contractNo(),
                r.cardType(), maGoi, r.contractType(), r.paymentStatus(), r.paymentMethod(), r.listPrice(),
                r.revenue(), r.sale1(), r.sale2(), r.pt1(), r.pt2(), r.bonusSessions(), r.bonusDays(), r.bonusMonths(),
                r.startOn(), r.endOn(), r.note(), r.contractStatus(), r.dateOfBirth(), r.address(), r.staffNote());
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow doiNgayBatDau(
            vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow r, java.time.LocalDate ngay) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(r.rowNo(), r.soldOn(), r.fullName(),
                r.phone(), r.idNumber(), r.customerCode(), r.source(), r.sourceDetail(), r.receiptNo(), r.contractNo(),
                r.cardType(), r.productCode(), r.contractType(), r.paymentStatus(), r.paymentMethod(), r.listPrice(),
                r.revenue(), r.sale1(), r.sale2(), r.pt1(), r.pt2(), r.bonusSessions(), r.bonusDays(), r.bonusMonths(),
                ngay.toString(), r.endOn(), r.note(), r.contractStatus(), r.dateOfBirth(), r.address(), r.staffNote());
    }

    @Test
    @DisplayName("Phát hành lại hợp đồng: chỉ admin công ty, chỉ sau phát hành; ghi đè bằng thông tin khách mới")
    void phatHanhLaiChiAdmin() throws Exception {
        var hd = commandService.tao(yeuCau("Khách Phát Hành Lại", "0966000111"), null);
        Long id = Long.valueOf(hd.id());

        assertThatThrownBy(() -> commandService.phatHanhLai(id))
                .as("nhân viên bán không được")
                .isInstanceOfSatisfying(vn.vfl.crm.exception.ProblemException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(403));

        /* Company-level admin (no branch), granted everything like tools/create_admin_account.sql. */
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        TenantUserPrincipal admin = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(admin, null, admin.getAuthorities()));
        assertThatThrownBy(() -> commandService.phatHanhLai(id))
                .as("báo giá chưa phát hành")
                .isInstanceOf(vn.vfl.crm.exception.StateConflictException.class);

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE contracts SET workflow_status = 'issued', issued_at = now()"
                    + " WHERE id = " + id);
        }
        /* No stored copy yet: prints the missing one (insert only). */
        commandService.phatHanhLai(id);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT count(*) FROM contract_documents WHERE contract_id = " + id))
                    .isEqualTo("1");
        }
        /* Customer fixed after issue → reissue overwrites the stored copy with the new address. */
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE customers SET address = '99 Địa Chỉ Mới' WHERE id = " + hd.customerId());
        }
        commandService.phatHanhLai(id);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT count(*) FROM contract_documents WHERE contract_id = " + id))
                    .as("ghi đè, không thêm bản").isEqualTo("1");
            assertThat(chuoi(st, "SELECT terms_snapshot FROM contract_documents WHERE contract_id = " + id))
                    .contains("99 Địa Chỉ Mới");
            assertThat(chuoi(st, "SELECT (c.content_hash = d.sha256)::text FROM contracts c"
                    + " JOIN contract_documents d ON d.contract_id = c.id WHERE c.id = " + id))
                    .as("mã băm hợp đồng theo bản mới").isEqualTo("true");
        }
    }

    private CreateOrderRequest yeuCauChoKhach(long customerId, long leadId) {
        CreateOrderRequest req = yeuCau(null, null);
        req.setNewCustomer(null);
        req.setCustomerId(customerId);
        req.setLeadId(leadId);
        return req;
    }

    private CreateOrderRequest yeuCau(String ten, String sdt) {
        CreateOrderRequest req = new CreateOrderRequest();
        req.setBranchId(world.branch1(TENANT));
        req.setChannel("contract");
        req.setContractType("new");
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(versionId);
        item.setQuantity(1);
        item.setSaleType("new");
        req.setItems(List.of(item));
        req.setDiscountSource("none");
        CreateOrderRequest.KhachMoi moi = new CreateOrderRequest.KhachMoi();
        moi.setFullName(ten);
        moi.setPhone(sdt);
        moi.setEmail("moi@example.test");
        moi.setAddress("12 Lê Lợi");
        /* Hotfix 03/12: a contract needs the full personal profile. CCCD derived from the phone so
           two customers in one test never share it. */
        moi.setDateOfBirth(java.time.LocalDate.of(1995, 8, 15));
        moi.setGender("nam");
        if (sdt != null) moi.setCccd("00" + sdt);
        moi.setNgayCapCccd("2021-08-15");
        moi.setSourceId(String.valueOf(sourceId));
        req.setNewCustomer(moi);
        // 31/10: hợp đồng bắt buộc có người bán (người lập không tự động là người bán).
        req.setSaleBanIds(List.of(String.valueOf(world.employeeId(TENANT, CustomerScopeFixtures.ROLE_STAFF))));
        return req;
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            /* Thứ tự theo khoá ngoại: lead_sources bị cả leads lẫn customers trỏ tới, nên gỡ hai
               chỗ đó trước rồi mới xoá được nguồn — removeWorld không biết bảng nguồn. */
            for (String sql : List.of(
                    // Bước nhập Excel ghi phiếu thu và cấp gói: gỡ chúng trước hợp đồng / đơn; lead thắng
                    // trỏ ngược tới đơn / phiếu thu nên tháo liên kết đó trước.
                    "UPDATE leads SET won_payment_id = NULL, won_order_id = NULL, source_membership_id = NULL"
                            + " WHERE tenant_id = " + TENANT,
                    "DELETE FROM notifications WHERE tenant_id = " + TENANT,
                    "DELETE FROM receipts WHERE tenant_id = " + TENANT,
                    "DELETE FROM discount_approval_requests WHERE tenant_id = " + TENANT,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_branch_access WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_participants WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_staff_assignments WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_changes WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_freezes WHERE tenant_id = " + TENANT,
                    "DELETE FROM memberships WHERE tenant_id = " + TENANT,
                    "DELETE FROM members WHERE tenant_id = " + TENANT,
                    "DELETE FROM payment_allocations WHERE tenant_id = " + TENANT,
                    "DELETE FROM payment_installments WHERE tenant_id = " + TENANT,
                    "DELETE FROM payments WHERE tenant_id = " + TENANT,
                    "DELETE FROM phieu_thu_anh_bill WHERE tenant_id = " + TENANT,
                    "DELETE FROM phieu_thu WHERE tenant_id = " + TENANT,
                    "DELETE FROM phieu_thu_counters WHERE tenant_id = " + TENANT,
                    "DELETE FROM receipt_counters WHERE tenant_id = " + TENANT,
                    "DELETE FROM contract_documents WHERE tenant_id = " + TENANT,
                    "DELETE FROM contract_discounts WHERE tenant_id = " + TENANT,
                    "DELETE FROM operation_requests WHERE tenant_id = " + TENANT,
                    "DELETE FROM contracts WHERE tenant_id = " + TENANT,
                    "DELETE FROM order_item_participants WHERE tenant_id = " + TENANT,
                    "DELETE FROM sales_attributions WHERE tenant_id = " + TENANT,
                    "DELETE FROM order_items WHERE tenant_id = " + TENANT,
                    "DELETE FROM orders WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_activities WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_tasks WHERE tenant_id = " + TENANT,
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
