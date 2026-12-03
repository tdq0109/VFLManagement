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
import vn.vfl.crm.entity.sales.ContractDocument;
import vn.vfl.crm.repository.ContractDocumentRepository;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.sales.contract.pdf.HopDongPdfService;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * PDF hợp đồng trên DB thật (V18): in, lưu, băm, in bù, và những gì DB phải chặn.
 *
 * <p>Gọi thẳng {@link HopDongPdfService} trong transaction như lệnh issue/sign làm, không qua
 * HTTP: phần quyền của lệnh đã có test riêng, còn ở đây câu hỏi là tệp có thật sự nằm trong DB,
 * mã băm có khớp tệp, và ràng buộc/RLS/GRANT của bảng mới có đúng không.
 */
@RequiresTestDatabase
@DisplayName("PDF hợp đồng: lưu, băm, in bù trên DB thật")
class ContractDocumentIT {

    private static final long TENANT = 906L;

    @Autowired private TenantFixtures fixtures;
    @Autowired private HopDongPdfService pdfService;
    @Autowired private vn.vfl.crm.service.sales.contract.ContractPaymentConfirmationService confirmation;
    @Autowired private ContractRepository contractRepository;
    @Autowired private ContractDocumentRepository documentRepository;
    @Autowired private PlatformTransactionManager txManager;
    @Autowired private vn.vfl.crm.service.hr.PiiCipher pii;
    @PersistenceContext private EntityManager em;

    private long userId;

    @BeforeEach
    void prepare() throws Exception {
        fixtures.enableAppRoleLogin();
        xoaDuLieu();
        fixtures.seedTenant(TENANT, "t906");
        userId = taoUser();
        TenantUserPrincipal p = new TenantUserPrincipal(
                userId, "pdf@t906.vn", null, true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "t906", "Tenant 906")),
                TENANT, "t906", Set.of("ADMIN"), Set.of(), Map.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    @AfterEach
    void cleanup() throws Exception {
        SecurityContextHolder.clearContext();
        xoaDuLieu();
    }

    @Test
    @DisplayName("TC-18: xác nhận đủ tiền mà khách chưa ký → Đã phát hành, có PDF phát hành, chưa ký, chưa kích hoạt")
    void xacNhanTienChiPhatHanh() throws Exception {
        long id = dungHopDong("HD-PDF-18", "awaiting_payment", false);
        // Vai trò ADMIN của tenant test được xác nhận tiền (PermissionEvaluator đọc quyền của vai trò từ DB).
        try (Connection cn = fixtures.adminConnection(); Statement st = cn.createStatement()) {
            st.executeUpdate("INSERT INTO app_roles (tenant_id, code, name, created_at, updated_at) SELECT " + TENANT
                    + ", 'ADMIN', 'Admin', now(), now() WHERE NOT EXISTS (SELECT 1 FROM app_roles WHERE tenant_id = "
                    + TENANT + " AND code = 'ADMIN')");
            st.executeUpdate("INSERT INTO app_role_permissions (tenant_id, role_id, permission_id) SELECT " + TENANT
                    + ", r.id, p.id FROM app_roles r, permissions p WHERE r.tenant_id = " + TENANT
                    + " AND r.code = 'ADMIN' AND p.code = 'PAYMENT_CONFIRM' ON CONFLICT DO NOTHING");
        }

        var kq = txTra(() -> confirmation.xacNhanDaThanhToan(id, "tc18-" + id));

        assertThat(kq.outcome()).isEqualTo(
                vn.vfl.crm.service.sales.contract.ContractPaymentConfirmationService.KetCuc.AWAITING_SIGNATURE);
        assertThat(kq.workflowStatus()).isEqualTo("issued");
        var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
        assertThat(c.getIssuedAt()).isNotNull();
        assertThat(c.getSignedAt()).as("không ký thay khách").isNull();
        assertThat(c.getSignatureMode()).isNull();
        ContractDocument phatHanh = tai(id, ContractDocument.ISSUED);
        assertThat(c.getContentHash()).isEqualTo(phatHanh.getSha256());

        // Bấm lại: không in bản phát hành thứ hai, vẫn chờ ký.
        var lai = txTra(() -> confirmation.xacNhanDaThanhToan(id, "tc18-" + id));
        assertThat(lai.workflowStatus()).isEqualTo("issued");
        assertThat(documentRepository.findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(TENANT, id)).hasSize(1);
    }

    private <T> T txTra(java.util.function.Supplier<T> s) {
        return new TransactionTemplate(txManager).execute(st -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            return s.get();
        });
    }

    @Test
    @DisplayName("phát hành rồi ký: hai tệp, content_hash = SHA-256 bản phát hành, bản ký in từ snapshot")
    void phatHanhRoiKy() throws Exception {
        long id = dungHopDong("HD-PDF-1", "awaiting_payment", false);

        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            c.setIssuedAt(OffsetDateTime.now());
            pdfService.phatHanh(c, userId);
            c.setWorkflowStatus("issued");
            contractRepository.save(c);
        });

        ContractDocument phatHanh = tai(id, ContractDocument.ISSUED);
        assertThat(phatHanh.getSha256()).isEqualTo(sha256(phatHanh.getContent()));
        assertThat(phatHanh.isReprinted()).isFalse();
        assertThat(chu(phatHanh.getContent())).contains("HD-PDF-1").contains("Khách PDF Ấn Độ")
                .contains("Gói PDF 12 tháng").contains("Mười hai triệu chín trăm sáu mươi nghìn đồng");

        var sauPhatHanh = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
        assertThat(sauPhatHanh.getContentHash()).isEqualTo(phatHanh.getSha256());
        assertThat(sauPhatHanh.getDocumentUrl()).endsWith("/document?loai=phat-hanh");
        assertThat(sauPhatHanh.getTermsSnapshot()).isEqualTo(phatHanh.getTermsSnapshot());

        /* Đổi tên khách SAU phát hành: bản ký phải giữ tên cũ — nó in từ snapshot. */
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE customers SET full_name = 'Tên Đã Đổi' WHERE tenant_id = " + TENANT);
        }

        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            c.setSignedAt(OffsetDateTime.now());
            c.setSignatureMode("on_screen");
            c.setSignatureRef(anhChuKy());
            pdfService.kyXong(c, userId);
            c.setWorkflowStatus("signed");
            c.setStatus("signed");
            contractRepository.save(c);
            // ck_contracts_signed_evidence được kiểm ở đây, không phải lúc commit xa xôi.
            em.flush();
        });

        ContractDocument daKy = tai(id, ContractDocument.SIGNED);
        String text = chu(daKy.getContent());
        assertThat(text).contains("Khách PDF Ấn Độ").doesNotContain("Tên Đã Đổi")
                .contains(phatHanh.getSha256()).contains("Bên B ký trên màn hình");
        assertThat(daKy.getTermsSnapshot()).isEqualTo(phatHanh.getTermsSnapshot());
        assertThat(daKy.isReprinted()).isFalse();
        assertThat(contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow().getContentHash())
                .as("ký không được thay mã băm của bản đã phát hành")
                .isEqualTo(phatHanh.getSha256());

        // Gọi lại không sinh bản thứ hai.
        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            pdfService.kyXong(c, userId);
        });
        assertThat(documentRepository.findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(TENANT, id)).hasSize(2);
    }

    @Test
    @DisplayName("hợp đồng ĐÃ phát hành trước khi có PDF: bấm xem tạo hai bản cờ in bù, KHÔNG thay content_hash cũ")
    void inBuHopDongCu() throws Exception {
        long id = dungHopDong("HD-PDF-2", "completed", true);
        // Đã đi qua bước phát hành — trước khi có PDF — nên tệp tạo bây giờ là in bù.
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE contracts SET issued_at = now() - interval '1 day' WHERE id = " + id);
        }

        int[] soBan = new int[1];
        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            soBan[0] = pdfService.taoConThieu(c, userId);
            contractRepository.save(c);
        });
        assertThat(soBan[0]).isEqualTo(2);

        ContractDocument phatHanh = tai(id, ContractDocument.ISSUED);
        ContractDocument daKy = tai(id, ContractDocument.SIGNED);
        assertThat(phatHanh.isReprinted()).isTrue();
        assertThat(daKy.isReprinted()).isTrue();
        assertThat(chu(phatHanh.getContent())).contains("BẢN IN BÙ");
        assertThat(chu(daKy.getContent())).contains("BẢN IN BÙ").contains("Bên B ký trên bản giấy");
        assertThat(contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow().getContentHash())
                .as("mã băm đã được ký là bằng chứng; in bù không được viết lại nó")
                .isEqualTo("1".repeat(64));

        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            soBan[0] = pdfService.taoConThieu(c, userId);
        });
        assertThat(soBan[0]).as("gọi lại in bù").isZero();
    }

    @Test
    @DisplayName("ký một bước (chưa từng phát hành): bấm xem tạo bản BÌNH THƯỜNG, không nhãn in bù")
    void kyMotBuocTaoKhiXem() throws Exception {
        long id = dungHopDong("HD-PDF-4", "completed", true);

        int[] soBan = new int[1];
        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            soBan[0] = pdfService.taoConThieu(c, userId);
            contractRepository.save(c);
        });
        assertThat(soBan[0]).isEqualTo(2);

        ContractDocument phatHanh = tai(id, ContractDocument.ISSUED);
        ContractDocument daKy = tai(id, ContractDocument.SIGNED);
        assertThat(phatHanh.isReprinted()).isFalse();
        assertThat(daKy.isReprinted()).isFalse();
        assertThat(chu(daKy.getContent())).contains("Bên B ký trên bản giấy").doesNotContain("BẢN IN BÙ");

        // Bấm xem lần hai: mở lại đúng tệp đã lưu, không tạo thêm.
        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            soBan[0] = pdfService.taoConThieu(c, userId);
        });
        assertThat(soBan[0]).isZero();
        assertThat(tai(id, ContractDocument.SIGNED).getSha256()).isEqualTo(daKy.getSha256());
    }

    @Test
    @DisplayName("DB: crm_app không sửa/xoá được tệp; tenant khác không thấy; mã băm sai định dạng bị chặn")
    void dbChan() throws Exception {
        long id = dungHopDong("HD-PDF-3", "awaiting_payment", false);
        tx(() -> {
            var c = contractRepository.findByTenantIdAndId(TENANT, id).orElseThrow();
            pdfService.phatHanh(c, userId);
            contractRepository.save(c);
        });

        try (Connection app = fixtures.appConnection(TENANT); Statement st = app.createStatement()) {
            assertThatThrownBy(() -> st.executeUpdate(
                    "UPDATE contract_documents SET sha256 = repeat('0', 64) WHERE tenant_id = " + TENANT))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
        }
        try (Connection app = fixtures.appConnection(TENANT); Statement st = app.createStatement()) {
            assertThatThrownBy(() -> st.executeUpdate("DELETE FROM contract_documents WHERE tenant_id = " + TENANT))
                    .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
        }
        try (Connection app = fixtures.appConnection(999_999L); Statement st = app.createStatement();
             ResultSet rs = st.executeQuery("SELECT count(*) FROM contract_documents")) {
            rs.next();
            assertThat(rs.getInt(1)).as("RLS: tenant khác").isZero();
        }
        try (Connection a = fixtures.adminConnection(); Statement st = a.createStatement()) {
            assertThatThrownBy(() -> st.executeUpdate(
                    "INSERT INTO contract_documents (tenant_id, contract_id, kind, file_name, size_bytes, sha256,"
                            + " content, terms_snapshot) VALUES (" + TENANT + ", " + id + ", 'signed', 'x.pdf', 1,"
                            + " 'KHONG-HOP-LE', '\\x00', '{}')"))
                    .isInstanceOf(SQLException.class).hasMessageContaining("ck_contract_documents_sha");
        }
    }

    // ═══════════════════════════════════════════════════════════════

    private void tx(Runnable r) {
        new TransactionTemplate(txManager).executeWithoutResult(st -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            r.run();
        });
    }

    private ContractDocument tai(long contractId, String kind) {
        return new TransactionTemplate(txManager).execute(st -> {
            em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                    .setParameter("t", String.valueOf(TENANT)).getSingleResult();
            return documentRepository.findByTenantIdAndContractIdAndKind(TENANT, contractId, kind).orElseThrow();
        });
    }

    private long taoUser() throws Exception {
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("INSERT INTO users (tenant_id, login, is_active) VALUES ("
                     + TENANT + ", 'pdf@t906.vn', true) RETURNING id")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /**
     * Khách + gói + đơn một dòng 14 000 000 − 2 000 000 = 12 000 000 chưa VAT, + VAT 8% = 12 960 000
     * (QĐ1, V39) + phiếu thu đã xác minh + hợp đồng.
     *
     * @param daKyCu hợp đồng "cũ": đã ký giấy với một mã băm kiểu trước V18, chưa có tệp nào
     */
    private long dungHopDong(String so, String workflow, boolean daKyCu) throws Exception {
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            long branch = mot(st, "SELECT min(id) FROM branches WHERE tenant_id = " + TENANT);
            long kh = mot(st, "INSERT INTO customers (tenant_id, full_name, phone, emergency_contact_name,"
                    + " emergency_contact_phone) VALUES (" + TENANT + ", 'Khách PDF Ấn Độ', '0909000906',"
                    + " 'Người Thân', '0909000907') RETURNING id");
            vn.vfl.crm.support.HoSoHopDongDayDu.dien(st, pii, kh);
            long sp = mot(st, "INSERT INTO products (tenant_id, code, name, product_type, revenue_category)"
                    + " VALUES (" + TENANT + ", 'SP-" + so + "', 'Gói PDF 12 tháng', 'membership', 'MBS') RETURNING id");
            long pv = mot(st, "INSERT INTO product_versions (tenant_id, product_id, version_no, valid_from,"
                    + " list_price_gross, tax_rate, duration_months, duration_days, terms) VALUES (" + TENANT + ", "
                    + sp + ", 1, now() - interval '1 day', 14000000, 0.08, 12, 0, 'Không bảo lưu quá 30 ngày.')"
                    + " RETURNING id");
            long don = mot(st, "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel, status,"
                    + " currency, created_by) VALUES (" + TENANT + ", 'ORD-" + so + "', " + branch + ", " + kh
                    + ", 'contract', 'confirmed', 'VND', " + userId + ") RETURNING id");
            st.executeUpdate("INSERT INTO order_items (tenant_id, order_id, line_no, product_version_id,"
                    + " description_snapshot, quantity, unit_price_gross, discount_rate, discount_amount, tax_rate,"
                    + " gross_amount, tax_amount, net_amount) VALUES (" + TENANT + ", " + don + ", 1, " + pv
                    + ", 'Gói PDF 12 tháng', 1, 14000000, 0, 2000000, 0.08, 12960000, 960000, 12000000)");
            st.executeUpdate("INSERT INTO payments (tenant_id, receipt_no, order_id, direction, method, status,"
                    + " amount, paid_at, received_by, confirmed_at, confirmed_by, idempotency_key) VALUES ("
                    + TENANT + ", 'PT-" + so + "', " + don + ", 'receipt', 'cash', 'confirmed', 12960000, now(), "
                    + userId + ", now(), " + userId + ", 'pdf-" + so + "')");
            String ky = daKyCu
                    ? ", signed_at, signature_mode, content_hash, completed_at) VALUES (" + TENANT + ", '" + so
                    + "', " + don + ", 'new', 'signed', '" + workflow + "', now(), 'paper', '" + "1".repeat(64)
                    + "', now())"
                    : ") VALUES (" + TENANT + ", '" + so + "', " + don + ", 'new', 'draft', '" + workflow + "')";
            return mot(st, "INSERT INTO contracts (tenant_id, contract_no, order_id, contract_type, status,"
                    + " workflow_status" + ky + " RETURNING id");
        }
    }

    private static long mot(Statement st, String sql) throws SQLException {
        try (ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private void xoaDuLieu() throws Exception {
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            for (String t : List.of("app_role_permissions", "app_roles", "contract_documents", "audit_logs", "usage_ledger", "membership_entitlements",
                    "membership_participants", "membership_branch_access", "memberships", "members",
                    "receipts", "receipt_counters", "payment_allocations", "payments",
                    "contracts", "order_items", "orders", "product_versions", "products",
                    /* lead do trigger customers_auto_lead tự tạo khi seed khách (V23) */
                    "lead_stage_history", "leads", "customers", "users")) {
                try {
                    st.executeUpdate("DELETE FROM " + t + " WHERE tenant_id = " + TENANT);
                } catch (SQLException e) {
                    // Bảng không có dòng nào của tenant này hoặc không tồn tại ở schema cũ.
                }
            }
        }
        fixtures.removeTenant(TENANT);
    }

    private static String sha256(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    private static String chu(byte[] pdf) throws Exception {
        try (var d = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(d);
        }
    }

    private static String anhChuKy() {
        try {
            var img = new java.awt.image.BufferedImage(40, 20, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            var g = img.createGraphics();
            g.drawLine(0, 10, 39, 10);
            g.dispose();
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", out);
            return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
