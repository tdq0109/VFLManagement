package vn.vfl.crm.service.sales.huynhap;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Lượt quét theo lịch cho ORD-03: tự huỷ đơn / hợp đồng nháp quá hạn.
 *
 * <p>Cùng khuôn với {@code MembershipExpiryJob}: một instance mỗi lượt nhờ
 * {@code pg_try_advisory_xact_lock}, quét theo từng tenant đang {@code active}, một tenant hỏng
 * không dừng tenant khác. Tắt bằng {@code crm.jobs.huy-don-nhap.enabled=false}; số ngày ở
 * {@code crm.jobs.huy-don-nhap.so-ngay} (mặc định 7, RV-T23).
 *
 * <h2>Transaction bằng TransactionTemplate, không bằng {@code @Transactional}</h2>
 * {@code TenantContextAspect} chặn MỌI phương thức gắn {@code @Transactional} khi không có người đăng
 * nhập ("Tenant context required…") — job theo lịch thì không bao giờ có. Bản trước gắn
 * {@code @Transactional} nên lượt nào cũng ném lỗi ngay ở cửa: job chưa từng huỷ được đơn nào (đo
 * 16/10 trên DB c_donhang). Transaction lập trình không đi qua aspect; tenant cho RLS do
 * {@link HuyDonNhapService} tự đặt. (Đã ghi yêu cầu giám sát loại job khỏi aspect như
 * MembershipScheduleJob — khi có thì cách này vẫn đúng.)
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.huy-don-nhap.enabled", havingValue = "true", matchIfMissing = true)
public class HuyDonNhapJob {

    /** Vùng khoá riêng, khác "EXPR", "SCHD", "GRNT". */
    private static final int LOCK_NAMESPACE = 0x4844_4E48; // "HDNH"

    private final JdbcTemplate jdbcTemplate;
    private final HuyDonNhapService service;
    private final PlatformTransactionManager transactionManager;

    @Value("${crm.jobs.huy-don-nhap.so-ngay:7}")
    private int soNgay;

    /** Mỗi giờ; hạn tính theo ngày nên trễ một chu kỳ không ảnh hưởng ai. */
    @Scheduled(fixedDelayString = "${crm.jobs.huy-don-nhap.chu-ky-ms:3600000}",
            initialDelayString = "${crm.jobs.huy-don-nhap.tre-dau-ms:120000}")
    public void chay() {
        // Khoá advisory là khoá theo transaction: giữ suốt lượt quét, tự nhả khi xong.
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> quet());
    }

    private void quet() {
        Boolean lay = jdbcTemplate.queryForObject(
                "SELECT pg_try_advisory_xact_lock(?, ?)", Boolean.class, LOCK_NAMESPACE, 1);
        if (!Boolean.TRUE.equals(lay)) {
            log.debug("Bản khác đang chạy lượt huỷ đơn nháp; bỏ qua lượt này");
            return;
        }
        if (soNgay < 1) {
            log.warn("crm.jobs.huy-don-nhap.so-ngay = {} không hợp lệ (phải ≥ 1); bỏ qua", soNgay);
            return;
        }
        List<Long> tenants = jdbcTemplate.queryForList(
                "SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
        for (Long tenantId : tenants) {
            try {
                service.huyQuaHan(tenantId, soNgay, null);
            } catch (RuntimeException e) {
                log.warn("Lượt huỷ đơn nháp hỏng ở tenant {}: {}", tenantId, e.toString());
            }
        }
    }
}
