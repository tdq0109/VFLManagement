package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.CaiDatGoiDtos;
import vn.vfl.crm.dto.membership.ChangeRequestDecisionCommand;
import vn.vfl.crm.dto.membership.ChangeRequestSubmitCommand;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.service.membership.BaoPhiService;
import vn.vfl.crm.service.membership.CaiDatGoiService;
import vn.vfl.crm.service.membership.ChangeRequestService;
import vn.vfl.crm.service.membership.apply.ChangeRequestApplyDispatcher;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@RequiresTestDatabase
@DisplayName("Gia hạn gói hết hạn, chuyển nhượng quyền riêng, cài đặt")
class GiaHanChuyenNhuongIT {

    private static final long T = 954L;

    @Autowired private TenantFixtures tenants;
    @Autowired private ChangeRequestService yeuCau;
    @Autowired private ChangeRequestApplyDispatcher apDung;
    @Autowired private CaiDatGoiService caiDat;
    @Autowired private BaoPhiService baoPhi;
    @Autowired private vn.vfl.crm.service.contractimport.ContractImportService importer;
    @Autowired private vn.vfl.crm.service.membership.PackageServiceQueryService packageServices;
    @Autowired private MembershipRepository memberships;
    @Autowired private MembershipChangeRequestRepository yeuCauRepo;

    private CustomerScopeFixtures world;
    private long b1;
    private long khach;
    private long admin;
    private long dichVu;
    private int so;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(T, "t954");
        world.grantAllPermissions(T, CustomerScopeFixtures.ROLE_ADMIN);
        world.grantAllPermissions(T, CustomerScopeFixtures.ROLE_LEADER);
        b1 = world.branch1(T);
        khach = world.customerAtB1(T);
        admin = world.userId(T, CustomerScopeFixtures.ROLE_ADMIN);
        dichVu = chen("INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                + " VALUES (" + T + ", 'PT', 'PT', true, now(), now()) RETURNING id");
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("gói hết hạn 10 ngày: gia hạn được, áp dụng xong chạy lại; quá 30 ngày hoặc đã tắt thì chặn")
    void giaHanGoiHetHan() throws Exception {
        long quaLau = goi("expired", 40);
        assertThatThrownBy(() -> giaHan(quaLau, 15)).isInstanceOf(ProblemException.class)
                .hasMessageContaining("quá 30 ngày");

        long goi = goi("expired", 10);
        var bao = baoPhi.baoPhi(goi, "extension", 15, "den-bu", null);
        assertThat(bao.lyDoKhongDuoc()).isNull();
        assertThat(bao.hanMoi()).isAfter(java.time.OffsetDateTime.now().plusDays(14));

        var yc = giaHan(goi, 15);
        assertThat(yc.getExtensionDays()).isEqualTo(15);
        duyet(yc);
        assertThat(apDung.apply(Long.parseLong(yc.getId())).getStatus()).isEqualTo("applied");
        assertThat(chen("SELECT count(*) FROM memberships WHERE id = " + goi
                + " AND status = 'active' AND valid_until > now() + interval '14 day'")).isEqualTo(1);

        long khac = goi("expired", 10);
        luuCaiDat(false, 30);
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
        assertThatThrownBy(() -> giaHan(khac, 15)).isInstanceOf(ProblemException.class)
                .hasMessageContaining("tái tục");
    }

    @Test
    @DisplayName("chuyển nhượng: quyền gắn riêng người chuyển sang người nhận, số buổi giữ nguyên")
    void chuyenNhuongQuyenRieng() throws Exception {
        luuCaiDat(true, 30);
        assertThat(caiDat.xem().chuyenNhuong().bat()).isTrue();

        long goi = goi("active", -60);
        long ghe = chen("SELECT id FROM membership_participants WHERE membership_id = " + goi);
        long nhan = chen("INSERT INTO customers (tenant_id, customer_code, full_name) VALUES ("
                + T + ", 'NHAN954', 'Người nhận thử') RETURNING id");
        var m = memberships.findByTenantIdAndId(T, goi).orElseThrow();
        var yc = yeuCau.submit(ChangeRequestSubmitCommand.builder()
                .requestType("transfer").membershipId(goi).reason("Chuyển cho người nhà")
                .expectedVersion(m.getUpdatedAt()).idempotencyKey("it954-" + (++so))
                .newCustomerId(nhan).oldParticipantId(ghe).build());
        duyet(yc);
        assertThat(apDung.apply(Long.parseLong(yc.getId())).getStatus()).isEqualTo("applied");

        assertThat(chen("SELECT count(*) FROM membership_entitlements e JOIN membership_participants p"
                + " ON p.id = e.participant_id WHERE e.membership_id = " + goi + " AND p.customer_id = " + nhan))
                .isEqualTo(1);
        assertThat(chen("SELECT sum(l.delta_units) FROM usage_ledger l JOIN membership_entitlements e"
                + " ON e.id = l.entitlement_id WHERE e.membership_id = " + goi)).isEqualTo(12);
    }

    @Test
    @DisplayName("transfer: the package's free transfer needs no fee; a product set to 0 free transfers asks for it")
    void freeTransferUse() throws Exception {
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
        caiDat.luu(new CaiDatGoiDtos.CaiDat(
                new CaiDatGoiDtos.ChuyenNhuong(true, true, false, "BLOCK_TRANSFER"),
                new CaiDatGoiDtos.GiaHan(true, 30), true, new CaiDatGoiDtos.FreeServiceUses(1, 1, 2)));
        assertThat(caiDat.xem().freeServiceUses()).isEqualTo(new CaiDatGoiDtos.FreeServiceUses(1, 1, 2));

        long goi = goi("active", -60);
        assertThat(baoPhi.baoPhi(goi, "transfer", null, null, null).free()).isTrue();
        var yc = transfer(goi, "NHAN955A");
        assertThat(yc.isFreeServiceUse()).isTrue();
        assertThat(yc.getTransferFeeAmount()).isEqualByComparingTo("0");

        long goi2 = goi("active", -60);
        chen("UPDATE products SET free_transfer_uses = 0 WHERE id = (SELECT v.product_id FROM memberships m"
                + " JOIN order_items i ON i.id = m.order_item_id JOIN product_versions v ON v.id = i.product_version_id"
                + " WHERE m.id = " + goi2 + ") RETURNING id");
        assertThat(baoPhi.baoPhi(goi2, "transfer", null, null, null).free()).isFalse();
        assertThatThrownBy(() -> transfer(goi2, "NHAN955B"))
                .isInstanceOf(vn.vfl.crm.exception.FieldValidationException.class)
                .satisfies(e -> assertThat(((vn.vfl.crm.exception.FieldValidationException) e).getErrors())
                        .containsKey("transferFeeAmount"));

        // With the transfer service-fee product, the fee is its price — nothing typed.
        phiDichVu("CN955", "transfer", 500000); // pre-tax, as V86 seeds
        assertThat(baoPhi.baoPhi(goi2, "transfer", null, null, null).phi()).isEqualByComparingTo("540000");
        var co = transfer(goi2, "NHAN955C");
        assertThat(co.getTransferFeeAmount()).as("pre-tax unit price; the fee order adds VAT").isEqualByComparingTo("500000");
        assertThat(co.isFreeServiceUse()).isFalse();

        // Upgrade and freeze say before sending whether this use is free, else what it costs.
        assertThat(baoPhi.baoPhi(goi, "upgrade", null, null, null).free()).isTrue();
        assertThat(baoPhi.baoPhi(goi, "freeze", 45, null, null).free()).isTrue();
        chen("UPDATE products SET free_freeze_uses = 0, free_upgrade_uses = 0 WHERE id = (SELECT v.product_id"
                + " FROM memberships m JOIN order_items i ON i.id = m.order_item_id JOIN product_versions v"
                + " ON v.id = i.product_version_id WHERE m.id = " + goi2 + ") RETURNING id");
        assertThat(baoPhi.baoPhi(goi2, "freeze", 45, null, null).thieuSanPhamPhi()).isTrue();
        phiDichVu("BL955", "freeze", 200000);
        phiDichVu("NC955", "upgrade", 1000000);
        var bl = baoPhi.baoPhi(goi2, "freeze", 45, null, null);
        assertThat(bl.free()).isFalse();
        assertThat(bl.phi()).as("45 days = 2 started months").isEqualByComparingTo("432000");
        assertThat(baoPhi.baoPhi(goi2, "upgrade", null, null, null).phi()).isEqualByComparingTo("1080000");
    }

    @Test
    @DisplayName("contract import: fee rows apply their change — transfer to a new recipient, a past freeze, an upgrade")
    void importFeeRowsApplyChanges() throws Exception {
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
        caiDat.luu(new CaiDatGoiDtos.CaiDat(
                new CaiDatGoiDtos.ChuyenNhuong(true, true, false, "BLOCK_TRANSFER"),
                new CaiDatGoiDtos.GiaHan(true, 30), true, new CaiDatGoiDtos.FreeServiceUses(0, 0, 0)));
        chen("UPDATE customers SET full_name = 'Khách Nhập Phí', phone = '0909555001' WHERE id = " + khach
                + " RETURNING id");
        long cn = goi("active", -60);
        long bl = goi("active", -60);
        long nc = goi("active", -60);
        phiDichVu("PHI-CN", "transfer", 500000);
        phiDichVu("PHI-BL", "freeze", 185185);
        phiDichVu("PHI-NC", "upgrade", 1000000);
        long spMoi = chen("INSERT INTO products (tenant_id, code, name, product_type, revenue_category) VALUES (" + T
                + ", 'GH954-MOI', 'Gói mới', 'pt_package', 'PT') RETURNING id");
        long pvMoi = chen("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross,"
                + " tax_rate, duration_months, duration_days) VALUES (" + T + ", " + spMoi
                + ", 1, now() - interval '400 day', 3000000, 0, 12, 0) RETURNING id");
        java.time.LocalDate ngay = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(20);
        int truocBaoLuu = ngayConLai(bl);

        var rows = List.of(phi(1, "CN", 540000, ngay), phi(2, "BL", 200000, ngay), phi(3, "NC", 1080000, ngay));
        var actions = java.util.Map.of(
                "1", new vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction(String.valueOf(cn), null,
                        "Người Nhận Nhập", "0909555002", null, null, null, null, null),
                "2", new vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction(String.valueOf(bl), null, null,
                        null, null, null, ngay.toString(), ngay.plusDays(10).toString(), null),
                "3", new vn.vfl.crm.dto.contractimport.ContractImportViews.RowAction(String.valueOf(nc), null, null,
                        null, String.valueOf(pvMoi), ngay.plusDays(400).toString(), null, null, null));
        var kq = importer.commit(new vn.vfl.crm.dto.contractimport.ContractImportViews.CommitRequest(
                String.valueOf(b1), rows, java.util.Map.of(), java.util.Map.of(), actions));
        assertThat(kq.groups()).extracting(g -> g.rowNos() + "=" + g.status())
                .containsExactlyInAnyOrder("[1]=created", "[2]=created", "[3]=created");

        assertThat(chen("SELECT count(*) FROM membership_participants p JOIN customers k ON k.id = p.customer_id"
                + " WHERE p.membership_id = " + cn + " AND k.full_name = 'Người Nhận Nhập' AND p.valid_until IS NULL"))
                .as("recipient holds the seat").isEqualTo(1);
        assertThat(chen("SELECT count(*) FROM membership_change_requests WHERE membership_id = " + cn
                + " AND request_type = 'transfer' AND status = 'applied'")).isEqualTo(1);

        assertThat(chen("SELECT count(*) FROM membership_freezes WHERE membership_id = " + bl
                + " AND status = 'approved'")).isEqualTo(1);
        assertThat(chen("SELECT count(*) FROM memberships WHERE id = " + bl + " AND status = 'active'"))
                .as("a freeze already over reopens the package").isEqualTo(1);
        assertThat(ngayConLai(bl) - truocBaoLuu).as("the frozen days are given back").isEqualTo(10);
        assertThat(chen("SELECT count(*) FROM orders WHERE membership_freeze_id IS NOT NULL AND tenant_id = " + T))
                .as("the sheet's fee order is the freeze's fee").isEqualTo(1);

        assertThat(chen("SELECT count(*) FROM memberships WHERE id = " + nc + " AND status = 'cancelled'")).isEqualTo(1);
        assertThat(chen("SELECT count(*) FROM memberships m WHERE m.previous_membership_id = " + nc
                + " AND m.status = 'active' AND (m.valid_until AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = '"
                + ngay.plusDays(400) + "'")).as("new package runs to the chosen end").isEqualTo(1);
        assertThat(chen("SELECT count(*) FROM membership_change_requests WHERE membership_id = " + nc
                + " AND request_type = 'upgrade' AND status = 'applied'")).isEqualTo(1);

        // Bán hàng › Đơn phí dịch vụ lists all three, with their full detail.
        var ds = packageServices.list(String.valueOf(b1), null, false, 1, 20);
        assertThat(ds.items()).extracting(r -> r.kind() + ":" + r.membershipId())
                .contains("transfer:" + cn, "freeze:" + bl, "upgrade:" + nc);
        assertThat(ds.items()).allSatisfy(r -> assertThat(r.changeRequest() != null || r.freeze() != null).isTrue());
        assertThat(packageServices.list(String.valueOf(b1), "freeze", false, 1, 20).items())
                .extracting(r -> r.kind() + ":" + r.membershipId()).contains("freeze:" + bl)
                .allMatch(x -> x.startsWith("freeze:"));
        assertThat(packageServices.list(String.valueOf(b1), "freeze", true, 1, 20).items())
                .as("the imported freeze (20 days ago, 11 days) is over, so not open")
                .extracting(r -> r.membershipId()).doesNotContain(String.valueOf(bl));
        assertThat(packageServices.packages("Khách Nhập", String.valueOf(b1))).extracting(p -> p.id())
                .contains(String.valueOf(bl));
    }

    private void phiDichVu(String ma, String loai, long gia) throws Exception {
        long sp = chen("INSERT INTO products (tenant_id, code, name, product_type, revenue_category, requires_contract,"
                + " service_fee_kind) VALUES (" + T + ", '" + ma + "', '" + ma + "', 'service_fee', 'RETAIL', false, '"
                + loai + "') RETURNING id");
        chen("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross, tax_rate,"
                + " duration_months, duration_days) VALUES (" + T + ", " + sp + ", 1, now() - interval '400 day', "
                + gia + ", 0.08, 0, 0) RETURNING id");
    }

    private int ngayConLai(long goi) throws Exception {
        return (int) chen("SELECT (valid_until::date - now()::date) FROM memberships WHERE id = " + goi);
    }

    private static vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow phi(int no, String ma, long tien,
                                                                              java.time.LocalDate ngay) {
        return new vn.vfl.crm.dto.contractimport.ContractImportViews.ImportRow(no, ngay.toString(), "Khách Nhập Phí",
                "0909555001", null, null, null, null, "x", ma, "MBS", ma, "NEW", "PAY FULL", "CHUYỂN KHOẢN",
                java.math.BigDecimal.valueOf(tien), java.math.BigDecimal.valueOf(tien), null, null, null, null, null,
                null, null, ngay.toString(), null, null, "KÍCH HOẠT", null, null, null);
    }

    private ChangeRequestResponse transfer(long goi, String maNhan) throws Exception {
        long ghe = chen("SELECT id FROM membership_participants WHERE membership_id = " + goi);
        long nhan = chen("INSERT INTO customers (tenant_id, customer_code, full_name) VALUES ("
                + T + ", '" + maNhan + "', 'Người nhận " + maNhan + "') RETURNING id");
        var m = memberships.findByTenantIdAndId(T, goi).orElseThrow();
        return yeuCau.submit(ChangeRequestSubmitCommand.builder()
                .requestType("transfer").membershipId(goi).reason("Chuyển cho người nhà")
                .expectedVersion(m.getUpdatedAt()).idempotencyKey("it955-" + (++so))
                .newCustomerId(nhan).oldParticipantId(ghe).build());
    }

    // ── dữ liệu ─────────────────────────────────────────────

    private void luuCaiDat(boolean choHetHan, int ngay) {
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
        caiDat.luu(new CaiDatGoiDtos.CaiDat(
                new CaiDatGoiDtos.ChuyenNhuong(true, false, false, "BLOCK_TRANSFER"),
                new CaiDatGoiDtos.GiaHan(choHetHan, ngay), true, null));
    }

    private ChangeRequestResponse giaHan(long goi, int ngay) {
        var m = memberships.findByTenantIdAndId(T, goi).orElseThrow();
        return yeuCau.submit(ChangeRequestSubmitCommand.builder()
                .requestType("extension").membershipId(goi).reason("Đền bù").extensionReason("den-bu")
                .expectedVersion(m.getUpdatedAt()).idempotencyKey("it954-" + (++so))
                .extensionDays(ngay).build());
    }

    private void duyet(ChangeRequestResponse yc) {
        nhu(CustomerScopeFixtures.ROLE_LEADER);
        yeuCau.approve(Long.parseLong(yc.getId()), ChangeRequestDecisionCommand.builder()
                .expectedVersion(yeuCauRepo.findById(Long.parseLong(yc.getId())).orElseThrow().getUpdatedAt())
                .build());
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
    }

    /** Gói 12 buổi PT gắn riêng người dùng; {@code hetHanTruoc} ngày (âm = còn hạn). */
    private long goi(String trangThai, int hetHanTruoc) throws Exception {
        int n = ++so;
        String ma = "GH954-" + n;
        long sp = chen("INSERT INTO products (tenant_id, code, name, product_type, revenue_category) VALUES (" + T
                + ", '" + ma + "', 'Gói " + n + "', 'pt_package', 'PT') RETURNING id");
        long pv = chen("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross,"
                + " tax_rate, duration_months, duration_days) VALUES (" + T + ", " + sp
                + ", 1, now() - interval '400 day', 1000000, 0, 6, 0) RETURNING id");
        long donId = chen("INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                + " created_by) VALUES (" + T + ", '" + ma + "', " + b1 + ", " + khach + ", 'pos', 'confirmed', 'VND', "
                + admin + ") RETURNING id");
        long dong = chen("INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                + " gross_amount, tax_amount, net_amount) VALUES (" + T + ", " + donId + ", 1, " + pv
                + ", 'Gói', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
        String tu = "now() - interval '100 day'";
        String den = "now() - interval '" + hetHanTruoc + " day'";
        long goi = chen("INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES (" + T
                + ", '" + ma + "', " + dong + ", '" + trangThai + "', " + tu + ", " + tu + ", " + den
                + ", 1, 1, 0, false, false) RETURNING id");
        long ghe = chen("INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                + " valid_from, created_at, updated_at) VALUES (" + T + ", " + goi + ", " + khach + ", false, " + tu
                + ", now(), now()) RETURNING id");
        long q = chen("INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id, service_type_id,"
                + " usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + T + ", " + goi + ", " + ghe + ", "
                + dichVu + ", 'pt', false, 12) RETURNING id");
        chen("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, created_by,"
                + " idempotency_key) VALUES (" + T + ", " + q + ", 'grant', 12, " + admin
                + ", 'it954-grant-" + q + "') RETURNING id");
        return goi;
    }

    private void nhu(int vaiTro) {
        var p = world.principal(T, vaiTro, b1);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private long chen(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("SELECT set_config('crm.tenant_id', '" + T + "', false)");
            st.execute("SELECT set_config('crm.user_id', '" + admin + "', false)");
            try (ResultSet rs = st.executeQuery(sql)) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.execute("SET session_replication_role = replica");
            for (String table : List.of("notifications", "receipts", "receipt_counters", "payment_allocations",
                    "payments", "membership_freezes", "membership_staff_assignments", "usage_ledger", "membership_changes",
                    "membership_change_requests", "membership_entitlements", "membership_branch_access",
                    "access_tokens", "membership_participants", "memberships", "members", "order_items", "orders",
                    "product_versions", "products", "service_types")) {
                st.executeUpdate("DELETE FROM " + table + " WHERE tenant_id = " + T);
            }
        }
        if (world != null) world.removeWorld(T);
    }
}
