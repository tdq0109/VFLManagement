package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sáu view đối soát có thật sự phát hiện được lỗi không.
 *
 * <h2>Vì sao bài test này tồn tại</h2>
 *
 * Mỗi view ở V13 tương ứng một lỗi ĐÃ XẢY RA THẬT trong đợt này và đã sống hàng tuần trước khi
 * có người tình cờ nhìn thấy. Một view đối soát viết sai thì tệ hơn không có view: nó trả về 0
 * và mọi người tin là sạch.
 *
 * <p>Nên mỗi ca dưới đây DỰNG đúng cái lỗi ấy rồi kiểm view có đếm được nó, và — quan trọng
 * không kém — kiểm rằng dữ liệu ĐÚNG không bị đếm. Một view báo động giả liên tục cũng dẫn tới
 * cùng kết cục: không ai nhìn nữa.
 */
@RequiresTestDatabase
@DisplayName("View đối soát vận hành")
class DoiSoatViewIT {

    private static final long TENANT = 906L;

    @Autowired private TenantFixtures fixtures;
    @Autowired private JdbcTemplate jdbcTemplate;

    private long branchId;
    private long userId;
    private long customerId;
    private long productVersionId;

    @BeforeEach
    void prepare() throws Exception {
        fixtures.enableAppRoleLogin();
        xoaDuLieu();
        fixtures.seedTenant(TENANT, "t906");
        dungDanhMuc();
    }

    @AfterEach
    void cleanup() throws Exception {
        xoaDuLieu();
    }

    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("hợp đồng completed mà gói pending BỊ ĐẾM — lỗi 24/09, trước đây chỉ phát hiện bằng mắt")
    void hopDongHoanTatGoiChuaSong() {
        long orderId = dungDon("ORD-A");
        long itemId = dungDongDon(orderId, "10000000.00");
        dungHopDong(orderId, "HD-A", "completed");
        dungGoi(itemId, "MEM-A", "pending", null);

        assertThat(dem("v_doi_soat_hop_dong_hoan_tat_goi_chua_song")).isEqualTo(1);
    }

    @Test
    @DisplayName("gói active thì KHÔNG bị đếm — view không báo động giả")
    void goiActiveThiKhongDem() {
        long orderId = dungDon("ORD-B");
        long itemId = dungDongDon(orderId, "10000000.00");
        dungHopDong(orderId, "HD-B", "completed");
        dungGoi(itemId, "MEM-B", "active", null);

        assertThat(dem("v_doi_soat_hop_dong_hoan_tat_goi_chua_song")).isZero();
    }

    @Test
    @DisplayName("gói `scheduled` KHÔNG phải lệch: đã quyết định xong, chỉ chưa tới ngày")
    void goiScheduledKhongPhaiLech() {
        long orderId = dungDon("ORD-C");
        long itemId = dungDongDon(orderId, "10000000.00");
        dungHopDong(orderId, "HD-C", "completed");
        dungGoi(itemId, "MEM-C", "scheduled", "now() + interval '30 days'");

        assertThat(dem("v_doi_soat_hop_dong_hoan_tat_goi_chua_song")).isZero();
    }

    @Test
    @DisplayName("phiếu thu không có dòng phân bổ BỊ ĐẾM — trạng thái của mọi phiếu trước 24/09")
    void phieuThuChuaPhanBo() {
        long orderId = dungDon("ORD-D");
        dungDongDon(orderId, "10000000.00");
        dungPhieuThu(orderId, "10000000.00", "confirmed");

        assertThat(dem("v_doi_soat_phieu_thu_chua_phan_bo")).isEqualTo(1);
    }

    @Test
    @DisplayName("Σ allocation lệch số tiền phiếu BỊ ĐẾM")
    void phanBoLech() {
        long orderId = dungDon("ORD-E");
        long itemId = dungDongDon(orderId, "10000000.00");
        long paymentId = dungPhieuThu(orderId, "10000000.00", "confirmed");
        // Chỉ phân bổ 6 triệu cho một phiếu 10 triệu: đúng hình dạng của một lần ghi nửa chừng.
        dungPhanBo(paymentId, itemId, "6000000.00");

        assertThat(dem("v_doi_soat_phieu_thu_chua_phan_bo")).isZero();
        assertThat(dem("v_doi_soat_phan_bo_lech")).isEqualTo(1);
    }

    @Test
    @DisplayName("phân bổ khớp tuyệt đối thì KHÔNG bị đếm")
    void phanBoKhopThiKhongDem() {
        long orderId = dungDon("ORD-F");
        long itemId = dungDongDon(orderId, "10000000.00");
        long paymentId = dungPhieuThu(orderId, "10000000.00", "confirmed");
        dungPhanBo(paymentId, itemId, "10000000.00");

        assertThat(dem("v_doi_soat_phan_bo_lech")).isZero();
    }

    @Test
    @DisplayName("gói active với 0 quyền lợi BỊ ĐẾM — tiêu chí §20 dòng 10")
    void goiSongThieuQuyenLoi() {
        long orderId = dungDon("ORD-G");
        long itemId = dungDongDon(orderId, "10000000.00");
        dungGoi(itemId, "MEM-G", "active", null);
        // Không participant, không branch access, không entitlement.

        assertThat(dem("v_doi_soat_goi_song_thieu_du_lieu")).isEqualTo(1);
    }

    @Test
    @DisplayName("gói pending KHÔNG bị đếm ở view 'gói sống thiếu dữ liệu' — nó chưa sống")
    void goiPendingKhongDem() {
        long orderId = dungDon("ORD-H");
        long itemId = dungDongDon(orderId, "10000000.00");
        dungGoi(itemId, "MEM-H", "pending", null);

        assertThat(dem("v_doi_soat_goi_song_thieu_du_lieu")).isZero();
    }

    @Test
    @DisplayName("gói đã hẹn quá hạn BỊ ĐẾM — job chết lặng phải lộ ra ở đây")
    void goiHenQuaHan() {
        long orderId = dungDon("ORD-I");
        long itemId = dungDongDon(orderId, "10000000.00");
        dungGoi(itemId, "MEM-I", "scheduled", "now() - interval '2 days'");

        assertThat(dem("v_doi_soat_goi_hen_qua_han")).isEqualTo(1);
    }

    @Test
    @DisplayName("gói hẹn CHƯA tới hạn thì không bị đếm")
    void goiHenChuaToiHan() {
        long orderId = dungDon("ORD-J");
        long itemId = dungDongDon(orderId, "10000000.00");
        dungGoi(itemId, "MEM-J", "scheduled", "now() + interval '30 days'");

        assertThat(dem("v_doi_soat_goi_hen_qua_han")).isZero();
    }

    @Test
    @DisplayName("gói mắc kích hoạt vào danh sách việc cần làm, kèm mã và lý do")
    void goiMacKichHoat() {
        long orderId = dungDon("ORD-K");
        long itemId = dungDongDon(orderId, "10000000.00");
        long goiId = dungGoi(itemId, "MEM-K", "pending", null);
        jdbcTemplate.update("UPDATE memberships SET activation_block_code = 'BENEFITS_READY',"
                + " activation_block_detail = 'Gói chưa có quyền lợi nào.',"
                + " last_activation_attempt_at = now() WHERE id = " + goiId);

        assertThat(dem("v_doi_soat_goi_mac_kich_hoat")).isEqualTo(1);
        String ma = jdbcTemplate.queryForObject(
                "SELECT activation_block_code FROM v_doi_soat_goi_mac_kich_hoat"
                        + " WHERE tenant_id = " + TENANT, String.class);
        assertThat(ma).isEqualTo("BENEFITS_READY");
    }

    @Test
    @DisplayName("mỗi view có tenant_id để lọc — dữ liệu tenant khác không lẫn vào")
    void loTenantIdDeLoc() {
        /* Phần đọc lọc `WHERE tenant_id = ?`. Một view thiếu cột ấy sẽ làm câu lệnh hỏng ở
           runtime chứ không ở lúc biên dịch, nên nó được kiểm ở đây. */
        for (String v : List_VIEW) {
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM information_schema.columns"
                            + " WHERE table_name = ? AND column_name = 'tenant_id'",
                    Integer.class, v))
                    .as("view %s thiếu cột tenant_id", v)
                    .isEqualTo(1);
        }
    }

    private static final java.util.List<String> List_VIEW = java.util.List.of(
            "v_doi_soat_hop_dong_hoan_tat_goi_chua_song",
            "v_doi_soat_phieu_thu_chua_phan_bo",
            "v_doi_soat_phan_bo_lech",
            "v_doi_soat_goi_song_thieu_du_lieu",
            "v_doi_soat_goi_hen_qua_han",
            "v_doi_soat_goi_mac_kich_hoat");

    // ═══════════════════════════════════════════════════════════════════
    // Dựng và dọn dữ liệu
    // ═══════════════════════════════════════════════════════════════════

    private int dem(String view) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + view + " WHERE tenant_id = " + TENANT, Integer.class);
        return n == null ? 0 : n;
    }

    private void dungDanhMuc() throws Exception {
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            branchId = mot(st, "SELECT min(id) FROM branches WHERE tenant_id = " + TENANT);
            userId = mot(st, "INSERT INTO users (tenant_id, login, is_active) VALUES ("
                    + TENANT + ", 'ds@t906.vn', true) RETURNING id");
            customerId = mot(st, "INSERT INTO customers (tenant_id, full_name) VALUES ("
                    + TENANT + ", 'Khách đối soát') RETURNING id");
            long productId = mot(st, "INSERT INTO products (tenant_id, code, name, product_type,"
                    + " revenue_category, is_active) VALUES ("
                    + TENANT + ", 'DS-GOI', 'Gói đối soát', 'membership', 'MBS', true)"
                    + " RETURNING id");
            productVersionId = mot(st, "INSERT INTO product_versions (tenant_id, product_id,"
                    + " version_no, valid_from, list_price_gross, tax_rate, duration_months,"
                    + " duration_days, max_participants, activation_payment_ratio,"
                    + " cancel_cutoff_minutes, deduct_late_cancel, deduct_no_show) VALUES ("
                    + TENANT + ", " + productId + ", 1, now(), 10000000.00, 0.08, 12, 0, 1, 1,"
                    + " 0, false, false) RETURNING id");
        }
    }

    private long dungDon(String maDon) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel,"
                        + " status, currency, created_by) VALUES ("
                        + TENANT + ", '" + maDon + "', " + branchId + ", " + customerId
                        + ", 'contract', 'confirmed', 'VND', " + userId + ") RETURNING id",
                Long.class);
    }

    /**
     * Một dòng đơn tổng {@code gross} (số khách trả), gross = net + tax (ck_order_items_6). QĐ1 (V39):
     * đơn giá là tiền CHƯA VAT nên {@code unit_price_gross = net} để ck_order_items_7 (kiểm net) đúng.
     */
    private long dungDongDon(long orderId, String gross) {
        java.math.BigDecimal g = new java.math.BigDecimal(gross);
        java.math.BigDecimal thue = g.multiply(new java.math.BigDecimal("0.08"))
                .divide(new java.math.BigDecimal("1.08"), 2, java.math.RoundingMode.HALF_UP);
        return jdbcTemplate.queryForObject(
                "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                        + " sale_type, description_snapshot, quantity, unit_price_gross,"
                        + " discount_rate, discount_amount, tax_rate, gross_amount, tax_amount,"
                        + " net_amount, is_gift, bonus_months, bonus_days, bonus_sessions) VALUES ("
                        + TENANT + ", " + orderId + ", 1, " + productVersionId
                        + ", 'new', 'Gói đối soát v1', 1, " + g.subtract(thue).toPlainString()
                        + ", 0, 0, 0.08, " + g.toPlainString() + ", " + thue.toPlainString()
                        + ", " + g.subtract(thue).toPlainString()
                        + ", false, 0, 0, 0) RETURNING id",
                Long.class);
    }

    private void dungHopDong(long orderId, String maHopDong, String workflow) {
        /* `completed` phải kèm bằng chứng ký và completed_at — ck_contracts_signed_evidence và
           ck_contracts_workflow_pair. Đúng thứ tự mà lệnh thật ghi. */
        boolean daKy = "signed".equals(workflow) || "completed".equals(workflow);
        jdbcTemplate.update(
                "INSERT INTO contracts (tenant_id, contract_no, order_id, contract_type, status,"
                        + " workflow_status, signed_at, signature_mode, content_hash, completed_at)"
                        + " VALUES (" + TENANT + ", '" + maHopDong + "', " + orderId + ", 'new', "
                        + (daKy ? "'signed'" : "'draft'") + ", '" + workflow + "', "
                        + (daKy ? "now(), 'paper', repeat('0', 64)" : "NULL, NULL, NULL") + ", "
                        + ("completed".equals(workflow) ? "now()" : "NULL") + ")");
    }

    /** @param mocHen biểu thức SQL cho {@code scheduled_activation_at}, hoặc null */
    private long dungGoi(long itemId, String maGoi, String status, String mocHen) {
        /* `scheduled`/`active` đòi đủ ba mốc thời gian (ck_membership_active_dates), và
           `scheduled` đòi thêm mốc hẹn (ck_memberships_scheduled_at). */
        boolean coMoc = !"pending".equals(status);
        return jdbcTemplate.queryForObject(
                "INSERT INTO memberships (tenant_id, membership_no, order_item_id, instance_no,"
                        + " status, activated_at, valid_from, valid_until,"
                        + " max_participants_snapshot, quota_policy_snapshot,"
                        + " activation_payment_ratio_snapshot, cancel_cutoff_minutes_snapshot,"
                        + " deduct_late_cancel_snapshot, deduct_no_show_snapshot,"
                        + " scheduled_activation_at) VALUES ("
                        + TENANT + ", '" + maGoi + "', " + itemId + ", 1, '" + status + "', "
                        + (coMoc ? "now(), now(), now() + interval '12 months'" : "NULL, NULL, NULL")
                        + ", 1, NULL, 1, 0, false, false, "
                        + (mocHen == null ? "NULL" : mocHen) + ") RETURNING id",
                Long.class);
    }

    private long dungPhieuThu(long orderId, String soTien, String status) {
        /* `payments` không có branch_id — CLB suy từ đơn. `receipt_no` và `idempotency_key`
           đều NOT NULL và unique theo tenant, nên mỗi phiếu cần một giá trị riêng. */
        String duyNhat = "DS-" + orderId + "-" + System.nanoTime();
        // ck_payment_confirmed_metadata: đã `confirmed` thì phải có confirmed_at và confirmed_by.
        boolean daXacMinh = "confirmed".equals(status);
        return jdbcTemplate.queryForObject(
                "INSERT INTO payments (tenant_id, receipt_no, order_id, direction, method, amount,"
                        + " status, paid_at, received_by, idempotency_key, confirmed_at,"
                        + " confirmed_by) VALUES ("
                        + TENANT + ", '" + duyNhat + "', " + orderId + ", 'receipt', 'cash', "
                        + soTien + ", '" + status + "', now(), " + userId
                        + ", '" + duyNhat + "', "
                        + (daXacMinh ? "now(), " + userId : "NULL, NULL") + ") RETURNING id",
                Long.class);
    }

    private void dungPhanBo(long paymentId, long itemId, String gross) {
        java.math.BigDecimal g = new java.math.BigDecimal(gross);
        java.math.BigDecimal thue = g.multiply(new java.math.BigDecimal("0.08"))
                .divide(new java.math.BigDecimal("1.08"), 2, java.math.RoundingMode.HALF_UP);
        jdbcTemplate.update(
                "INSERT INTO payment_allocations (tenant_id, payment_id, order_item_id,"
                        + " gross_amount, tax_amount, net_amount, allocated_pos_fee) VALUES ("
                        + TENANT + ", " + paymentId + ", " + itemId + ", " + g.toPlainString()
                        + ", " + thue.toPlainString() + ", " + g.subtract(thue).toPlainString()
                        + ", 0)");
    }

    private static long mot(Statement st, String sql) throws Exception {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** Dọn theo thứ tự ngược khoá ngoại. */
    private void xoaDuLieu() throws Exception {
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : new String[]{
                    "DELETE FROM payment_allocations WHERE tenant_id = " + TENANT,
                    "DELETE FROM payments           WHERE tenant_id = " + TENANT,
                    "DELETE FROM memberships        WHERE tenant_id = " + TENANT,
                    "DELETE FROM contracts          WHERE tenant_id = " + TENANT,
                    "DELETE FROM order_items        WHERE tenant_id = " + TENANT,
                    "DELETE FROM orders             WHERE tenant_id = " + TENANT,
                    "DELETE FROM product_versions   WHERE tenant_id = " + TENANT,
                    "DELETE FROM products           WHERE tenant_id = " + TENANT,
                    /* Lead do trigger customers_auto_lead tự tạo khi seed khách (V23). */
                    "DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM leads              WHERE tenant_id = " + TENANT,
                    "DELETE FROM customers          WHERE tenant_id = " + TENANT,
                    "DELETE FROM users              WHERE tenant_id = " + TENANT}) {
                st.executeUpdate(sql);
            }
        }
        fixtures.removeTenant(TENANT);
    }
}
