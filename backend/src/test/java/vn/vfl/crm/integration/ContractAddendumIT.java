package vn.vfl.crm.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.ContractDocumentRepository;
import vn.vfl.crm.repository.MembershipChangeRequestRepository;
import vn.vfl.crm.service.sales.contract.phuluc.ContractAddendumService;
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
 * Phụ lục chuyển nhượng trên DB thật (V9 + V22): tạo theo yêu cầu, duyệt, ký, PDF lưu, hoàn tất,
 * và chặn áp dụng khi chưa ký.
 */
@RequiresTestDatabase
@DisplayName("Phụ lục hợp đồng: vòng đời theo yêu cầu thay đổi gói")
class ContractAddendumIT {

    private static final long TENANT = 913L;

    @Autowired private TenantFixtures tenants;
    @Autowired private ContractAddendumService addendumService;
    @Autowired private MembershipChangeRequestRepository changeRequestRepository;
    @Autowired private ContractDocumentRepository documentRepository;
    @Autowired private PlatformTransactionManager txManager;
    @PersistenceContext private EntityManager em;

    private CustomerScopeFixtures world;
    private long userId;
    private long contractId;
    private long requestId;
    private long nguoiNhanId;

    @BeforeEach
    void prepare() throws Exception {
        world = new CustomerScopeFixtures(tenants);
        tenants.enableAppRoleLogin();
        don();
        world.seedWorld(TENANT, "t913");
        world.grantAllPermissions(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        userId = world.userId(TENANT, CustomerScopeFixtures.ROLE_ADMIN);
        var p = world.principal(TENANT, CustomerScopeFixtures.ROLE_ADMIN, world.branch1(TENANT));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
        dungDuLieu();
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        don();
    }

    @Test
    void vongDoiPhuLucChuyenNhuong() throws Exception {
        // Gửi yêu cầu → phụ lục requested.
        tx(() -> addendumService.taoTuYeuCau(
                changeRequestRepository.findByTenantIdAndId(TENANT, requestId).orElseThrow(), userId));
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            assertThat(chuoi(st, "SELECT addendum_no || '|' || addendum_type || '|' || workflow_status || '|'"
                    + " || fee_amount || '|' || transferee_customer_id FROM contract_addenda WHERE tenant_id = " + TENANT))
                    .isEqualTo("HD-PL-913/PL01|transfer|requested|500000.00|" + nguoiNhanId);
        }
        long addendumId = addendumService.cuaYeuCau(requestId).orElseThrow().id() == null ? -1
                : Long.parseLong(addendumService.cuaYeuCau(requestId).orElseThrow().id());

        // Chưa ký thì không áp dụng được.
        assertThatThrownBy(() -> tx(() -> addendumService.yeuCauDaKy(TENANT, requestId)))
                .isInstanceOf(StateConflictException.class).hasMessageContaining("chưa được ký");
        // Chưa duyệt thì không ký được.
        assertThatThrownBy(() -> addendumService.ky(addendumId, null))
                .isInstanceOf(StateConflictException.class).hasMessageContaining("đã duyệt");

        // Duyệt yêu cầu → phụ lục approved.
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            st.executeUpdate("UPDATE membership_change_requests SET status = 'approved', decided_by = " + userId
                    + ", decided_at = now() WHERE id = " + requestId);
        }
        tx(() -> addendumService.theoYeuCau(
                changeRequestRepository.findByTenantIdAndId(TENANT, requestId).orElseThrow()));

        // Xem trước khi ký: có chữ chìm, KHÔNG lưu.
        var xemTruoc = addendumService.taiPdf(addendumId);
        assertThat(chu(xemTruoc.noiDung())).contains("BẢN XEM TRƯỚC");
        assertThat(documentRepository.findByTenantIdAndAddendumId(TENANT, addendumId)).isEmpty();

        // Ký giấy.
        var daKy = addendumService.ky(addendumId, null);
        assertThat(daKy.trangThai()).isEqualTo("signed");
        assertThat(daKy.cheDoKy()).isEqualTo("paper");

        // Xem lần đầu sau ký: tạo + lưu; lần sau mở lại đúng tệp.
        var lan1 = addendumService.taiPdf(addendumId);
        var lan2 = addendumService.taiPdf(addendumId);
        assertThat(lan2.sha256()).isEqualTo(lan1.sha256());
        String text = chu(lan1.noiDung());
        assertThat(text).contains("PHỤ LỤC CHUYỂN NHƯỢNG GÓI HỘI VIÊN").contains("Người Nhận Mới")
                .contains("HD-PL-913").contains("ĐÃ KÝ").doesNotContain("BẢN XEM TRƯỚC");
        assertThat(addendumService.cuaHopDong(contractId)).singleElement()
                .satisfies(pl -> assertThat(pl.coTep()).isTrue());
        // Tệp phụ lục không lẫn vào danh sách tệp của chính hợp đồng.
        assertThat(documentRepository.findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(TENANT, contractId))
                .isEmpty();

        // Đã ký → áp dụng được; áp dụng xong → completed.
        tx(() -> addendumService.yeuCauDaKy(TENANT, requestId));
        tx(() -> addendumService.hoanTat(TENANT, requestId, java.time.OffsetDateTime.now()));
        assertThat(addendumService.cuaYeuCau(requestId).orElseThrow().trangThai()).isEqualTo("completed");
    }

    // ═══════════════════════════════════════════════════════════════

    private void tx(Runnable r) {
        new TransactionTemplate(txManager).executeWithoutResult(st -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            r.run();
        });
    }

    private void dungDuLieu() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            nguCanh(st);
            long branch = world.branch1(TENANT);
            long nguoiMua = world.customerAtB1(TENANT);
            nguoiNhanId = mot(st, "INSERT INTO customers (tenant_id, full_name, phone) VALUES (" + TENANT
                    + ", 'Người Nhận Mới', '0916000001') RETURNING id");
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-PL', 'Gói PL 12 tháng', 'membership', 'MBS') RETURNING id");
            long pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days) VALUES (" + TENANT + ", " + sp
                    + ", 1, now() - interval '30 day', 1000000, 0, 12, 0) RETURNING id");
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status,"
                    + " currency, created_by) VALUES (" + TENANT + ", 'ORD-PL-913', " + branch + ", " + nguoiMua
                    + ", 'contract', 'confirmed', 'VND', " + userId + ") RETURNING id");
            long item = mot(st, "INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gói PL 12 tháng', 1, 1000000, 0, 0, 0, 1000000, 0, 1000000) RETURNING id");
            contractId = mot(st, "INSERT INTO contracts (tenant_id, contract_no, order_id, contract_type, status,"
                    + " workflow_status, signed_at, signature_mode, content_hash, completed_at) VALUES (" + TENANT
                    + ", 'HD-PL-913', " + don + ", 'new', 'signed', 'completed', now(), 'paper', '"
                    + "1".repeat(64) + "', now()) RETURNING id");
            long goi = mot(st, "INSERT INTO memberships (tenant_id, membership_no, order_item_id, status,"
                    + " activated_at, valid_from, valid_until, max_participants_snapshot,"
                    + " activation_payment_ratio_snapshot, cancel_cutoff_minutes_snapshot,"
                    + " deduct_late_cancel_snapshot, deduct_no_show_snapshot) VALUES (" + TENANT
                    + ", 'MEM-PL-913', " + item + ", 'active', now() - interval '10 day', now() - interval '10 day',"
                    + " now() + interval '355 day', 1, 1, 0, false, false) RETURNING id");
            long ghe = mot(st, "INSERT INTO membership_participants (tenant_id, membership_id, customer_id,"
                    + " is_bearer, valid_from) VALUES (" + TENANT + ", " + goi + ", " + nguoiMua
                    + ", false, now() - interval '10 day') RETURNING id");
            requestId = mot(st, "INSERT INTO membership_change_requests (tenant_id, membership_id, request_type,"
                    + " status, requested_by, requested_at, effective_at, expected_membership_updated_at, reason,"
                    + " new_customer_id, old_participant_id, transfer_fee_amount, transfer_fee_reason,"
                    + " idempotency_key) VALUES (" + TENANT + ", " + goi + ", 'transfer', 'requested', " + userId
                    + ", now(), now(), (SELECT updated_at FROM memberships WHERE id = " + goi
                    + "), 'Khách chuyển công tác', " + nguoiNhanId + ", " + ghe
                    + ", 500000, 'Phí chuyển nhượng', 'pl-913') RETURNING id");
        }
    }

    private void don() throws Exception {
        try (Connection c = tenants.adminConnection(); Statement st = c.createStatement()) {
            for (String sql : List.of(
                    "DELETE FROM contract_documents WHERE tenant_id = " + TENANT,
                    "DELETE FROM contract_addenda WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_change_requests WHERE tenant_id = " + TENANT,
                    "DELETE FROM membership_participants WHERE tenant_id = " + TENANT,
                    "DELETE FROM memberships WHERE tenant_id = " + TENANT,
                    "DELETE FROM contracts WHERE tenant_id = " + TENANT)) {
                try {
                    st.executeUpdate(sql);
                } catch (SQLException ignored) {
                    // Bảng không có ở schema này.
                }
            }
        }
        world.removeWorld(TENANT);
    }

    /** Trigger crm_guard_membership_request đòi người gửi / người duyệt khớp crm.user_id của phiên. */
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

    private static String chuoi(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static String chu(byte[] pdf) throws Exception {
        try (var d = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(d);
        }
    }
}
