package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Lượt quét theo lịch, đưa gói đã hẹn sang {@code active}.
 *
 * <h2>Chỉ một instance chạy mỗi lượt</h2>
 *
 * Ứng dụng có thể chạy nhiều bản. Không có gì chặn thì cả ba bản cùng quét cùng một tập gói
 * vào cùng một phút. Việc chuyển trạng thái tự nó không nhân đôi dữ liệu — truy vấn lọc
 * {@code status = 'scheduled'} nên bản chậm chân không thấy gì — nhưng nó sinh ra ba dòng
 * {@code audit_logs} cho một sự việc, và audit log là thứ người ta dùng để trả lời "chuyện gì
 * đã xảy ra".
 *
 * <p>{@code pg_try_advisory_xact_lock} giải quyết bằng cách để bản nào lấy được khoá thì chạy,
 * bản còn lại bỏ qua lượt này. Dùng bản {@code try} chứ không phải bản chờ: một lượt quét bị
 * bỏ qua không mất mát gì, vì lượt sau vẫn nhặt đúng những gói ấy lên. Xếp hàng chờ chỉ tạo ra
 * ba lượt chạy nối tiếp làm đúng một việc.
 *
 * <h2>Tắt được, và tắt thì có gì thay thế</h2>
 *
 * {@code crm.jobs.kich-hoat-den-han.enabled=false} tắt hẳn lớp này. Khi đó gói đã hẹn không tự
 * chuyển, và tín hiệu đối soát {@code GOI_HEN_QUA_HAN} sẽ đếm chúng — cùng với nút chạy tay
 * {@code POST /api/v1/doi-soat/kich-hoat-den-han}. Một job tắt vì thế không thành một lỗi im
 * lặng, đó là lý do nó được phép tắt.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.kich-hoat-den-han.enabled",
        havingValue = "true", matchIfMissing = true)
public class MembershipScheduleJob {

    /** Vùng khoá riêng cho job này, khác vùng của việc cấp gói ({@code "GRNT"}). */
    private static final int LOCK_NAMESPACE = 0x5343_4844; // "SCHD"

    private final JdbcTemplate jdbcTemplate;
    private final MembershipScheduleService scheduleService;

    /**
     * Mỗi 5 phút. Độ trễ tối đa của một gói là một chu kỳ, và hiệu lực tính theo ngày nên 5
     * phút không ảnh hưởng tới quyền lợi của ai.
     *
     * <p>{@code fixedDelay} chứ không {@code fixedRate}: lượt sau bắt đầu sau khi lượt trước
     * KẾT THÚC. Với {@code fixedRate}, một lượt chạy chậm hơn chu kỳ sẽ chồng lên chính nó.
     */
    @Scheduled(fixedDelayString = "${crm.jobs.kich-hoat-den-han.chu-ky-ms:300000}",
            initialDelayString = "${crm.jobs.kich-hoat-den-han.tre-dau-ms:60000}")
    @Transactional
    public void chay() {
        Boolean lay = jdbcTemplate.queryForObject(
                "SELECT pg_try_advisory_xact_lock(?, ?)", Boolean.class, LOCK_NAMESPACE, 1);
        if (!Boolean.TRUE.equals(lay)) {
            log.debug("Bản khác đang chạy lượt kích hoạt gói đã hẹn; bỏ qua lượt này");
            return;
        }

        /* Quét theo tenant, không quét một lượt toàn bảng: RLS lọc theo `crm.tenant_id`, và
           `MembershipScheduleService` nhận tenantId để lượt chạy tay và lượt theo lịch đi qua
           cùng một đường. Chỉ tenant `active` — tenant bị đình chỉ thì mọi chính sách đang
           treo, không phải lúc tự kích hoạt gói cho họ. */
        List<Long> tenants = jdbcTemplate.queryForList(
                "SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);

        for (Long tenantId : tenants) {
            try {
                jdbcTemplate.queryForObject(
                        "SELECT set_config('crm.tenant_id', ?, true)", String.class,
                        String.valueOf(tenantId));
                scheduleService.kichHoatDenHan(tenantId, null);
            } catch (RuntimeException e) {
                // Một tenant hỏng không dừng các tenant còn lại.
                log.warn("Lượt kích hoạt gói đã hẹn hỏng ở tenant {}: {}", tenantId, e.toString());
            }
        }
    }
}
