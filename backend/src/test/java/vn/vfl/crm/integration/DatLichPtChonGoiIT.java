package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.lichpt.LichPtViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.lichpt.LichPtService;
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
 * Đặt lịch PT khi khách có nhiều gói PT: danh sách gói có tên gói để phân biệt, buổi đặt giữ chỗ và trừ buổi
 * đúng vào gói được chọn (usage_ledger của gói đó), gói kia không đổi; gói bảo lưu không đặt được.
 */
@RequiresTestDatabase
@DisplayName("Lịch PT — đặt lịch trừ buổi đúng gói được chọn")
class DatLichPtChonGoiIT {

    private static final long TENANT = 997L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private LichPtService lichPt;

    private CustomerScopeFixtures world;
    private long admin;
    private long b1;
    private long khach;
    private long hlv;
    private long dichVu;
    private long pv;
    private int soDon;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t997");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        admin = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        khach = world.customerAtB1(TENANT);
        hlv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            dichVu = mot(st, "INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'PT', 'Personal Training', true, now(), now()) RETURNING id");
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'PT-997', 'PT', 'membership', 'PT') RETURNING id");
            pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("Khách hai gói PT: chọn gói thứ hai thì chỉ gói đó bị giữ chỗ và trừ buổi")
    void truDungGoiDuocChon() throws Exception {
        long[] goiA = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        long[] goiB = goi("PT 24 buổi VIP", "active", "now() + interval '200 day'", 24);
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));

        List<LichPtViews.GoiPt> ds = lichPt.goiPt(String.valueOf(b1), "0900" + khach, null, false);
        assertThat(ds).extracting(LichPtViews.GoiPt::tenGoi).containsExactly("PT 10 buổi", "PT 24 buổi VIP");
        assertThat(ds).allMatch(LichPtViews.GoiPt::datDuoc);

        String batDau = LocalDate.now(VN).plusDays(1).atTime(9, 0).atZone(VN).toOffsetDateTime().toString();
        LichPtViews.BuoiPt b = lichPt.datLich(new LichPtViews.DatLich(String.valueOf(goiB[3]), String.valueOf(goiB[2]),
                String.valueOf(hlv), batDau, 60, String.valueOf(b1), null, "goi"));
        assertThat(b.entitlementId()).isEqualTo(String.valueOf(goiB[3]));
        assertThat(so("SELECT entitlement_id FROM bookings WHERE id = " + b.id())).isEqualTo(goiB[3]);

        // Giữ chỗ: gói B còn khả dụng 23, gói A vẫn 10.
        var sau = lichPt.goiPt(String.valueOf(b1), "0900" + khach, null, false);
        assertThat(khaDung(sau, goiA[3])).isEqualTo(10);
        assertThat(khaDung(sau, goiB[3])).isEqualTo(23);

        // Ghi hoàn thành (override của Quản lý, trừ buổi) → consume vào gói B, gói A không có dòng trừ.
        lichPt.override(b.id(), new LichPtViews.Override("completed", "tru", "Kiểm thử trừ buổi"));
        assertThat(so("SELECT coalesce(sum(delta_units), 0) FROM usage_ledger WHERE entry_type = 'consume'"
                + " AND entitlement_id = " + goiB[3])).isEqualTo(-1);
        assertThat(so("SELECT count(*) FROM usage_ledger WHERE entry_type = 'consume'"
                + " AND entitlement_id = " + goiA[3])).isZero();
        var cuoi = lichPt.goiPt(String.valueOf(b1), "0900" + khach, null, false);
        assertThat(khaDung(cuoi, goiA[3])).isEqualTo(10);
        assertThat(khaDung(cuoi, goiB[3])).isEqualTo(23);
    }

    @Test
    @DisplayName("Sổ lỗi #8: lễ tân check-in tay phải có lý do; quá ân hạn trong ngày vẫn check-in được, lịch sử ghi lý do")
    void manualCheckInNeedsReason() throws Exception {
        long[] goi = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        String batDau = LocalDate.now(VN).plusDays(1).atTime(9, 0).atZone(VN).toOffsetDateTime().toString();
        LichPtViews.BuoiPt b = lichPt.datLich(new LichPtViews.DatLich(String.valueOf(goi[3]), String.valueOf(goi[2]),
                String.valueOf(hlv), batDau, 60, String.valueOf(b1), null, "goi"));
        if ("pending".equals(b.trangThai())) lichPt.xacNhan(b.id());

        // Club local time 12:xx (fixed offset), session started 30 minutes ago: past the 15-minute grace, same day.
        int offset = 12 - java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).getHour();
        String zone = offset == 0 ? "Etc/GMT" : "Etc/GMT" + (offset > 0 ? "-" : "+") + Math.abs(offset);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE branches SET timezone = '" + zone + "' WHERE tenant_id = " + TENANT + " AND id = " + b1);
            st.executeUpdate("UPDATE sessions SET starts_at = now() - interval '30 minute', ends_at = now() + interval '30 minute'"
                    + " WHERE id = (SELECT session_id FROM bookings WHERE id = " + b.id() + ")");
        }

        assertThat(lichPt.buoiCuaKhach(khach, java.time.OffsetDateTime.now().minusDays(1)))
                .filteredOn(x -> x.id().equals(b.id()))
                .singleElement().satisfies(x -> assertThat(x.thaoTac()).contains("check-in"));
        assertThatThrownBy(() -> lichPt.checkIn(b.id(), null))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getStatus()).isEqualTo(400));

        LichPtViews.BuoiPt sau = lichPt.checkIn(b.id(), new LichPtViews.CheckInInput("Khách quên quét mặt"));
        assertThat(sau.trangThai()).isEqualTo("checked_in");
        assertThat(so("SELECT count(*) FROM booking_events WHERE booking_id = " + b.id()
                + " AND to_status = 'checked_in' AND reason = 'Lễ tân xác nhận check-in: Khách quên quét mặt'"
                + " AND actor_user_id IS NOT NULL")).isEqualTo(1);
    }

    @Test
    @DisplayName("Sổ lỗi #8: check-in PT bằng máy Face ID — chờ tới khi khách quét trên máy của CLB thì check-in")
    void faceCheckInByDevice() throws Exception {
        long[] goi = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        String batDau = LocalDate.now(VN).plusDays(1).atTime(9, 0).atZone(VN).toOffsetDateTime().toString();
        LichPtViews.BuoiPt b = lichPt.datLich(new LichPtViews.DatLich(String.valueOf(goi[3]), String.valueOf(goi[2]),
                String.valueOf(hlv), batDau, 60, String.valueOf(b1), null, "goi"));
        if ("pending".equals(b.trangThai())) lichPt.xacNhan(b.id());
        long may;
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            int offset = 12 - java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).getHour();
            st.executeUpdate("UPDATE branches SET timezone = '" + (offset == 0 ? "Etc/GMT" : "Etc/GMT"
                    + (offset > 0 ? "-" : "+") + Math.abs(offset)) + "' WHERE tenant_id = " + TENANT + " AND id = " + b1);
            st.executeUpdate("UPDATE sessions SET starts_at = now() - interval '5 minute', ends_at = now() + interval '55 minute'"
                    + " WHERE id = (SELECT session_id FROM bookings WHERE id = " + b.id() + ")");
            may = mot(st, "INSERT INTO face_devices (tenant_id, branch_id, device_sn, name, purpose, system_user_id)"
                    + " VALUES (" + TENANT + ", " + b1 + ", 'IT997PT', 'Máy cửa', 'both', " + admin + ") RETURNING id");
        }

        LichPtViews.FaceCheckInOptions opt = lichPt.faceCheckInOptions(b.id());
        assertThat(opt.devices()).extracting(LichPtViews.FaceDevice::name).containsExactly("Máy cửa");
        assertThat(opt.hasProfile()).isFalse();

        assertThat(lichPt.faceCheckInByDevice(b.id(), opt.since()).done()).as("khách chưa quét").isFalse();

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO face_device_events (tenant_id, device_id, branch_id, record_id, event_time, payload,"
                    + " status, person_kind, customer_id) VALUES (" + TENANT + ", " + may + ", " + b1 + ", 'it997-1', now(),"
                    + " '{}'::jsonb, 'processed', 'customer', " + khach + ")");
        }
        LichPtViews.FaceDeviceWait xong = lichPt.faceCheckInByDevice(b.id(), opt.since());
        assertThat(xong.done()).isTrue();
        assertThat(xong.booking().trangThai()).isEqualTo("checked_in");
        assertThat(so("SELECT count(*) FROM booking_events WHERE booking_id = " + b.id()
                + " AND to_status = 'checked_in' AND reason = 'Check-in bằng Face ID (máy Máy cửa)'")).isEqualTo(1);
    }

    @Test
    @DisplayName("Gói bảo lưu: hiện nhưng không đặt được, đặt thẳng bị chặn 409")
    void goiBaoLuuKhongDatDuoc() throws Exception {
        long[] baoLuu = goi("PT bảo lưu", "frozen", "now() + interval '100 day'", 8);
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));

        var ds = lichPt.goiPt(String.valueOf(b1), "0900" + khach, null, false);
        assertThat(ds).singleElement().satisfies(g -> assertThat(g.datDuoc()).isFalse());
        String batDau = LocalDate.now(VN).plusDays(1).atTime(10, 0).atZone(VN).toOffsetDateTime().toString();
        assertThatThrownBy(() -> lichPt.datLich(new LichPtViews.DatLich(String.valueOf(baoLuu[3]),
                String.valueOf(baoLuu[2]), String.valueOf(hlv), batDau, 60, String.valueOf(b1), null, "goi")))
                .isInstanceOf(ProblemException.class).hasMessageContaining("bảo lưu");
    }

    @Test
    @DisplayName("S-12: minimum length and break between sessions apply; a partial update keeps the other values")
    void clubBookingRules() throws Exception {
        long[] pkg = goi("PT 10 buổi", "active", "now() + interval '30 day'", 10);
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        lichPt.datCauHinh(new LichPtViews.DatCauHinh(String.valueOf(b1), true, 30, 15, null, false, null,
                30, 3, 60, 30, false));
        var rules = lichPt.datCauHinh(new LichPtViews.DatCauHinh(String.valueOf(b1), true, 30, 15, null, false, null,
                null, null, null, null, null));
        assertThat(rules.maxAdvanceDays()).isEqualTo(30);
        assertThat(rules.maxDailySessions()).isEqualTo(3);
        assertThat(rules.minSessionMinutes()).isEqualTo(60);
        assertThat(rules.sessionGapMinutes()).isEqualTo(30);
        assertThat(rules.allowOtherCoach()).isFalse();

        LocalDate day = LocalDate.now(VN).plusDays(1);
        assertThatThrownBy(() -> lichPt.datLich(request(pkg, day, 9, 0, 45)))
                .isInstanceOf(ProblemException.class).hasMessageContaining("quá ngắn");
        lichPt.datLich(request(pkg, day, 9, 0, 60));
        assertThatThrownBy(() -> lichPt.datLich(request(pkg, day, 10, 15, 60)))
                .isInstanceOf(ProblemException.class).hasMessageContaining("giữa hai buổi");
        assertThat(lichPt.datLich(request(pkg, day, 10, 30, 60))).isNotNull();
    }

    private LichPtViews.DatLich request(long[] pkg, LocalDate day, int hour, int minute, int length) {
        return new LichPtViews.DatLich(String.valueOf(pkg[3]), String.valueOf(pkg[2]), String.valueOf(hlv),
                day.atTime(hour, minute).atZone(VN).toOffsetDateTime().toString(), length, String.valueOf(b1),
                null, "goi");
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private static int khaDung(List<LichPtViews.GoiPt> ds, long entitlementId) {
        return ds.stream().filter(g -> g.entitlementId().equals(String.valueOf(entitlementId)))
                .findFirst().orElseThrow().khaDung();
    }

    /** @return {orderId, membershipId, participantId, entitlementId} */
    private long[] goi(String ten, String trangThai, String hetHan, int soBuoi) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            String so = "IT997-" + (++soDon);
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", '" + so + "', " + b1 + ", " + khach
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", '" + ten + "', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", '" + so + "', " + dong + ", '" + trangThai + "', now() - interval '10 day',"
                    + " now() - interval '10 day', " + hetHan + ", 1, 1, 0, false, false) RETURNING id");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + khach
                    + ", false, now() - interval '10 day', now(), now()) RETURNING id");
            long quyen = mot(st, "INSERT INTO membership_entitlements (tenant_id, membership_id, participant_id,"
                    + " service_type_id, usage_kind, is_unlimited, initial_units_snapshot) VALUES (" + TENANT + ", "
                    + goi + ", " + ghe + ", " + dichVu + ", 'pt', false, " + soBuoi + ") RETURNING id");
            st.executeUpdate("INSERT INTO usage_ledger (tenant_id, entitlement_id, entry_type, delta_units,"
                    + " created_by, idempotency_key) VALUES (" + TENANT + ", " + quyen + ", 'grant', " + soBuoi
                    + ", " + admin + ", 'grant-" + quyen + "')");
            return new long[]{don, goi, ghe, quyen};
        }
    }

    private void lamNguoi(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private long so(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            try (ResultSet rs = st.executeQuery(s)) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM face_device_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM face_devices WHERE tenant_id = " + TENANT,
                    "DELETE FROM booking_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM pt_booking_policies WHERE tenant_id = " + TENANT,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + TENANT,
                    "DELETE FROM bookings WHERE tenant_id = " + TENANT,
                    "DELETE FROM session_staff WHERE tenant_id = " + TENANT,
                    "DELETE FROM sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_entitlements WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT)) {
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

    private static long mot(Statement st, String s) throws SQLException {
        try (ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }
}
