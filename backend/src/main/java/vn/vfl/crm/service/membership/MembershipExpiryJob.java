package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Lượt quét theo lịch: gói {@code active} quá hạn → {@code expired} (SRS PTP-07).
 *
 * <p>Cùng khuôn với {@link MembershipScheduleJob}: một instance mỗi lượt nhờ
 * {@code pg_try_advisory_xact_lock}, quét theo từng tenant đang {@code active}, một tenant hỏng
 * không dừng tenant khác. Tắt bằng {@code crm.jobs.het-han-goi.enabled=false}.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.het-han-goi.enabled", havingValue = "true", matchIfMissing = true)
public class MembershipExpiryJob {

    /** Vùng khoá riêng, khác "SCHD" (kích hoạt gói hẹn) và "GRNT" (cấp gói). */
    private static final int LOCK_NAMESPACE = 0x4558_5052; // "EXPR"

    private final JdbcTemplate jdbcTemplate;
    private final MembershipExpiryService expiryService;
    private final PlatformTransactionManager transactionManager;

    /** Mỗi 10 phút; hạn gói tính theo ngày nên trễ một chu kỳ không ảnh hưởng ai. */
    @Scheduled(fixedDelayString = "${crm.jobs.het-han-goi.chu-ky-ms:600000}",
            initialDelayString = "${crm.jobs.het-han-goi.tre-dau-ms:90000}")
    /*
     * KHÔNG dùng @Transactional ở đây và ở hàm quét của service: TenantContextAspect bọc mọi phương
     * thức có @Transactional và TỪ CHỐI khi không có người đăng nhập (luồng job không có
     * SecurityContext) — trước đợt C job này hỏng ở mọi lượt ("Tenant context required ...
     * chay()"). Mở transaction bằng TransactionTemplate thì aspect không chặn; cách ly tenant vẫn
     * giữ vì hàm quét tự đặt crm.tenant_id trước khi đọc dữ liệu.
     */
    public void chay() {
        TransactionTemplate ngoai = new TransactionTemplate(transactionManager);
        ngoai.executeWithoutResult(t -> chayTrongGiaoDich());
    }

    private void chayTrongGiaoDich() {
        Boolean lay = jdbcTemplate.queryForObject(
                "SELECT pg_try_advisory_xact_lock(?, ?)", Boolean.class, LOCK_NAMESPACE, 1);
        if (!Boolean.TRUE.equals(lay)) {
            log.debug("Bản khác đang chạy lượt gói hết hạn; bỏ qua lượt này");
            return;
        }
        List<Long> tenants = jdbcTemplate.queryForList(
                "SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
        for (Long tenantId : tenants) {
            try {
                TransactionTemplate rieng = new TransactionTemplate(transactionManager);
                rieng.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                rieng.executeWithoutResult(t -> expiryService.hetHanDenHan(tenantId, null));
            } catch (RuntimeException e) {
                log.warn("Lượt gói hết hạn hỏng ở tenant {}: {}", tenantId, e.toString());
            }
        }
    }
}
