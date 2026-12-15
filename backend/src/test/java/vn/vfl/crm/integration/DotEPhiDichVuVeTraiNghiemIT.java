package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.lead.LeadCommands;
import vn.vfl.crm.dto.sales.DonPhiDichVuDtos;
import vn.vfl.crm.dto.sanpham.SanPhamCommands;
import vn.vfl.crm.dto.sanpham.SanPhamViews;
import vn.vfl.crm.dto.trial.VeTraiNghiemDtos;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.catalog.sanpham.SanPhamCommandService;
import vn.vfl.crm.service.catalog.sanpham.SanPhamQueryService;
import vn.vfl.crm.service.crm.lead.LeadCommandService;
import vn.vfl.crm.service.sales.DonPhiDichVuService;
import vn.vfl.crm.service.trial.TrialPassService;
import vn.vfl.crm.support.CustomerScopeFixtures;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Đợt E — việc 23 (ORD-06, PRD-02) và việc 24 (CRM-08, CHK-05), chạy trên schema thật (V36).
 *
 * <p>Tiêu chí xong của kế hoạch: "Bán được phí dịch vụ không cần hợp đồng" và "Cấp được vé 0đ và
 * vé có phí; vượt số lần cho phép thì bị chặn".
 */
@RequiresTestDatabase
@DisplayName("Đợt E: phí dịch vụ, phiên bản giá, vé trải nghiệm")
class DotEPhiDichVuVeTraiNghiemIT {

    private static final long TENANT = 943L;
    private static final Set<String> QUYEN = Set.of("LEAD_CREATE", "LEAD_VIEW", "TRIAL_CREATE",
            "PRODUCT_MANAGE", "PRODUCT_VIEW", "ORDER_CREATE", "PAYMENT_CONFIRM", "ACCESS_CHECKIN");

    @Autowired private TenantFixtures tenants;
    @Autowired private SanPhamCommandService sanPham;
    @Autowired private SanPhamQueryService sanPhamQuery;
    @Autowired private LeadCommandService leads;
    @Autowired private vn.vfl.crm.service.crm.lead.ParqService parq;
    @Autowired private TrialPassService ves;
    @Autowired private vn.vfl.crm.service.trial.TrialPassJobService jobVe;
    @Autowired private DonPhiDichVuService donPhi;

    private CustomerScopeFixtures world;
    private long sourceId;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        world.removeWorld(TENANT);
        world.seedWorld(TENANT, "t943");
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String code : QUYEN) {
                st.executeUpdate("INSERT INTO permissions (code, description, created_at, updated_at)"
                        + " VALUES ('" + code + "', '" + code + "', now(), now()) ON CONFLICT (code) DO NOTHING");
                st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id)"
                        + " SELECT " + TENANT + ", " + world.roleId(TENANT, CustomerScopeFixtures.ROLE_LEADER)
                        + ", id FROM permissions WHERE code = '" + code + "'"
                        + " ON CONFLICT (tenant_id, role_id, permission_id) DO NOTHING");
            }
            try (ResultSet rs = st.executeQuery("INSERT INTO lead_sources (tenant_id, code, name) VALUES ("
                    + TENANT + ", 'WALKIN', 'Vãng lai') RETURNING id")) {
                rs.next();
                sourceId = rs.getLong(1);
            }
        }
        TenantUserPrincipal p = world.principalWithAuthorities(TENANT, CustomerScopeFixtures.ROLE_LEADER,
                QUYEN, world.branch1(TENANT));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : List.of(
                    "DELETE FROM trial_pass_uses WHERE tenant_id = " + TENANT,
                    "DELETE FROM trial_passes WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_tasks WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_activities WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_owner_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT,
                    "DELETE FROM club_visits WHERE tenant_id = " + TENANT,
                    "DELETE FROM receipts WHERE tenant_id = " + TENANT,
                    "DELETE FROM payment_allocations WHERE tenant_id = " + TENANT,
                    "DELETE FROM payments WHERE tenant_id = " + TENANT,
                    "DELETE FROM order_items WHERE tenant_id = " + TENANT,
                    "UPDATE leads SET won_order_id = NULL, won_payment_id = NULL WHERE tenant_id = " + TENANT,
                    "DELETE FROM orders WHERE tenant_id = " + TENANT,
                    "DELETE FROM customer_parq_forms WHERE tenant_id = " + TENANT,
                    "DELETE FROM leads WHERE tenant_id = " + TENANT,
                    "UPDATE customers SET source_id = NULL, source_detail_id = NULL WHERE tenant_id = " + TENANT,
                    "DELETE FROM lead_sources WHERE tenant_id = " + TENANT,
                    // Sản phẩm MBS / PT sinh quyền lợi và dịch vụ GYM / CLASS / PT.
                    "DELETE FROM plan_benefits WHERE tenant_id = " + TENANT,
                    "DELETE FROM plan_branch_access WHERE tenant_id = " + TENANT,
                    "DELETE FROM product_versions WHERE tenant_id = " + TENANT,
                    "DELETE FROM products WHERE tenant_id = " + TENANT,
                    "DELETE FROM service_types WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(sql);
                } catch (java.sql.SQLException ignored) {
                    // Cột / bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    @Test
    @DisplayName("vé 0đ cấp được và vào cửa trừ buổi; cấp lần 2 cùng loại bị chặn; quét lại trong 30 phút bị chặn")
    void veMienPhi() {
        var lead = leads.create(taoLead("Khách Thử Gym", "0913943001")).lead();
        signParq(lead.id());
        String gym = sanPham.create(ve("Vé gym 2 buổi", 0L, "mbs", "theo-buoi", 2, null, null)).id();

        leads.capVeTraiNghiem(lead.id(), new LeadCommands.CapVeTraiNghiem(gym, clb()));
        List<VeTraiNghiemDtos.Ve> ds = leads.veTraiNghiem(lead.id());
        assertThat(ds).hasSize(1);
        VeTraiNghiemDtos.Ve v = ds.get(0);
        assertThat(v.trangThai()).isEqualTo("con-hieu-luc");
        assertThat(v.gia()).isZero();
        assertThat(v.conLai()).isEqualTo(2);
        assertThat(v.hanDen()).as("vé theo buổi có hạn dùng mặc định 30 ngày").isNotNull();

        assertThatThrownBy(() -> leads.capVeTraiNghiem(lead.id(), new LeadCommands.CapVeTraiNghiem(gym, clb())))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("TRIAL_NOT_ELIGIBLE"));

        var vao = ves.vaoCua(Long.parseLong(v.id()), world.branch1(TENANT));
        assertThat(vao.truBuoi()).isEqualTo(1);
        assertThat(vao.ve().conLai()).isEqualTo(1);
        assertThat(vao.ve().lichSu()).hasSize(1);

        assertThatThrownBy(() -> ves.vaoCua(Long.parseLong(v.id()), world.branch1(TENANT)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("DUPLICATE_CHECKIN"));

        assertThatThrownBy(() -> ves.vaoCua(Long.parseLong(v.id()), world.branch2(TENANT)))
                .as("loại vé không giới hạn CLB → chỉ CLB cấp")
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("WRONG_CLUB"));
    }

    @Test
    @DisplayName("vé có phí: chờ thu tiền, chưa dùng được; thu đủ thì Còn hiệu lực")
    void veCoPhi() {
        var lead = leads.create(taoLead("Khách Thử PT", "0913943002")).lead();
        signParq(lead.id());
        String pt = sanPham.create(ve("Vé PT 7 ngày", 150_000L, "pt", "theo-ngay", null, 7, "lan-dau")).id();

        leads.capVeTraiNghiem(lead.id(), new LeadCommands.CapVeTraiNghiem(pt, clb()));
        VeTraiNghiemDtos.Ve v = leads.veTraiNghiem(lead.id()).get(0);
        assertThat(v.trangThai()).isEqualTo("cho-thu-tien");
        assertThat(v.conPhaiThu()).isEqualTo(150_000L);
        assertThat(v.donId()).isNotNull();

        // PAY-15 (đợt B): tiền mặt phải vào ca thu ngân đang mở — CLB chưa mở ca thì bị chặn.
        assertThatThrownBy(() -> ves.thuTien(Long.parseLong(v.id()), "cash", null, "it-943-ve-cash-" + v.id()))
                .isInstanceOf(ProblemException.class).hasMessageContaining("ca thu ngân");
        VeTraiNghiemDtos.Ve sau = ves.thuTien(Long.parseLong(v.id()), "bank_transfer", "FT-VE", "it-943-ve-" + v.id());
        assertThat(sau.trangThai()).isEqualTo("con-hieu-luc");
        assertThat(sau.conPhaiThu()).isZero();
        assertThat(sau.hanDen()).as("vé tính từ lần dùng đầu: hạn kích hoạt 30 ngày").isNotNull();

        assertThatThrownBy(() -> ves.vaoCua(Long.parseLong(v.id()), world.branch1(TENANT)))
                .as("vé PT dùng cho buổi thử có lịch, không quét cửa")
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("TRIAL_WRONG_SERVICE"));
    }

    @Test
    @DisplayName("phí dịch vụ: không cần hợp đồng, lập đơn phí và thu đủ; không đưa được vào hợp đồng")
    void phiDichVu() throws Exception {
        assertThatThrownBy(() -> sanPham.create(phi("Phí lỗi", 500_000L, true)))
                .isInstanceOf(ProblemException.class);
        var sp = sanPham.create(phi("Phí tạm khóa", 500_000L, null));
        assertThat(sp.loai()).isEqualTo("phi-dich-vu");
        assertThat(sp.canHopDong()).isFalse();

        DonPhiDichVuDtos.DonPhi don = donPhi.tao(new DonPhiDichVuDtos.TaoDon(
                String.valueOf(world.customerAtB1(TENANT)), clb(), null, "Tạm khóa 14 ngày",
                List.of(new DonPhiDichVuDtos.DongInput(sp.id(), 1))));
        assertThat(don.trangThai()).isEqualTo("da-chot");
        assertThat(don.thanhToan()).isEqualTo("chua-thu");
        // QĐ1: giá niêm yết 500.000 chưa VAT, + VAT 8% = 540.000 khách trả.
        assertThat(don.tongTien()).isEqualTo(540_000L);

        var kq = donPhi.thuTien(don.id(), new DonPhiDichVuDtos.ThuTien("bank_transfer", null, "FT123", null),
                "it-943-phi-" + don.id());
        assertThat(kq.don().thanhToan()).isEqualTo("da-thu-du");
        assertThat(kq.don().conLai()).isZero();

        var lai = donPhi.thuTien(don.id(), new DonPhiDichVuDtos.ThuTien("bank_transfer", null, "FT123", null),
                "it-943-phi-" + don.id());
        assertThat(lai.idempotentReplay()).as("bấm lại cùng Idempotency-Key không thu hai lần").isTrue();
        assertThat(lai.don().phieuThu()).hasSize(1);

        // Đợt 8b — danh sách đơn phí phân trang (mới nhất trước).
        var ds = donPhi.danhSach(null, clb(), 1, 1);
        assertThat(ds.items()).extracting(DonPhiDichVuDtos.DonPhi::id).containsExactly(don.id());
        assertThat(ds.totalPages()).isEqualTo((int) ds.total());

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM contracts WHERE tenant_id = " + TENANT)) {
            rs.next();
            assertThat(rs.getInt(1)).as("không sinh hợp đồng").isZero();
        }
    }

    @Test
    @DisplayName("phiên bản giá: lên lịch giá mới thành Nháp, giá đang bán giữ nguyên; xoá Nháp được")
    void phienBanNhap() {
        var sp = sanPham.create(phi("Phí chuyển nhượng", 1_000_000L, null));
        String mai = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1).toString();
        var sua = sanPham.update(sp.id(), new SanPhamCommands.SanPhamInput("Phí chuyển nhượng", "phi-dich-vu",
                null, 1_200_000L, 0.08, null, null, null, null, null, null, null, List.of(),
                null, mai, null, null, null, null, null, null, null, null, null, null));
        assertThat(sua.giaNiemYet()).as("giá đang bán chưa đổi").isEqualTo(1_000_000L);
        assertThat(sua.phienBanTrangThai()).isEqualTo("dang-hieu-luc");
        assertThat(sua.phienBanNhap()).isNotNull();
        assertThat(sua.phienBanNhap().giaNiemYet()).isEqualTo(1_200_000L);

        var lichSu = sanPhamQuery.lichSuPhienBan(sp.id());
        assertThat(lichSu).extracting(SanPhamViews.PhienBan::trangThai)
                .containsExactly("nhap", "dang-hieu-luc");

        var xoa = sanPham.xoaPhienBanNhap(sp.id(), sua.phienBanNhap().id());
        assertThat(xoa.phienBanNhap()).isNull();
        assertThat(sanPhamQuery.lichSuPhienBan(sp.id())).hasSize(1);
    }

    @Test
    @DisplayName("JOB-14: vé quá hạn chuyển Hết hạn, tạo một việc nhắc sale; chạy lại không nhắc lần hai")
    void job14() throws Exception {
        var lead = leads.create(taoLead("Khách Hết Hạn", "0913943003")).lead();
        signParq(lead.id());
        String gym = sanPham.create(ve("Vé gym 3 ngày", 0L, "mbs", "theo-ngay", null, 3, "ngay-cap")).id();
        leads.capVeTraiNghiem(lead.id(), new LeadCommands.CapVeTraiNghiem(gym, clb()));
        String veId = leads.veTraiNghiem(lead.id()).get(0).id();

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE trial_passes SET valid_to = now() - interval '1 minute' WHERE id = " + veId);
        }
        // Như luồng scheduler thật: KHÔNG có SecurityContext (TenantContextAspect phải để qua).
        var phien = SecurityContextHolder.getContext().getAuthentication();
        SecurityContextHolder.clearContext();
        try {
            assertThat(jobVe.dongVeHetHan(TENANT)).isEqualTo(1);
            assertThat(jobVe.nhacSale(TENANT)).isEqualTo(1);
            assertThat(jobVe.nhacSale(TENANT)).as("mỗi vé nhắc một lần").isZero();
        } finally {
            SecurityContextHolder.getContext().setAuthentication(phien);
        }
        assertThat(ves.chiTiet(Long.parseLong(veId)).trangThai()).isEqualTo("het-han");

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM lead_tasks WHERE tenant_id = " + TENANT
                     + " AND lead_id = " + lead.id() + " AND title LIKE 'Vé trải nghiệm%'")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(1);
        }
        assertThatThrownBy(() -> ves.vaoCua(Long.parseLong(veId), world.branch1(TENANT)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("TRIAL_EXPIRED"));
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("PAR-Q gate: no valid form blocks the trial step and later ones; signing unlocks; 12 months expires")
    void parqGate() throws Exception {
        var lead = leads.create(taoLead("Khách PAR-Q", "0913943004")).lead();
        var toConsulting = new LeadCommands.ChuyenGiaiDoan("consulting", null, null, null);
        String gym = sanPham.create(ve("Vé gym PAR-Q", 0L, "mbs", "theo-buoi", 2, null, null)).id();
        var issuePass = new LeadCommands.CapVeTraiNghiem(gym, clb());

        assertParqRequired(() -> leads.capVeTraiNghiem(lead.id(), issuePass));
        assertParqRequired(() -> leads.chuyenGiaiDoan(lead.id(), toConsulting));

        List<Boolean> oneYes = List.of(false, true, false, false, false, false, false);
        assertThatThrownBy(() -> parq.confirm(lead.id(),
                new vn.vfl.crm.dto.lead.ParqViews.Confirm(oneYes, true, false, SIGNATURE)))
                .as("a \"Có\" answer needs the customer's commitment")
                .isInstanceOf(ProblemException.class);
        var signed = parq.confirm(lead.id(), new vn.vfl.crm.dto.lead.ParqViews.Confirm(oneYes, true, true, SIGNATURE));
        assertThat(signed.parq().valid()).isTrue();
        assertThat(signed.parq().hasRisk()).isTrue();
        assertThat(parq.get(lead.id()).answers()).isEqualTo(oneYes);
        leads.capVeTraiNghiem(lead.id(), issuePass);

        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE customer_parq_forms SET confirmed_at = now() - interval '13 month'"
                    + " WHERE tenant_id = " + TENANT);
        }
        assertParqRequired(() -> leads.chuyenGiaiDoan(lead.id(), toConsulting));
    }

    private static final String SIGNATURE = "data:image/png;base64,iVBORw0KGgo=";

    private void signParq(String leadId) {
        parq.confirm(leadId, new vn.vfl.crm.dto.lead.ParqViews.Confirm(
                java.util.Collections.nCopies(7, false), true, false, SIGNATURE));
    }

    private static void assertParqRequired(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("PARQ_REQUIRED"));
    }

    private String clb() {
        return String.valueOf(world.branch1(TENANT));
    }

    @Test
    @DisplayName("Sản phẩm sinh quyền lợi đúng usage_kind: MBS gym + lớp → access + class; PT → pt (lỗi UI 23/10)")
    void quyenLoiDungLoai() throws Exception {
        String mbs = sanPham.create(new SanPhamCommands.SanPhamInput("Gym + lớp 3 tháng", "mbs", null, 3_000_000L, 0.08,
                "gym-class", null, 3, null, null, 1, null, List.of(), null, null,
                null, null, null, null, null, null, null, null, null, null)).id();
        String pt = sanPham.create(new SanPhamCommands.SanPhamInput("PT 8 buổi", "pt", null, 4_000_000L, 0.08,
                null, "pt-1-1", null, 90, 8, null, null, List.of(), null, null,
                null, null, null, null, null, null, null, null, null, null)).id();
        assertThat(loaiQuyenLoi(mbs)).isEqualTo("access,class");
        assertThat(loaiQuyenLoi(pt)).isEqualTo("pt");
        // Gói PT: hạn dùng = số buổi × 4 ngày, bỏ qua tháng / ngày nhập tay (8 buổi → 32 ngày).
        assertThat(thoiHan(pt)).isEqualTo("0/32");
    }

    @Test
    @DisplayName("Gói nhiều người có chính sách quota ngay khi tạo: Family → per_person, PT 1 kèm 2 → shared (lỗi thu tiền 02/11)")
    void goiNhieuNguoiCoQuota() throws Exception {
        String family = sanPham.create(new SanPhamCommands.SanPhamInput("Family 2 người 12 tháng", "mbs", null,
                9_000_000L, 0.08, "gym", null, 12, null, null, 2, null, List.of(), null, null,
                null, null, null, null, null, null, null, null, null, null)).id();
        String pt2 = sanPham.create(new SanPhamCommands.SanPhamInput("PT 1 kèm 2 - 12 buổi", "pt", null,
                6_000_000L, 0.08, null, "pt-1-2", null, null, 12, 2, null, List.of(), null, null,
                null, null, null, null, null, null, null, null, null, null)).id();
        String le = sanPham.create(new SanPhamCommands.SanPhamInput("Gym 1 người 1 tháng", "mbs", null,
                500_000L, 0.08, "gym", null, 1, null, null, 1, null, List.of(), null, null,
                null, null, null, null, null, null, null, null, null, null)).id();
        assertThat(quota(family)).isEqualTo("per_person");
        assertThat(quota(pt2)).isEqualTo("shared");
        assertThat(quota(le)).as("gói một người không cần chính sách quota").isNull();
    }

    private String quota(String productId) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT quota_policy FROM product_versions WHERE product_id = " + productId)) {
            rs.next();
            return rs.getString(1);
        }
    }

    @Test
    @DisplayName("Gói PT không có số buổi → báo lỗi ở ô số buổi (hạn dùng tính theo buổi)")
    void goiPtBatBuocSoBuoi() {
        assertThatThrownBy(() -> sanPham.create(new SanPhamCommands.SanPhamInput("PT thiếu buổi", "pt", null,
                4_000_000L, 0.08, null, "pt-1-1", 3, null, null, null, null, List.of(), null, null,
                null, null, null, null, null, null, null, null, null, null)))
                .isInstanceOf(ProblemException.class);
    }

    @Test
    @DisplayName("CRM-04 / BR-40: liên hệ không nghe máy mà không hẹn lại → NEXT_ACTION_REQUIRED; có hẹn lại thì lưu (TC-04-22)")
    void lienHeCanViecTiepTheo() {
        var lead = leads.create(taoLead("Khách Gọi Lại", "0913943099")).lead();
        assertThatThrownBy(() -> leads.ghiHoatDong(lead.id(),
                new LeadCommands.HoatDong("call", "no_answer", "Gọi không nghe", null)))
                .isInstanceOf(ProblemException.class)
                .satisfies(e -> assertThat(((ProblemException) e).getCode()).isEqualTo("NEXT_ACTION_REQUIRED"));

        String mai = java.time.OffsetDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1).toString();
        assertThat(leads.ghiHoatDong(lead.id(), new LeadCommands.HoatDong("call", "no_answer", "Gọi không nghe", mai)))
                .isNotNull();
        // Ghi chú nội bộ và "Sai số" không đòi việc tiếp theo.
        assertThat(leads.ghiHoatDong(lead.id(), new LeadCommands.HoatDong("note", null, "Ghi chú", null))).isNotNull();
        assertThat(leads.ghiHoatDong(lead.id(), new LeadCommands.HoatDong("call", "wrong_number", "Sai số", null)))
                .isNotNull();
    }

    private String thoiHan(String productId) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT duration_months || '/' || duration_days"
                     + " FROM product_versions WHERE product_id = " + productId)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private String loaiQuyenLoi(String productId) throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT string_agg(pb.usage_kind, ',' ORDER BY pb.usage_kind)"
                     + " FROM plan_benefits pb JOIN product_versions v ON v.id = pb.product_version_id"
                     + " WHERE v.product_id = " + productId)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private LeadCommands.TaoLead taoLead(String ten, String sdt) {
        return new LeadCommands.TaoLead(ten, sdt, null, null, String.valueOf(sourceId), null, null, null,
                clb(), null, false, null, null, null);
    }

    private static SanPhamCommands.SanPhamInput ve(String ten, long gia, String dichVu, String cachTinh,
                                                   Integer soBuoi, Integer soNgay, String tinhTu) {
        return new SanPhamCommands.SanPhamInput(ten, "ve-trai-nghiem", null, gia, 0.0, null, null,
                null, null, null, null, null, List.of(), null, null,
                dichVu, cachTinh, soBuoi, soNgay, tinhTu, null, null, null, null, null);
    }

    private static SanPhamCommands.SanPhamInput phi(String ten, long gia, Boolean canHopDong) {
        return new SanPhamCommands.SanPhamInput(ten, "phi-dich-vu", null, gia, 0.08, null, null,
                null, null, null, null, null, List.of(), canHopDong, null,
                null, null, null, null, null, null, null, null, null, null);
    }
}
