package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.ChangeRequestDecisionCommand;
import vn.vfl.crm.dto.membership.ChangeRequestSubmitCommand;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.service.membership.ChangeRequestService;
import vn.vfl.crm.service.membership.NangCapGoiService;
import vn.vfl.crm.service.membership.apply.ChangeRequestApplyDispatcher;
import vn.vfl.crm.service.sales.DonKhongHopDongService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@RequiresTestDatabase
@DisplayName("MEM-08: nâng cấp gói")
class NangCapGoiIT {

    private static final long T = 953L;

    @Autowired private TenantFixtures tenants;
    @Autowired private ChangeRequestService yeuCau;
    @Autowired private MembershipChangeRequestRepository yeuCauRepo;
    @Autowired private ChangeRequestApplyDispatcher apDung;
    @Autowired private NangCapGoiService nangCap;
    @Autowired private DonKhongHopDongService don;
    @Autowired private MembershipRepository memberships;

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
        world.seedWorld(T, "t953");
        world.grantAllPermissions(T, CustomerScopeFixtures.ROLE_ADMIN);
        world.grantAllPermissions(T, CustomerScopeFixtures.ROLE_LEADER);
        b1 = world.branch1(T);
        khach = world.customerAtB1(T);
        admin = world.userId(T, CustomerScopeFixtures.ROLE_ADMIN);
        dichVu = chen("INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                + " VALUES (" + T + ", 'CLASS', 'Lớp nhóm', true, now(), now()) RETURNING id");
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("gói hội viên: bù chênh theo ngày còn lại; thu đủ mới áp dụng; đóng gói cũ, mở gói mới có quyền lớp")
    void nangCapGoiHoiVien() throws Exception {
        long cu = goiDaBan(phienBan("membership", 1_000_000, 12, "access", null), 10, null);
        long re = phienBan("membership", 100_000, 12, "class", null);
        long moi = phienBan("membership", 3_000_000, 12, "class", null);

        // Chưa thu tiền gói cũ thì không nâng cấp được.
        assertThat(nangCap.luaChon(cu).lyDoKhongDuoc()).contains("chưa thu đủ");
        thu(cu);

        var chon = nangCap.luaChon(cu);
        assertThat(chon.lyDoKhongDuoc()).isNull();
        assertThat(chon.goi()).extracting(g -> g.versionId()).containsExactly(String.valueOf(moi));
        assertThat(chon.giaTriConLai()).isBetween(new BigDecimal("950000"), new BigDecimal("1000000"));
        assertThatThrownBy(() -> gui(cu, re)).isInstanceOf(ProblemException.class).hasMessageContaining("rẻ hơn");

        var yc = gui(cu, moi);
        nhu(CustomerScopeFixtures.ROLE_LEADER);
        var duyet = yeuCau.approve(Long.parseLong(yc.getId()), ChangeRequestDecisionCommand.builder()
                .expectedVersion(yeuCauRepo.findById(Long.parseLong(yc.getId())).orElseThrow().getUpdatedAt()).build());
        assertThat(duyet.getFeeTotal()).isCloseTo(chon.goi().getFirst().tienBu(),
                org.assertj.core.data.Offset.offset(BigDecimal.ONE));

        nhu(CustomerScopeFixtures.ROLE_ADMIN);
        assertThatThrownBy(() -> apDung.apply(Long.parseLong(yc.getId()))).isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("FEE_NOT_PAID"));
        don.thuTien(Long.parseLong(String.valueOf(duyet.getFeeOrderId())), "bank_transfer", null, "FT953", null, "it953-bu");
        assertThat(apDung.apply(Long.parseLong(yc.getId())).getStatus()).isEqualTo("applied");

        assertThat(chuoi("SELECT status FROM memberships WHERE id = " + cu)).isEqualTo("cancelled");
        assertThat(chen("SELECT count(*) FROM memberships m JOIN membership_entitlements e ON e.membership_id = m.id"
                + " WHERE m.previous_membership_id = " + cu + " AND m.status = 'active' AND e.usage_kind = 'class'"))
                .isEqualTo(1);
        // Nâng cấp lần nữa: giá trị tính cả phần đã cấn trừ, không chỉ số bù.
        long goiMoi = chen("SELECT id FROM memberships WHERE previous_membership_id = " + cu);
        assertThat(nangCap.luaChon(goiMoi).giaTriConLai()).isGreaterThan(new BigDecimal("2900000"));
    }

    @Test
    @DisplayName("upgrade fee: the first upgrade of a package (and its chain) is free, the second raises its own fee order")
    void upgradeFeeAfterFreeUse() throws Exception {
        long cu = goiDaBan(phienBan("membership", 1_000_000, 12, "access", null), 10, null);
        long moi = phienBan("membership", 3_000_000, 12, "class", null);
        long moi2 = phienBan("membership", 6_000_000, 12, "class", null);
        long phi = chen("INSERT INTO products (tenant_id, code, name, product_type, revenue_category,"
                + " requires_contract, service_fee_kind) VALUES (" + T + ", 'PHI-NC', 'Phí nâng cấp', 'service_fee',"
                + " 'RETAIL', false, 'upgrade') RETURNING id");
        chen("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross, tax_rate,"
                + " duration_months, duration_days) VALUES (" + T + ", " + phi
                + ", 1, now() - interval '1 day', 1000000, 0.08, 0, 0) RETURNING id");
        thu(cu);

        var yc = gui(cu, moi);
        var duyet = approve(yc);
        assertThat(duyet.isFreeServiceUse()).as("first upgrade is free").isTrue();
        assertThat(duyet.getUpgradeFeeOrderId()).isNull();
        nhu(CustomerScopeFixtures.ROLE_ADMIN);
        don.thuTien(Long.parseLong(String.valueOf(duyet.getFeeOrderId())), "bank_transfer", null, "FT953a", null,
                "it953-free-bu");
        assertThat(apDung.apply(Long.parseLong(yc.getId())).getStatus()).isEqualTo("applied");

        long goiMoi = chen("SELECT id FROM memberships WHERE previous_membership_id = " + cu);
        var yc2 = gui(goiMoi, moi2);
        var duyet2 = approve(yc2);
        assertThat(duyet2.isFreeServiceUse()).as("the upgraded package continues the chain").isFalse();
        assertThat(duyet2.getUpgradeFeeTotal()).isEqualByComparingTo("1080000");
        assertThat(duyet2.getFeeOrderId()).as("top-up order stays separate").isNotEqualTo(duyet2.getUpgradeFeeOrderId());

        nhu(CustomerScopeFixtures.ROLE_ADMIN);
        don.thuTien(Long.parseLong(String.valueOf(duyet2.getFeeOrderId())), "bank_transfer", null, "FT953b", null,
                "it953-bu2");
        assertThatThrownBy(() -> apDung.apply(Long.parseLong(yc2.getId()))).isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("FEE_NOT_PAID"));
        don.thuTien(Long.parseLong(duyet2.getUpgradeFeeOrderId()), "bank_transfer", null, "FT953c", null,
                "it953-phi2");
        assertThat(apDung.apply(Long.parseLong(yc2.getId())).getStatus()).isEqualTo("applied");
        assertThat(chen("SELECT count(*) FROM memberships m JOIN membership_entitlements e ON e.membership_id = m.id"
                + " WHERE m.previous_membership_id = " + goiMoi + " AND m.status = 'active'"))
                .as("the new package comes from the top-up line, not the fee line").isEqualTo(1);
    }

    private vn.vfl.crm.dto.membership.ChangeRequestResponse approve(vn.vfl.crm.dto.membership.ChangeRequestResponse yc) {
        nhu(CustomerScopeFixtures.ROLE_LEADER);
        return yeuCau.approve(Long.parseLong(yc.getId()), ChangeRequestDecisionCommand.builder()
                .expectedVersion(yeuCauRepo.findById(Long.parseLong(yc.getId())).orElseThrow().getUpdatedAt()).build());
    }

    @Test
    @DisplayName("gói PT: giá trị theo số buổi mua còn lại")
    void giaTriGoiPt() throws Exception {
        long cu = goiDaBan(phienBan("pt_package", 1_200_000, 2, "pt", 12), 10, 12);
        thu(cu);
        chen("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, created_by, idempotency_key)"
                + " SELECT " + T + ", id, 'adjustment', -3, " + admin + ", 'it953-dung' FROM membership_entitlements"
                + " WHERE membership_id = " + cu + " RETURNING id");

        var chon = nangCap.luaChon(cu);
        assertThat(chon.buoiConLai()).isEqualTo(9);
        assertThat(chon.giaTriConLai()).isEqualByComparingTo("900000");
    }

    @Test
    @DisplayName("gói PT: giá trị tính trên tổng buổi gồm buổi tặng")
    void giaTriGoiPtGomBuoiTang() throws Exception {
        long cu = goiDaBan(phienBan("pt_package", 1_200_000, 2, "pt", 10), 10, 10);
        thu(cu);
        chen("UPDATE order_items SET bonus_sessions = 2 WHERE id = (SELECT order_item_id FROM memberships"
                + " WHERE id = " + cu + ") RETURNING id");
        chen("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, created_by, idempotency_key)"
                + " SELECT " + T + ", id, 'bonus', 2, " + admin + ", 'it953-tang' FROM membership_entitlements"
                + " WHERE membership_id = " + cu + " RETURNING id");
        chen("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, created_by, idempotency_key)"
                + " SELECT " + T + ", id, 'adjustment', -4, " + admin + ", 'it953-dung-tang' FROM membership_entitlements"
                + " WHERE membership_id = " + cu + " RETURNING id");

        // Tổng 12 buổi, còn 8: 1.200.000 × 8 ÷ 12 (cách cũ trừ buổi mua trước cho ra 720.000).
        var chon = nangCap.luaChon(cu);
        assertThat(chon.buoiConLai()).isEqualTo(8);
        assertThat(chon.giaTriConLai()).isEqualByComparingTo("800000");
    }

    // ── dữ liệu ─────────────────────────────────────────────

    private vn.vfl.crm.dto.membership.ChangeRequestResponse gui(long goi, long dich) {
        var m = memberships.findByTenantIdAndId(T, goi).orElseThrow();
        return yeuCau.submit(ChangeRequestSubmitCommand.builder()
                .requestType("upgrade").membershipId(goi).reason("Nâng cấp")
                .expectedVersion(m.getUpdatedAt()).idempotencyKey("it953-" + (++so))
                .targetProductVersionId(dich).build());
    }

    private long phienBan(String loai, long gia, int thang, String quyen, Integer soBuoi) throws Exception {
        int n = ++so;
        long sp = chen("INSERT INTO products (tenant_id, code, name, product_type, revenue_category) VALUES (" + T
                + ", 'NC-" + n + "', 'Gói " + n + "', '" + loai + "', 'MBS') RETURNING id");
        long pv = chen("INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from, list_price_gross,"
                + " tax_rate, duration_months, duration_days) VALUES (" + T + ", " + sp
                + ", 1, now() - interval '400 day', " + gia + ", 0, " + thang + ", 0) RETURNING id");
        chen("INSERT INTO plan_benefits (tenant_id, product_version_id, service_type_id, usage_kind, total_units)"
                + " VALUES (" + T + ", " + pv + ", " + dichVu + ", '" + quyen + "', " + soBuoi + ") RETURNING id");
        return pv;
    }

    /** Gói đang chạy, đơn đã chốt nhưng chưa thu. */
    private long goiDaBan(long pv, int ngayDaQua, Integer soBuoi) throws Exception {
        String ma = "NC953-" + (++so);
        long donId = chen("INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                + " created_by) VALUES (" + T + ", '" + ma + "', " + b1 + ", " + khach + ", 'pos', 'confirmed', 'VND', "
                + admin + ") RETURNING id");
        long dong = chen("INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                + " gross_amount, tax_amount, net_amount) SELECT " + T + ", " + donId + ", 1, v.id, 'Gói cũ', 1,"
                + " v.list_price_gross, 0, 0, 0, v.list_price_gross, 0, v.list_price_gross FROM product_versions v"
                + " WHERE v.id = " + pv + " RETURNING id");
        String tu = "now() - interval '" + ngayDaQua + " day'";
        long goi = chen("INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) SELECT " + T
                + ", '" + ma + "', " + dong + ", 'active', " + tu + ", " + tu + ", " + tu
                + " + make_interval(months => v.duration_months), 1, 1, 0, false, false FROM product_versions v"
                + " WHERE v.id = " + pv + " RETURNING id");
        long ghe = chen("INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                + " valid_from, created_at, updated_at) VALUES (" + T + ", " + goi + ", " + khach + ", false, " + tu
                + ", now(), now()) RETURNING id");
        if (soBuoi != null) {
            long q = chen("INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id, service_type_id,"
                    + " usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + T + ", " + goi + ", " + ghe + ", "
                    + dichVu + ", 'pt', false, " + soBuoi + ") RETURNING id");
            chen("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, created_by,"
                    + " idempotency_key) VALUES (" + T + ", " + q + ", 'grant', " + soBuoi + ", " + admin
                    + ", 'it953-grant-" + q + "') RETURNING id");
        }
        return goi;
    }

    private void thu(long goi) throws Exception {
        long donId = chen("SELECT i.order_id FROM memberships m JOIN order_items i ON i.id = m.order_item_id"
                + " WHERE m.id = " + goi);
        don.thuTien(donId, "bank_transfer", null, "FT-" + donId, null, "it953-thu-" + donId);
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

    private String chuoi(String sql) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            // Đơn phí ↔ yêu cầu ↔ thay đổi gói ↔ dòng đơn tham chiếu vòng nhau: tắt khoá ngoại khi dọn.
            st.execute("SET session_replication_role = replica");
            for (String sql : List.of(
                    "DELETE FROM notifications WHERE tenant_id = " + T,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + T,
                    "DELETE FROM membership_changes WHERE tenant_id = " + T,
                    "DELETE FROM receipts WHERE tenant_id = " + T,
                    "DELETE FROM receipt_counters WHERE tenant_id = " + T,
                    "DELETE FROM payment_allocations WHERE tenant_id = " + T,
                    "DELETE FROM payments WHERE tenant_id = " + T,
                    "DELETE FROM membership_change_requests WHERE tenant_id = " + T,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + T,
                    "DELETE FROM membership_branch_access WHERE tenant_id = " + T,
                    "DELETE FROM membership_participants WHERE tenant_id = " + T,
                    "UPDATE memberships SET previous_membership_id = NULL WHERE tenant_id = " + T,
                    "DELETE FROM memberships WHERE tenant_id = " + T,
                    "DELETE FROM members WHERE tenant_id = " + T,
                    "DELETE FROM order_items WHERE tenant_id = " + T,
                    "DELETE FROM orders WHERE tenant_id = " + T,
                    "DELETE FROM plan_benefits WHERE tenant_id = " + T,
                    "DELETE FROM product_versions WHERE tenant_id = " + T,
                    "DELETE FROM products WHERE tenant_id = " + T,
                    "DELETE FROM service_types WHERE tenant_id = " + T)) {
                try {
                    st.executeUpdate(sql);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này / sổ chỉ ghi thêm.
                }
            }
        }
        if (world != null) world.removeWorld(T);
    }
}
