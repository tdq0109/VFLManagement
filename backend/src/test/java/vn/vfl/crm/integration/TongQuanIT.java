package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.baocao.TongQuanViews;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.baocao.TongQuanService;
import vn.vfl.crm.service.pos.CaThuNganService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Màn Tổng quan ({@code GET /api/v1/tong-quan}) trên schema thật.
 *
 * <p>Kịch bản chạy thử bước 11: đóng ca, chốt ngày, xem Tổng quan — tiền thuần của ngày phải bằng tổng
 * phiếu thu đã xác nhận − phiếu chi, và phần tiền mặt phải bằng đúng số chốt ngày của ca.
 */
@RequiresTestDatabase
@DisplayName("Tổng quan: tiền thu thực tế, công nợ, hội viên, vào cửa, phễu Lead, gói sắp hết hạn")
class TongQuanIT {

    private static final long TENANT = 961L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private TongQuanService tongQuan;
    @Autowired private CaThuNganService ca;

    private CustomerScopeFixtures world;
    private long userId;
    private long b1;
    private long b2;
    private LocalDate homNay;
    private String caId;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t961");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        b2 = world.branch2(TENANT);
        homNay = LocalDate.now(VN);
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        caId = ca.moCa(new PosViews.MoCa(String.valueOf(b1), 0L)).id();
        dungDuLieu();
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("tiền của ngày = phiếu thu đã xác nhận − phiếu chi; tiền mặt khớp số chốt ngày của ca")
    void tienKhopCaVaChotNgay() throws Exception {
        String d = homNay.toString();
        TongQuanViews.Tien t = tongQuan.xem(d, d, String.valueOf(b1)).tien();

        // 300k tiền mặt + 200k chuyển khoản; bỏ 50k chờ xác nhận và 70k đã huỷ; chi 100k tiền mặt.
        assertThat(t.homNay()).isEqualTo(new TongQuanViews.SoTien(500_000, 100_000, 400_000, 2, 1));
        assertThat(t.ky()).isEqualTo(t.homNay());
        assertThat(t.kyTruoc().thu()).as("kỳ trước = hôm qua").isEqualTo(1_000_000);
        assertThat(t.theoPhuongThuc()).containsExactly(
                new TongQuanViews.TheoPhuongThuc("tien-mat", 300_000, 100_000, 200_000),
                new TongQuanViews.TheoPhuongThuc("chuyen-khoan", 200_000, 0, 200_000));
        assertThat(t.caHomNay()).isEqualTo(new TongQuanViews.CaHomNay(1, 0, 0, 1));

        // Bước 11: đóng ca (đếm đúng két), chốt ngày, rồi xem lại.
        ca.dongCa(caId, new PosViews.DongCa(200_000L, null));
        /* PAY-15 (V41): người thứ hai (kế toán, khác người thu) đối soát ca trước khi chốt ngày. */
        try (java.sql.Connection c = tenants.adminConnection(); java.sql.Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT)
                    + ", p.id FROM permissions p WHERE p.code = 'SHIFT_RECONCILE' ON CONFLICT DO NOTHING");
        }
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT, b1));
        ca.doiSoatCa(caId, new PosViews.DoiSoatCa(null));
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        PosViews.ChotNgay chot = ca.chotNgay(new PosViews.ChotNgayInput(d, String.valueOf(b1), null));

        TongQuanViews.Tien sau = tongQuan.xem(d, d, String.valueOf(b1)).tien();
        assertThat(sau.homNay()).isEqualTo(t.homNay());
        assertThat(sau.caHomNay()).isEqualTo(new TongQuanViews.CaHomNay(0, 1, 1, 1));
        long tienMat = sau.theoPhuongThuc().stream().filter(p -> "tien-mat".equals(p.phuongThuc()))
                .findFirst().orElseThrow().thuan();
        assertThat(tienMat).as("tiền mặt trên Tổng quan = tiền mặt chốt ngày").isEqualTo(chot.tienMat());
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            /* Đối chiếu độc lập: mọi phiếu của ngày, tính bằng tay. Phiếu ngoài ca (chuyển khoản)
               không nằm trong chốt ngày nên cộng riêng. */
            long ngoaiCa = so(st, "SELECT coalesce(sum(CASE direction WHEN 'refund' THEN -amount ELSE amount END), 0)"
                    + " FROM payments p JOIN orders o ON o.id = p.order_id WHERE p.tenant_id = " + TENANT
                    + " AND o.branch_id = " + b1 + " AND p.status = 'confirmed' AND p.cash_session_id IS NULL"
                    + " AND (p.paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = DATE '" + d + "'");
            long chotNgay = so(st, "SELECT cash_total + transfer_total + card_total + other_total"
                    + " FROM cash_day_closings WHERE tenant_id = " + TENANT + " AND business_date = DATE '" + d + "'");
            assertThat(sau.homNay().thuan()).isEqualTo(chotNgay + ngoaiCa);
        }
    }

    @Test
    @DisplayName("kỳ nhiều ngày: chuỗi theo ngày thưa, mọi CLB cộng cả CLB 2")
    void kyVaPhamVi() {
        String hqua = homNay.minusDays(1).toString();
        TongQuanViews.Tien t = tongQuan.xem(hqua, homNay.toString(), String.valueOf(b1)).tien();
        assertThat(t.ky().thu()).isEqualTo(1_500_000);
        assertThat(t.ky().thuan()).isEqualTo(1_400_000);
        assertThat(t.theoNgay()).extracting(TongQuanViews.DiemTien::ngay).containsExactly(hqua, homNay.toString());
        assertThat(t.kyTruoc().thu()).isZero();

        TongQuanViews.TongQuan tatCa = tongQuan.xem(homNay.toString(), homNay.toString(), null);
        assertThat(tatCa.locationId()).isNull();
        assertThat(tatCa.tien().homNay().thu()).isEqualTo(500_000 + 999);
    }

    @Test
    @DisplayName("công nợ, hội viên đang hoạt động (đếm theo người — AC-071), lượt vào cửa")
    void congNoHoiVienVaoCua() {
        String d = homNay.toString();
        TongQuanViews.TongQuan tq = tongQuan.xem(d, d, String.valueOf(b1));

        // Phải trả 3tr − (thu 1,5tr − hoàn thu nhầm 100k) = 1,6tr; 50k đang chờ xác minh.
        assertThat(tq.congNo()).isEqualTo(new TongQuanViews.CongNo(1_600_000, 1, 50_000));
        assertThat(tq.hoiVien().dangHoatDong()).as("một khách hai gói đếm một lần").isEqualTo(1);
        assertThat(tq.vaoCua().homNay()).isEqualTo(2);
        assertThat(tq.vaoCua().ky()).isEqualTo(2);
        assertThat(tq.vaoCua().kyTruoc()).isEqualTo(1);
        assertThat(tq.vaoCua().tuChoiKy()).isEqualTo(1);
    }

    @Test
    @DisplayName("phễu Lead 9 giai đoạn + tỷ lệ chuyển đổi; gói sắp hết hạn (RPT-07)")
    void pheuLeadVaSapHetHan() {
        String d = homNay.toString();
        TongQuanViews.TongQuan tq = tongQuan.xem(d, d, String.valueOf(b1));

        TongQuanViews.PheuLead pheu = tq.pheuLead();
        assertThat(pheu.giaiDoan()).extracting(TongQuanViews.GiaiDoan::giaiDoan).containsExactly(
                "new", "assigned", "contacted", "appointment", "visited", "trial", "consulting", "won", "lost");
        assertThat(pheu.taoTrongKy()).as("lead ở CLB 2 không tính").isEqualTo(2);
        assertThat(pheu.thanhCong()).isEqualTo(1);
        assertThat(pheu.tyLeChuyenDoi()).isEqualTo(50.0);
        assertThat(pheu.taoKyTruoc()).isEqualTo(1);

        assertThat(tq.sapHetHan().tong()).isEqualTo(1);
        assertThat(tq.sapHetHan().goiThoiHan()).isEqualTo(1);
        assertThat(tq.sapHetHan().danhSach()).singleElement()
                .satisfies(g -> assertThat(g.conNgay()).isBetween(9, 11));
    }

    @Test
    @DisplayName("quyền theo CLB: chỉ REPORT_FINANCE ở CLB 1 → thấy tiền CLB 1, khối khác null; CLB 2 → 403")
    void quyenTheoClb() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT)
                    + ", p.id FROM permissions p WHERE p.code = 'REPORT_FINANCE' ON CONFLICT DO NOTHING");
        }
        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_ACCOUNTANT, b1));
        String d = homNay.toString();

        TongQuanViews.TongQuan tq = tongQuan.xem(d, d, null);
        assertThat(tq.tien().homNay().thu()).as("không cộng CLB 2").isEqualTo(500_000);
        assertThat(tq.congNo()).isNotNull();
        assertThat(tq.hoiVien()).isNull();
        assertThat(tq.vaoCua()).isNull();
        assertThat(tq.pheuLead()).isNull();
        assertThat(tq.sapHetHan()).isNull();

        assertThatThrownBy(() -> tongQuan.xem(d, d, String.valueOf(b2)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));

        dangNhap(world.principal(TENANT, CustomerScopeFixtures.ROLE_COACH, b1));
        assertThatThrownBy(() -> tongQuan.xem(d, d, null))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(403));
    }

    @Test
    @DisplayName("kỳ ngược / quá dài → 400")
    void kyKhongHopLe() {
        assertThatThrownBy(() -> tongQuan.xem(homNay.toString(), homNay.minusDays(1).toString(), null))
                .isInstanceOf(ProblemException.class);
        assertThatThrownBy(() -> tongQuan.xem(homNay.minusDays(400).toString(), homNay.toString(), null))
                .isInstanceOf(ProblemException.class);
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private void dangNhap(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void dungDuLieu() throws Exception {
        String trua = "TIMESTAMPTZ '" + homNay + " 12:00:00+07'";
        String truaHqua = "TIMESTAMPTZ '" + homNay.minusDays(1) + " 12:00:00+07'";
        long khach = world.customerAtB1(TENANT);
        long khach2 = world.customerAtB2(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-TQ', 'Gói TQ 12 tháng', 'membership', 'MBS') RETURNING id");
            long pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1500000, 0, 12, 0) RETURNING id");

            // Đơn A ở CLB 1: hai gói của cùng một khách, phải trả 3tr.
            long donA = taoDon(st, "ORD-TQ-A", b1, khach);
            long i1 = dong(st, donA, 1, pv, 1_500_000);
            long i2 = dong(st, donA, 2, pv, 1_500_000);
            long g1 = goi(st, "MEM-TQ-1", i1, "now() + interval '10 day'");
            long g2 = goi(st, "MEM-TQ-2", i2, "now() + interval '200 day'");
            long ghe1 = ghe(st, g1, khach);
            ghe(st, g2, khach);

            long p1 = phieu(st, donA, "receipt", "cash", 300_000, "confirmed", trua, caId, null);
            phieu(st, donA, "receipt", "bank_transfer", 200_000, "confirmed", trua, null, null);
            phieu(st, donA, "receipt", "bank_transfer", 50_000, "pending", trua, null, null);
            phieu(st, donA, "receipt", "card", 70_000, "void", trua, null, null);
            phieu(st, donA, "refund", "cash", 100_000, "confirmed", trua, caId, p1);
            phieu(st, donA, "receipt", "bank_transfer", 1_000_000, "confirmed", truaHqua, null, null);

            // Đơn B ở CLB 2.
            long donB = taoDon(st, "ORD-TQ-B", b2, khach2);
            dong(st, donB, 1, pv, 999);
            phieu(st, donB, "receipt", "bank_transfer", 999, "confirmed", trua, null, null);

            // Vào cửa: hai lượt hôm nay, một lượt hôm qua, một lần bị từ chối hôm nay.
            long dv = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'GYM961', 'Gym', true, now(), now()) RETURNING id");
            long quyen = mot(st, "INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited) VALUES (" + TENANT + ", " + g1 + ", " + ghe1
                    + ", " + dv + ", 'access', true) RETURNING id");
            for (String luc : List.of(trua, trua + " + interval '1 hour'", truaHqua)) {
                st.executeUpdate("INSERT INTO access_visits (tenant_id, branch_id, participant_id, customer_id,"
                        + " entitlement_id, checked_in_at, checked_out_at, idempotency_key) VALUES (" + TENANT + ", " + b1 + ", "
                        + ghe1 + ", " + khach + ", " + quyen + ", " + luc + ", " + luc + " + interval '30 minute', 'tq-" + System.nanoTime() + "')");
            }
            st.executeUpdate("INSERT INTO access_attempts (tenant_id, branch_id, attempted_at, result, reason_code)"
                    + " VALUES (" + TENANT + ", " + b1 + ", " + trua + ", 'denied', 'EXPIRED')");

            // Lead: trigger tự mở Lead cho khách mới — bỏ hết rồi dựng đúng phễu cần thử.
            long x = khachMoi(st, "X", "0916961001");
            long y = khachMoi(st, "Y", "0916961002");
            long z = khachMoi(st, "Z", "0916961003");
            st.executeUpdate("DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT);
            st.executeUpdate("DELETE FROM leads WHERE tenant_id = " + TENANT);
            lead(st, khach, b1, "new", trua);
            lead(st, x, b1, "won", trua);
            lead(st, y, b2, "contacted", trua);
            lead(st, z, b1, "lost", truaHqua);
        }
    }

    private long taoDon(Statement st, String so, long branch, long customer) throws SQLException {
        return mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                + " created_by) VALUES (" + TENANT + ", '" + so + "', " + branch + ", " + customer
                + ", 'contract', 'confirmed', 'VND', " + userId + ") RETURNING id");
    }

    private long dong(Statement st, long order, int line, long pv, long tien) throws SQLException {
        return mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + order + ", " + line + ", " + pv
                + ", 'Gói TQ', 1, " + tien + ", 0, 0, 0, " + tien + ", 0, " + tien + ") RETURNING id");
    }

    private long goi(Statement st, String so, long item, String hetHan) throws SQLException {
        return mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                + TENANT + ", '" + so + "', " + item + ", 'active', now() - interval '100 day',"
                + " now() - interval '100 day', " + hetHan + ", 1, 1, 0, false, false) RETURNING id");
    }

    private long ghe(Statement st, long membership, long customer) throws SQLException {
        return mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + membership + ", " + customer
                + ", false, now() - interval '100 day', now(), now()) RETURNING id");
    }

    private long phieu(Statement st, long order, String chieu, String cach, long tien, String trangThai, String luc,
                       String ca, Long goc) throws SQLException {
        String k = "TQ961-" + System.nanoTime();
        return mot(st, "INSERT INTO payments (tenant_id, receipt_no, order_id, direction, original_payment_id, method,"
                + " amount, status, paid_at, received_by, idempotency_key, confirmed_at, confirmed_by, cash_session_id, notes)"
                + " VALUES (" + TENANT + ", '" + k + "', " + order + ", '" + chieu + "', " + goc + ", '" + cach
                + "', " + tien + ", '" + trangThai + "', " + luc + ", " + userId + ", '" + k + "', "
                + ("confirmed".equals(trangThai) ? luc + ", " + userId : "null, null") + ", " + ca + ", "
                + ("refund".equals(chieu) ? "'Khách đổi ý'" : "null") + ") RETURNING id");
    }

    private long khachMoi(Statement st, String ten, String sdt) throws SQLException {
        return mot(st, "INSERT INTO customers (tenant_id, full_name, phone) VALUES (" + TENANT + ", 'Khách " + ten
                + "', '" + sdt + "') RETURNING id");
    }

    private void lead(Statement st, long customer, long branch, String stage, String luc) throws SQLException {
        st.executeUpdate("INSERT INTO leads (tenant_id, customer_id, branch_id, stage, created_at, updated_at)"
                + " VALUES (" + TENANT + ", " + customer + ", " + branch + ", '" + stage + "', " + luc + ", " + luc + ")");
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : List.of(
                    "DELETE FROM access_attempts WHERE tenant_id = " + TENANT,
                    "DELETE FROM access_visits WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT,
                    "DELETE FROM notifications WHERE tenant_id = " + TENANT,
                    "DELETE FROM renewal_milestones WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_owner_history WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(sql);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private void nguCanh(Statement st) throws SQLException {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + userId + "', false)");
    }

    private static long mot(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static long so(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getBigDecimal(1).longValue();
        }
    }
}
