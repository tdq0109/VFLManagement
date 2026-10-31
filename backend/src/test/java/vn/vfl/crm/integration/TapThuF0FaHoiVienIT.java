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
 * 31/10/2026 — tập thử PT F0 / FA cho hội viên ở Lịch PT: 1 F0 + 1 FA mỗi chu kỳ 3 tháng, tự mở lead "Bán thêm"
 * nhu cầu PT, thao tác buổi thử ngay ở Lịch PT (huỷ thì trả suất), danh sách cảnh báo chưa dùng.
 */
@RequiresTestDatabase
@DisplayName("Tập thử F0 / FA cho hội viên (31/10)")
class TapThuF0FaHoiVienIT {

    private static final long TENANT = 994L;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired private TenantFixtures tenants;
    @Autowired private LichPtService lichPt;

    private CustomerScopeFixtures world;
    private long admin;
    private long b1;
    private long hoiVien;
    private long khachLa;
    private long hlv;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t994");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        admin = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        b1 = world.branch1(TENANT);
        hoiVien = world.customerAtB1(TENANT);
        khachLa = world.customerAtB2(TENANT);
        hlv = world.employeeId(TENANT, CustomerScopeFixtures.ROLE_COACH);
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("INSERT INTO service_types (tenant_id, code, name, is_active, created_at, updated_at)"
                    + " VALUES (" + TENANT + ", 'PT', 'Personal Training', true, now(), now())");
            st.executeUpdate("INSERT INTO lead_sources (tenant_id, code, name) VALUES (" + TENANT + ", 'TU_KIEM', 'Tự kiếm')");
            st.executeUpdate("INSERT INTO job_roles (tenant_id, code, name) VALUES (" + TENANT + ", 'PT', 'PT') ON CONFLICT DO NOTHING");
            st.executeUpdate("INSERT INTO employee_job_roles (tenant_id, employee_id, job_role_id, branch_id, valid_from)"
                    + " SELECT " + TENANT + ", " + hlv + ", id, " + b1 + ", current_date - 30 FROM job_roles"
                    + " WHERE tenant_id = " + TENANT + " AND code = 'PT'");
            // Hội viên: gói MBS đang hiệu lực, thành hội viên 10 ngày trước (chu kỳ 1).
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'MBS-994', 'MBS 12 tháng', 'membership', 'MBS') RETURNING id");
            long pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '400 day', 1000000, 0, 12, 0) RETURNING id");
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status, currency,"
                    + " created_by) VALUES (" + TENANT + ", 'IT994-1', " + b1 + ", " + hoiVien
                    + ", 'contract', 'confirmed', 'VND', " + admin + ") RETURNING id");
            long dong = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'MBS', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status, activated_at,"
                    + " valid_from, valid_until, max_participants_snapshot, activation_payment_ratio_snapshot,"
                    + " cancel_cutoff_minutes_snapshot, deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES ("
                    + TENANT + ", 'IT994-1', " + dong + ", 'active', now() - interval '10 day',"
                    + " now() - interval '10 day', now() + interval '300 day', 1, 1, 0, false, false) RETURNING id");
            st.executeUpdate("INSERT INTO membership_participants (tenant_id, membership_id, customer_id, is_bearer,"
                    + " valid_from, created_at, updated_at) VALUES (" + TENANT + ", " + goi + ", " + hoiVien
                    + ", false, now() - interval '10 day', now(), now())");
            st.executeUpdate("INSERT INTO members (tenant_id, customer_id, member_code, home_branch_id, joined_at)"
                    + " VALUES (" + TENANT + ", " + hoiVien + ", 'MEM-IT994', " + b1 + ", now() - interval '10 day')");
        }
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    @DisplayName("Hội viên: F0 rồi FA mỗi chu kỳ 3 tháng, tự mở lead PT, huỷ thì trả suất, cảnh báo chưa dùng")
    void hoiVienF0Fa() throws Exception {
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        LocalDate mai = LocalDate.now(VN).plusDays(1);

        // Cảnh báo: hội viên chưa dùng F0 / FA chu kỳ 1.
        var canhBao = lichPt.hoiVienTapThu(String.valueOf(b1), null, true);
        assertThat(canhBao).extracting(LichPtViews.HoiVienTapThu::khachId).contains(String.valueOf(hoiVien));
        var hv = canhBao.stream().filter(h -> h.khachId().equals(String.valueOf(hoiVien))).findFirst().orElseThrow();
        assertThat(hv.chuKy()).isEqualTo(1);
        assertThat(hv.datDuoc()).isEqualTo("f0");

        // FA trước F0 → chặn.
        assertThatThrownBy(() -> datThu("fa", mai.plusDays(1), 9))
                .isInstanceOf(ProblemException.class).hasMessageContaining("F0 trước");

        var f0 = datThu("f0", mai, 9);
        assertThat(f0.laTapThu()).isTrue();
        assertThat(f0.loaiBuoi()).isEqualTo("f0");
        assertThat(f0.doiTuongThu()).isEqualTo("hoi-vien");
        assertThat(f0.leadId()).isNotNull();
        assertThat(f0.thaoTac()).contains("huy");
        // Lead "Bán thêm" nhu cầu PT, đã tới Trải nghiệm.
        assertThat(chuoi("SELECT l.opportunity_type || '/' || l.stage || '/' || st.code FROM leads l"
                + " JOIN service_types st ON st.id = l.interested_service_id WHERE l.id = " + f0.leadId()))
                .isEqualTo("upsell/trial/PT");

        // F0 thứ hai cùng chu kỳ → chặn.
        assertThatThrownBy(() -> datThu("f0", mai.plusDays(2), 9))
                .isInstanceOf(ProblemException.class).hasMessageContaining("đã có buổi F0");

        var fa = datThu("fa", mai.plusDays(1), 10);
        assertThat(fa.loaiBuoi()).isEqualTo("fa");
        assertThat(fa.leadId()).isEqualTo(f0.leadId());
        assertThatThrownBy(() -> datThu("fa", mai.plusDays(3), 10))
                .isInstanceOf(ProblemException.class).hasMessageContaining("đã có buổi FA");
        assertThat(lichPt.hoiVienTapThu(String.valueOf(b1), null, true))
                .extracting(LichPtViews.HoiVienTapThu::khachId).doesNotContain(String.valueOf(hoiVien));

        // Huỷ F0 ở Lịch PT → trả suất F0, đặt lại được.
        var huy = lichPt.huy(f0.id(), new LichPtViews.GhiChu("Khách bận"));
        assertThat(huy.trangThai()).isEqualTo("cancelled");
        assertThat(lichPt.hoiVienTapThu(String.valueOf(b1), null, true).stream()
                .filter(h -> h.khachId().equals(String.valueOf(hoiVien))).findFirst().orElseThrow().datDuoc())
                .isEqualTo("f0");
        assertThat(datThu("f0", mai, 14).loaiBuoi()).isEqualTo("f0");
        // Không mở lead PT thứ hai: mọi buổi thử gắn cùng một lead.
        assertThat(so("SELECT count(DISTINCT lead_id) FROM bookings WHERE tenant_id = " + TENANT
                + " AND customer_id = " + hoiVien + " AND is_trial")).isEqualTo(1);
        assertThat(so("SELECT count(*) FROM leads l JOIN service_types st ON st.id = l.interested_service_id"
                + " WHERE l.tenant_id = " + TENANT + " AND l.customer_id = " + hoiVien + " AND st.code = 'PT'"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Khách không có gói hiệu lực và không chọn lead → chặn NOT_ACTIVE_MEMBER")
    void khongPhaiHoiVien() {
        lamNguoi(world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN));
        LocalDate mai = LocalDate.now(VN).plusDays(1);
        assertThatThrownBy(() -> lichPt.datTapThu(new LichPtViews.DatTapThu(String.valueOf(khachLa), null, "f0",
                String.valueOf(hlv), mai.atTime(9, 0).atZone(VN).toOffsetDateTime().toString(), 60,
                String.valueOf(b1), null)))
                .isInstanceOf(ProblemException.class).hasMessageContaining("không có gói hội viên");
    }

    // ═══════════════════════════════ Dựng dữ liệu ═══════════════════════════════

    private LichPtViews.BuoiPt datThu(String loai, LocalDate ngay, int gio) {
        return lichPt.datTapThu(new LichPtViews.DatTapThu(String.valueOf(hoiVien), null, loai, String.valueOf(hlv),
                ngay.atTime(gio, 0).atZone(VN).toOffsetDateTime().toString(), 60, String.valueOf(b1), null));
    }

    private void lamNguoi(TenantUserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private String chuoi(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private long so(String s) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(s)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String s : List.of(
                    "DELETE FROM booking_events WHERE tenant_id = " + TENANT,
                    "DELETE FROM usage_ledger WHERE tenant_id = " + TENANT,
                    "DELETE FROM bookings WHERE tenant_id = " + TENANT,
                    "DELETE FROM session_staff WHERE tenant_id = " + TENANT,
                    "DELETE FROM sessions WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_activities WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_owner_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM leads WHERE tenant_id = " + TENANT,
                    "UPDATE customers SET source_id = NULL, source_detail_id = NULL WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_sources WHERE tenant_id = " + TENANT,
                    "DELETE FROM employee_job_roles WHERE tenant_id = " + TENANT,
                    "DELETE FROM job_roles WHERE tenant_id = " + TENANT)) {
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
