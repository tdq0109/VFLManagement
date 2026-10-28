package vn.vfl.crm.integration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lệnh "Xác nhận đã thanh toán" có thật sự xếp hàng hai lời gọi song song không.
 *
 * <h2>Vì sao bài test này phải chạm CSDL thật</h2>
 *
 * Tính chống lặp của {@code ContractPaymentConfirmationService} nằm ở một phép đọc:
 * {@code workflow_status} đã {@code completed} thì trả lại kết quả cũ thay vì cấp gói lần hai.
 * Phép đọc ấy chỉ đúng khi hai lời gọi không chạy song song — và hai lần bấm cách nhau vài
 * trăm mili giây thì chúng chạy song song.
 *
 * <p>Một bài test đơn vị với repository mock KHÔNG chứng minh được điều gì ở đây, vì không có
 * gì trong nó thật sự chặn: mock trả về ngay, nên một phương thức mất hẳn
 * {@code @Lock(PESSIMISTIC_WRITE)} vẫn cho bài test xanh. Đó đúng là nhận xét mà handoff BE-05
 * đã ghi về {@code lockPrecedesTheExistenceCheck}.
 *
 * <p>Nên ở đây: hai luồng, hai transaction thật, và lời gọi là chính
 * {@link ContractRepository#khoaDeGhi} chứ không phải một câu SQL viết lại cho giống. Mất chú
 * thích khoá thì luồng thứ hai không chờ nữa và bài test đỏ.
 */
@RequiresTestDatabase
@DisplayName("Xác nhận thanh toán: khoá ghi dòng hợp đồng")
class ContractConfirmLockIT {

    private static final long TENANT = 905L;

    @Autowired private TenantFixtures fixtures;
    @Autowired private ContractRepository contractRepository;
    @Autowired private PlatformTransactionManager txManager;

    /* Proxy do Spring tiêm, phân giải theo transaction của LUỒNG đang gọi — nên dùng chung
       được giữa hai luồng dưới đây, mỗi luồng vẫn thấy EntityManager của riêng nó. */
    @PersistenceContext private EntityManager em;

    private ExecutorService pool;
    private long contractId;

    @BeforeEach
    void prepare() throws Exception {
        fixtures.enableAppRoleLogin();
        xoaDuLieu();
        fixtures.seedTenant(TENANT, "t905");
        contractId = dungHopDong();
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void cleanup() throws Exception {
        if (pool != null) pool.shutdownNow();
        xoaDuLieu();
    }

    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("luồng thứ hai CHỜ luồng thứ nhất commit, rồi đọc được giá trị mới")
    void luongThuHaiPhaiCho() throws Exception {
        CountDownLatch dangGiuKhoa = new CountDownLatch(1);
        AtomicReference<String> trangThaiLuongHai = new AtomicReference<>();
        AtomicLong choBaoLau = new AtomicLong();

        Future<?> giuKhoa = pool.submit(() -> new TransactionTemplate(txManager).execute(st -> {
            datTenantGuc();
            var c = contractRepository.khoaDeGhi(TENANT, contractId).orElseThrow();
            dangGiuKhoa.countDown();
            nguPhutChoc(500);
            /* Đúng thứ lệnh thật làm ở cuối: ghi trạng thái hoàn tất. Nếu luồng kia không chờ,
               nó sẽ đọc được giá trị TRƯỚC dòng này. */
            hoanTat(c);
            contractRepository.save(c);
            return null;
        }));

        Future<?> doiKhoa = pool.submit(() -> new TransactionTemplate(txManager).execute(st -> {
            try {
                dangGiuKhoa.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            datTenantGuc();
            long batDau = System.nanoTime();
            var c = contractRepository.khoaDeGhi(TENANT, contractId).orElseThrow();
            choBaoLau.set((System.nanoTime() - batDau) / 1_000_000);
            trangThaiLuongHai.set(c.getWorkflowStatus());
            return null;
        }));

        giuKhoa.get(30, TimeUnit.SECONDS);
        doiKhoa.get(30, TimeUnit.SECONDS);

        /* Khẳng định CHÍNH là cái này, không phải thời gian: luồng thứ hai thấy kết quả đã
           commit của luồng thứ nhất. Đây là điều khiến đường replay hoạt động — nó đọc được
           `completed` và trả về kết quả cũ thay vì cấp gói lần hai. */
        assertThat(trangThaiLuongHai.get())
                .as("luồng thứ hai đọc được trạng thái cũ ⇒ nó không hề chờ")
                .isEqualTo("completed");
        // Thời gian chỉ là bằng chứng phụ; ngưỡng để rộng vì máy chạy CI không ổn định.
        assertThat(choBaoLau.get())
                .as("luồng thứ hai trả về gần như tức thì ⇒ khoá không có tác dụng")
                .isGreaterThan(200L);
    }

    @Test
    @DisplayName("đọc KHÔNG khoá thì không chờ — cái chặn là khoá, không phải thứ gì khác")
    void docKhongKhoaThiKhongCho() throws Exception {
        /* Ảnh soi gương của ca trên. Nếu việc xếp hàng đến từ pool kết nối, từ một khoá bảng,
           hay từ việc cả hai luồng dùng chung một transaction, thì đọc thường cũng sẽ chờ —
           và ca trên sẽ xanh vì lý do sai. READ COMMITTED cho phép đọc thường thấy bản cũ
           ngay lập tức, nên ở đây phải NHANH và phải thấy `draft`. */
        CountDownLatch dangGiuKhoa = new CountDownLatch(1);
        CountDownLatch docXong = new CountDownLatch(1);
        AtomicReference<String> trangThaiDocThuong = new AtomicReference<>();
        AtomicLong choBaoLau = new AtomicLong();

        Future<?> giuKhoa = pool.submit(() -> new TransactionTemplate(txManager).execute(st -> {
            datTenantGuc();
            var c = contractRepository.khoaDeGhi(TENANT, contractId).orElseThrow();
            hoanTat(c);
            contractRepository.save(c);
            em.flush();
            dangGiuKhoa.countDown();
            try {
                docXong.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        }));

        Future<?> docThuong = pool.submit(() -> new TransactionTemplate(txManager).execute(st -> {
            try {
                dangGiuKhoa.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            datTenantGuc();
            long batDau = System.nanoTime();
            var c = contractRepository.findByTenantIdAndId(TENANT, contractId).orElseThrow();
            choBaoLau.set((System.nanoTime() - batDau) / 1_000_000);
            trangThaiDocThuong.set(c.getWorkflowStatus());
            docXong.countDown();
            return null;
        }));

        docThuong.get(30, TimeUnit.SECONDS);
        giuKhoa.get(30, TimeUnit.SECONDS);

        assertThat(trangThaiDocThuong.get())
                .as("đọc thường phải thấy bản CŨ, vì bản mới chưa commit")
                .isEqualTo("draft");
        assertThat(choBaoLau.get())
                .as("đọc thường mà cũng chờ ⇒ cái chặn không phải khoá dòng")
                .isLessThan(200L);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Dựng và dọn dữ liệu
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Đặt {@code crm.tenant_id} cho transaction hiện tại — đúng việc
     * {@code TenantContextAspect} làm quanh mỗi lệnh service.
     *
     * <p>SECTION B bật {@code FORCE ROW LEVEL SECURITY}, nên cả chủ schema cũng chịu chính
     * sách tenant. Không đặt GUC thì repository đọc ra rỗng và bài test hỏng vì một lý do
     * chẳng liên quan gì tới khoá.
     */
    private void datTenantGuc() {
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(TENANT))
                .getSingleResult();
    }

    /**
     * Đưa hợp đồng sang {@code completed} KÈM bằng chứng ký.
     *
     * <p>Hai ràng buộc phải cùng thoả, và cả hai đều là lý do lệnh thật ghi bằng chứng ký
     * TRƯỚC khi đổi trạng thái: {@code ck_contracts_signed_evidence} đòi
     * {@code signed_at} + {@code signature_mode} + {@code content_hash};
     * {@code ck_contracts_workflow_pair} đòi {@code status = 'signed'} và
     * {@code completed_at} có mặt đúng khi workflow là {@code completed}. Ghi thiếu ở đây thì
     * bài test hỏng vì ràng buộc chứ không phải vì khoá.
     */
    private static void hoanTat(vn.vfl.crm.entity.sales.Contract c) {
        java.time.OffsetDateTime luc = java.time.OffsetDateTime.now();
        c.setSignedAt(luc);
        c.setSignatureMode("paper");
        c.setContentHash("0".repeat(64));
        c.setWorkflowStatus("completed");
        /* ck_contracts_workflow_pair đòi thêm hai chuyện: `status` chứng từ phải là 'signed',
           và `completed_at IS NOT NULL` đúng khi và chỉ khi workflow là 'completed'. */
        c.setStatus("signed");
        c.setCompletedAt(luc);
    }

    private static void nguPhutChoc(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Khách + đơn + hợp đồng tối thiểu. Đủ để có một DÒNG để khoá, không hơn. */
    private long dungHopDong() throws Exception {
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            long branchId;
            try (ResultSet rs = st.executeQuery(
                    "SELECT min(id) FROM branches WHERE tenant_id = " + TENANT)) {
                rs.next();
                branchId = rs.getLong(1);
            }

            long customerId;
            try (ResultSet rs = st.executeQuery(
                    "INSERT INTO customers (tenant_id, full_name) VALUES ("
                            + TENANT + ", 'Khách khoá') RETURNING id")) {
                rs.next();
                customerId = rs.getLong(1);
            }

            /* orders.created_by là khoá ngoại tới users(tenant_id, id) — fk_v2_050 — nên
               không thể nhét một số bất kỳ vào đó. */
            long userId;
            try (ResultSet rs = st.executeQuery(
                    "INSERT INTO users (tenant_id, login, is_active) VALUES ("
                            + TENANT + ", 'lock@t905.vn', true) RETURNING id")) {
                rs.next();
                userId = rs.getLong(1);
            }

            long orderId;
            try (ResultSet rs = st.executeQuery(
                    "INSERT INTO orders (tenant_id, order_no, branch_id, customer_id, channel,"
                            + " status, currency, created_by) VALUES ("
                            + TENANT + ", 'ORD-LOCK', " + branchId + ", " + customerId
                            + ", 'contract', 'draft', 'VND', " + userId + ") RETURNING id")) {
                rs.next();
                orderId = rs.getLong(1);
            }

            try (ResultSet rs = st.executeQuery(
                    "INSERT INTO contracts (tenant_id, contract_no, order_id, contract_type,"
                            + " status, workflow_status) VALUES ("
                            + TENANT + ", 'HD-LOCK', " + orderId
                            + ", 'new', 'draft', 'draft') RETURNING id")) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    /** Dọn theo thứ tự ngược khoá ngoại; {@code removeTenant} chỉ biết branches và tenants. */
    private void xoaDuLieu() throws Exception {
        try (Connection c = fixtures.adminConnection(); Statement st = c.createStatement()) {
            st.executeUpdate("DELETE FROM contracts WHERE tenant_id = " + TENANT);
            st.executeUpdate("DELETE FROM orders    WHERE tenant_id = " + TENANT);
            /* Lead do trigger customers_auto_lead tự tạo khi seed khách (V23). */
            st.executeUpdate("DELETE FROM lead_stage_history WHERE tenant_id = " + TENANT);
            st.executeUpdate("DELETE FROM leads     WHERE tenant_id = " + TENANT);
            st.executeUpdate("DELETE FROM customers WHERE tenant_id = " + TENANT);
            st.executeUpdate("DELETE FROM users     WHERE tenant_id = " + TENANT);
        }
        fixtures.removeTenant(TENANT);
    }
}
