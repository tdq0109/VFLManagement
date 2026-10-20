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
 * Lượt quét bảo lưu (MEM-05/06, đợt C): bảo lưu đã duyệt tới ngày bắt đầu → gói Tạm khoá; hết
 * khoảng khoá → tự mở lại, cộng số ngày thực khoá.
 *
 * <p>Cùng khuôn với {@link MembershipExpiryJob}: một instance mỗi lượt nhờ
 * {@code pg_try_advisory_xact_lock}, mỗi tenant một transaction riêng
 * ({@link MembershipFreezeService#quetDenHan}). Hạn tính theo ngày nên chu kỳ 5 phút là đủ; chu kỳ
 * chỉnh được ({@code crm.jobs.bao-luu.chu-ky-ms}) để kiểm thử đầu-cuối không phải chờ. Tắt bằng
 * {@code crm.jobs.bao-luu.enabled=false}.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.bao-luu.enabled", havingValue = "true", matchIfMissing = true)
public class MembershipFreezeJob {

    /** Vùng khoá riêng, khác "SCHD" / "EXPR" / "GRNT". */
    private static final int LOCK_NAMESPACE = 0x4652_5A4A; // "FRZJ"

    private final JdbcTemplate jdbcTemplate;
    private final MembershipFreezeService freezeService;
    private final PlatformTransactionManager transactionManager;

    @Scheduled(fixedDelayString = "${crm.jobs.bao-luu.chu-ky-ms:300000}",
            initialDelayString = "${crm.jobs.bao-luu.tre-dau-ms:75000}")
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
            log.debug("Bản khác đang chạy lượt bảo lưu; bỏ qua lượt này");
            return;
        }
        List<Long> tenants = jdbcTemplate.queryForList(
                "SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
        for (Long tenantId : tenants) {
            try {
                TransactionTemplate rieng = new TransactionTemplate(transactionManager);
                rieng.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                rieng.executeWithoutResult(t -> freezeService.quetDenHan(tenantId, null));
            } catch (RuntimeException e) {
                // Một tenant hỏng không dừng các tenant còn lại.
                log.warn("Lượt bảo lưu hỏng ở tenant {}: {}", tenantId, e.toString());
            }
        }
    }
}
