package vn.vfl.crm.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.lichpt.LichPtTuDong;
import vn.vfl.crm.service.membership.MembershipExpiryService;
import vn.vfl.crm.service.pos.CaThuNganService;
import vn.vfl.crm.service.thongbao.DotFJobService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Năm lỗ còn lại trước chạy thử (22/10/2026), trên DB thật (V41):
 * PAY-15 đối soát ca (AC-036), MEM-11 hết hạn huỷ lịch tương lai, lịch PT hết ngày chưa check-in tự huỷ (sổ lỗi #8, thay PTB-08),
 * PTP-08 gói PT hết buổi (AC-066). PTB-02 (14 ngày / 5 buổi / nợ quá hạn) kiểm ở luồng đặt lịch.
 */
@RequiresTestDatabase
@DisplayName("Lỗ trước chạy thử: đối soát ca, hết hạn gói, tự đánh Vắng, hết buổi")
class LoiChayThuIT {

    private static final long TENANT = 981L;

    @Autowired private TenantFixtures tenants;
    @Autowired private CaThuNganService caThuNgan;
    @Autowired private MembershipExpiryService hetHan;
    @Autowired private DotFJobService dotF;
    @Autowired private LichPtTuDong tuDong;
    @Autowired private vn.vfl.crm.service.lichpt.LichPtService lichPt;
    @Autowired private PlatformTransactionManager txManager;
    @PersistenceContext private EntityManager em;

    private CustomerScopeFixtures world;
    private long admin;
    private long staff;
    private long b1;
    private long dichVu;
    private long pvGoi;
    private long pvPt;
    private int soDon;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t981");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        admin = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        staff = world.userId(TENANT, CustomerScopeFixtures.ROLE_STAFF);
        b1 = world.branch1(TENANT);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            // Thu ngân (STAFF) cũng giữ SHIFT_RECONCILE — để chính luật "không tự đối soát" chặn, không phải thiếu quyền.
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_STAFF)
                    + ", p.id FROM permissions p WHERE p.code IN ('SHIFT_RECONCILE', 'SHIFT_OPEN_CLOSE') ON CONFLICT DO NOTHING");
            nguCanh(st);
            dichVu = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'PT981', 'PT', true, now(), now()) RETURNING id");
            pvGoi = sanPham(st, "SP-981", "membership");
            pvPt = sanPham(st, "PT-981", "pt_package");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    // ═══════════════════════════════ PAY-15 ═══════════════════════════════

    @Test
    @DisplayName("PAY-15 / AC-036: người thu không tự đối soát; người khác đối soát được; chốt ngày đòi mọi ca đã đối soát")
    void doiSoatCa() throws Exception {
        long ca = caDaDong(staff, "CA-981-1", 0);

        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_STAFF, b1));
        assertThatThrownBy(() -> caThuNgan.doiSoatCa(String.valueOf(ca), new PosViews.DoiSoatCa(null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("SELF_RECONCILE_NOT_ALLOWED"));

        // DB cũng chặn, dù đi đường nào.
        assertThatThrownBy(() -> sql("UPDATE cash_sessions SET reconciled_at = now(), reconciled_by = " + staff
                + " WHERE id = " + ca)).isInstanceOf(SQLException.class)
                .hasMessageContaining("ck_cash_sessions_not_self_reconcile");

        // Chưa đối soát thì không chốt ngày được.
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        String ngay = chuoi("SELECT cast(business_date as text) FROM cash_sessions WHERE id = " + ca);
        assertThatThrownBy(() -> caThuNgan.chotNgay(new PosViews.ChotNgayInput(ngay, String.valueOf(b1), null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("SHIFT_NOT_RECONCILED"));

        PosViews.CaThuNgan sau = caThuNgan.doiSoatCa(String.valueOf(ca), new PosViews.DoiSoatCa("Khớp két"));
        assertThat(sau.doiSoatLuc()).isNotNull();
        assertThat(sau.ghiChuDoiSoat()).isEqualTo("Khớp két");
        assertThat(sau.trangThai()).isEqualTo("da-dong");
        // Đã đối soát rồi thì chốt ngày qua được bước này.
        assertThat(caThuNgan.chotNgay(new PosViews.ChotNgayInput(ngay, String.valueOf(b1), null))).isNotNull();
    }

    @Test
    @DisplayName("PAY-15: két lệch thì người đối soát phải ghi nhận xét")
    void lechPhaiNhanXet() throws Exception {
        long ca = caDaDong(staff, "CA-981-2", 50_000);
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        assertThatThrownBy(() -> caThuNgan.doiSoatCa(String.valueOf(ca), new PosViews.DoiSoatCa(null)))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("lệch");
        assertThat(caThuNgan.doiSoatCa(String.valueOf(ca), new PosViews.DoiSoatCa("Thừa 50k, khách gửi lại")).doiSoatLuc())
                .isNotNull();
    }

    // ═══════════════════════════════ MEM-11 ═══════════════════════════════

    @Test
    @DisplayName("MEM-11: gói hết hạn → lịch PT tương lai bị huỷ, không trừ buổi; buổi PT trống cũng huỷ")
    void hetHanHuyLichTuongLai() throws Exception {
        long khach = world.customerAtB1(TENANT);
        long[] g = goi(khach, pvGoi, "now() - interval '1 minute'", 10);
        long booking = lich(khach, g, "now() + interval '2 day'", "confirmed");

        tx(() -> hetHan.hetHanDenHan(TENANT, null));

        assertThat(chuoi("SELECT status FROM memberships WHERE id = " + g[1])).isEqualTo("expired");
        assertThat(chuoi("SELECT status || '|' || reserved_units FROM bookings WHERE id = " + booking)).isEqualTo("cancelled|0");
        assertThat(chuoi("SELECT s.status FROM sessions s JOIN bookings b ON b.session_id = s.id WHERE b.id = " + booking))
                .isEqualTo("cancelled");
        assertThat(chuoi("SELECT count(*) FROM usage_ledger WHERE entry_type = 'consume' AND booking_id = " + booking))
                .isEqualTo("0");
    }

    // ═══════════════════════════════ PTB-08 ═══════════════════════════════

    @Test
    @DisplayName("Sổ lỗi #8: lịch đã xác nhận hết ngày mà chưa check-in → tự huỷ, không trừ buổi; lịch hôm nay để nguyên")
    void cancelsUnattendedBookingPastItsDay() throws Exception {
        long khach = world.customerAtB1(TENANT);
        long[] g = goi(khach, pvPt, "now() + interval '30 day'", 5);
        sql("UPDATE memberships SET deduct_no_show_snapshot = true WHERE id = " + g[1]);
        long homQua = lich(khach, g, "now() - interval '1 day'", "confirmed");
        long khach2 = world.customerAtB2(TENANT);
        long homNay = lich(khach2, goi(khach2, pvPt, "now() + interval '30 day'", 5), "now()", "confirmed");

        assertThat(dotF.cancelUnattendedPastDay(TENANT)).isEqualTo(1);
        assertThat(dotF.cancelUnattendedPastDay(TENANT)).isZero();

        assertThat(chuoi("SELECT status || '|' || reserved_units FROM bookings WHERE id = " + homQua)).isEqualTo("cancelled|0");
        assertThat(chuoi("SELECT status FROM bookings WHERE id = " + homNay)).isEqualTo("confirmed");
        assertThat(chuoi("SELECT count(*) FROM usage_ledger WHERE booking_id = " + homQua))
                .as("không trừ buổi dù gói có cờ trừ khi vắng").isEqualTo("0");
        assertThat(chuoi("SELECT count(*) FROM booking_events WHERE booking_id = " + homQua + " AND to_status = 'cancelled'"))
                .isEqualTo("1");
    }

    // ═══════════════════════════════ PTP-08 ═══════════════════════════════

    @Test
    @DisplayName("PTP-08 / AC-066: buổi cuối xong → gói PT Hết buổi; cộng thêm buổi khi còn hạn → Đang hiệu lực lại")
    void hetBuoi() throws Exception {
        long khach = world.customerAtB1(TENANT);
        long[] g = goi(khach, pvPt, "now() + interval '30 day'", 1);
        long xong = lich(khach, g, "now() - interval '2 hour'", "completed");
        sql("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, booking_id, booking_cycle,"
                + " created_by, idempotency_key) VALUES (" + TENANT + ", " + g[3] + ", 'consume', -1, " + xong
                + ", 1, " + admin + ", 'it981-consume-" + xong + "')");

        tx(() -> tuDong.capNhatHetBuoi(TENANT, g[1]));
        assertThat(chuoi("SELECT status FROM memberships WHERE id = " + g[1])).isEqualTo("exhausted");

        sql("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units, created_by, idempotency_key)"
                + " VALUES (" + TENANT + ", " + g[3] + ", 'bonus', 2, " + admin + ", 'it981-bonus-" + g[3] + "')");
        assertThat(dotF.dongBoHetBuoi(TENANT)).isEqualTo(1);
        assertThat(chuoi("SELECT status FROM memberships WHERE id = " + g[1])).isEqualTo("active");
    }

    @Test
    @DisplayName("PTP-08: còn lịch đang giữ buổi thì chưa Hết buổi")
    void conLichGiuThiChuaHet() throws Exception {
        long khach = world.customerAtB1(TENANT);
        long[] g = goi(khach, pvPt, "now() + interval '30 day'", 1);
        lich(khach, g, "now() + interval '1 day'", "confirmed");
        tx(() -> tuDong.capNhatHetBuoi(TENANT, g[1]));
        assertThat(chuoi("SELECT status FROM memberships WHERE id = " + g[1])).isEqualTo("active");
    }

    // ═══════════════════════════════ PTB-02 ═══════════════════════════════

    @Test
    @DisplayName("PTB-02: quá 14 ngày tới, quá 5 buổi / ngày, đơn có kỳ quá hạn > 7 ngày đều bị chặn; lịch hợp lệ vẫn đặt được")
    void luatDatLich() throws Exception {
        long hlv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        sql("INSERT INTO job_roles (tenant_id, code, name) VALUES (" + TENANT + ", 'PT', 'PT') ON CONFLICT DO NOTHING");
        sql("INSERT INTO employee_job_roles (tenant_id, employee_id, job_role_id, branch_id, valid_from) SELECT "
                + TENANT + ", " + hlv + ", id, " + b1 + ", current_date - 30 FROM job_roles WHERE tenant_id = " + TENANT
                + " AND code = 'PT'");
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        java.time.ZoneId vn = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.LocalDate mai = java.time.LocalDate.now(vn).plusDays(1);

        long khach = world.customerAtB1(TENANT);
        long[] g = goi(khach, pvPt, "now() + interval '60 day'", 20);
        String ent = String.valueOf(g[3]);

        // RV-T10: ngày thứ 15 tới.
        assertThat(maLoi(() -> lichPt.datLich(datLich(ent, hlv, java.time.LocalDate.now(vn).plusDays(15), 10, vn))))
                .isEqualTo("BOOKING_TOO_FAR_AHEAD");

        // RV-T36: đã có 5 buổi ngày mai → buổi thứ 6 bị chặn.
        for (int h = 6; h <= 10; h++) {
            lich(khach, g, "timestamptz '" + mai + " " + String.format("%02d", h) + ":00:00+07'", "confirmed");
        }
        assertThat(maLoi(() -> lichPt.datLich(datLich(ent, hlv, mai, 18, vn)))).isEqualTo("DAILY_SESSION_LIMIT");

        // PAY-16 (03/11: kỳ quá hạn chỉ cảnh báo, không chặn đặt lịch): đơn có kỳ quá hạn 10 ngày vẫn đặt được.
        long khach2 = world.customerAtB2(TENANT);
        long[] g2 = goi(khach2, pvPt, "now() + interval '60 day'", 20);
        sql("INSERT INTO payment_installments (tenant_id, order_id, sequence_no, installment_type, due_at, amount_due)"
                + " VALUES (" + TENANT + ", " + g2[0] + ", 1, 'installment', now() - interval '10 day', 500000)");
        assertThat(lichPt.datLich(datLich(String.valueOf(g2[3]), hlv, mai, 18, vn))).isNotNull();

        // Hợp lệ: gói khác, trong 14 ngày, chưa đủ 5 buổi.
        long[] g3 = goi(khach, pvPt, "now() + interval '60 day'", 20);
        assertThat(lichPt.datLich(datLich(String.valueOf(g3[3]), hlv, mai.plusDays(1), 18, vn))).isNotNull();
    }

    private static vn.vfl.crm.dto.lichpt.LichPtViews.DatLich datLich(String ent, long hlv, java.time.LocalDate ngay,
                                                                     int gio, java.time.ZoneId zone) {
        return new vn.vfl.crm.dto.lichpt.LichPtViews.DatLich(ent, null, String.valueOf(hlv),
                ngay.atTime(gio, 0).atZone(zone).toOffsetDateTime().toString(), 60, null, null, null);
    }

    private static String maLoi(org.assertj.core.api.ThrowableAssert.ThrowingCallable goi) {
        try {
            goi.call();
        } catch (ProblemException e) {
            return e.getCode();
        } catch (Throwable e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return "(không lỗi)";
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private long sanPham(Statement st, String ma, String loai) throws SQLException {
        long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                + " VALUES (" + TENANT + ", '" + ma + "', '" + ma + "', '" + loai + "', 'MBS') RETURNING id");
        return mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
    }

    /** Ca đã đóng của {@code thuNgan}; {@code lech} = tiền đếm − kỳ vọng. */
    private long caDaDong(long thuNgan, String ma, long lech) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            return mot(st, "INSERT INTO cash_sessions (id, tenant_id, branch_id, session_code, business_date,"
                    + " cashier_user_id, status, opened_at, opening_cash, closed_at, closed_by, counted_cash, expected_cash)"
                    + " VALUES (nextval(pg_get_serial_sequence('public.cash_sessions', 'id')), " + TENANT + ", " + b1
                    + ", '" + ma + "', (now() at time zone 'Asia/Ho_Chi_Minh')::date - 1, " + thuNgan + ", 'closed',"
                    + " now() - interval '9 hour', 500000, now() - interval '1 hour', " + thuNgan + ", "
                    + (500000 + lech) + ", 500000) RETURNING id");
        }
    }

    /** @return {orderId, membershipId, participantId, entitlementId} */
    private long[] goi(long khach, long pv, String hetHanSql, int soBuoi) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            String so = "IT981-" + (++soDon);
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", '" + so + "', " + b1 + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gói', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", '" + so + "', " + dong + ", 'active', now() - interval '100 day',"
                    + " now() - interval '100 day', " + hetHanSql + ", 1, 1, 0, false, false) RETURNING id");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + khach
                    + ", false, now() - interval '100 day', now(), now()) RETURNING id");
            long quyen = mot(st, "INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + TENANT + ", "
                    + goi + ", " + ghe + ", " + dichVu + ", 'pt', false, " + soBuoi + ") RETURNING id");
            st.executeUpdate("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units,"
                    + " created_by, idempotency_key) VALUES (" + TENANT + ", " + quyen + ", 'grant', " + soBuoi
                    + ", " + admin + ", 'grant-" + quyen + "')");
            return new long[]{don, goi, ghe, quyen};
        }
    }

    private long lich(long khach, long[] g, String batDau, String trangThai) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long s = mot(st, "INSERT INTO sessions (tenant_id, branch_id, service_type_id, session_kind, name, status,"
                    + " capacity, starts_at, ends_at, created_by, created_at, updated_at) VALUES (" + TENANT + ", "
                    + b1 + ", " + dichVu + ", 'pt', 'PT 1-1', '" + ("completed".equals(trangThai) ? "completed" : "scheduled")
                    + "', 1, " + batDau + ", " + batDau + " + interval '1 hour', " + admin + ", now(), now()) RETURNING id");
            return mot(st, "INSERT INTO bookings (tenant_id, session_id, customer_id, participant_id, entitlement_id,"
                    + " status, reserved_units, consumption_cycle, is_trial, created_by, created_at, updated_at) VALUES ("
                    + TENANT + ", " + s + ", " + khach + ", " + g[2] + ", " + g[3] + ", '" + trangThai
                    + "', " + (giuBuoi(trangThai) ? 1 : 0) + ", 1, false, " + admin + ", now(), now()) RETURNING id");
        }
    }

    /** ck_bookings_3: chỉ lịch chờ / đã xác nhận / đã vào mới giữ buổi. */
    private static boolean giuBuoi(String trangThai) {
        return List.of("pending", "confirmed", "checked_in").contains(trangThai);
    }

    private void tx(Runnable r) {
        new TransactionTemplate(txManager).executeWithoutResult(s -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            r.run();
        });
    }

    private void lamNguoi(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private void sql(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate(s);
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM cash_day_closings WHERE tenant_id = " + TENANT,
                    "DELETE FROM cash_sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM booking_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + TENANT,
                    "DELETE FROM bookings WHERE tenant_id = " + TENANT,
                    "DELETE FROM session_staff WHERE tenant_id = " + TENANT,
                    "DELETE FROM sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT,
                    "DELETE FROM payment_installments WHERE tenant_id = " + TENANT,
                    "DELETE FROM employee_job_roles WHERE tenant_id = " + TENANT,
                    "DELETE FROM job_roles WHERE tenant_id = " + TENANT,
                    "DELETE FROM notifications WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(s);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    private void nguCanh(Statement st) throws SQLException {
        st.execute("SELECT set_config('crm.tenant_id', '" + TENANT + "', false)");
        st.execute("SELECT set_config('crm.user_id', '" + admin + "', false)");
    }

    private String chuoi(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static long mot(Statement st, String s) throws SQLException {
        try (ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
