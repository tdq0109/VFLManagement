package vn.vfl.crm.service.trial;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Job của đợt E.
 *
 * <ul>
 *   <li><b>JOB-14</b> (hằng ngày 00:05, giờ VN): vé trải nghiệm quá hạn → Hết hạn; nhắc sale phụ
 *       trách khi vé sắp hết / đã hết (một việc của lead mỗi vé).</li>
 *   <li><b>Trạng thái phiên bản giá</b> (PRD-02, mỗi 10 phút): đồng bộ nhãn draft / active /
 *       expired theo cửa sổ {@code valid_from/valid_to}. Chỗ bán hàng kiểm thẳng cửa sổ thời gian,
 *       nên nhãn trễ một chu kỳ không làm bán sai giá.</li>
 * </ul>
 *
 * <p>Cùng khuôn với {@code MembershipScheduleJob}: advisory lock để hai bản chạy không chồng nhau,
 * quét theo từng tenant {@code active} sau khi đặt {@code crm.tenant_id} cho RLS. Tắt bằng
 * {@code crm.jobs.dot-e.enabled=false}; vé quá hạn vẫn không dùng được vì lệnh dùng vé tự kiểm hạn.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.dot-e.enabled", havingValue = "true", matchIfMissing = true)
public class DotEScheduleJob {

    private static final int LOCK_NAMESPACE = 0x444F_5445; // "DOTE"

    private final JdbcTemplate jdbcTemplate;
    private final TrialPassJobService trialPasses;

    @Scheduled(cron = "${crm.jobs.dot-e.ve-trai-nghiem-cron:0 5 0 * * *}", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void veTraiNghiem() {
        if (!khoa(1)) return;
        for (Long tenantId : tenants()) {
            try {
                datTenant(tenantId);
                int het = trialPasses.dongVeHetHan(tenantId);
                int nhac = trialPasses.nhacSale(tenantId);
                if (het > 0 || nhac > 0) log.info("JOB-14 tenant {}: {} vé hết hạn, {} việc nhắc sale", tenantId, het, nhac);
            } catch (RuntimeException e) {
                // Một tenant hỏng không dừng các tenant còn lại — cùng cách MembershipScheduleJob.
                log.warn("JOB-14 hỏng ở tenant {}: {}", tenantId, e.toString());
            }
        }
    }

    @Scheduled(fixedDelayString = "${crm.jobs.dot-e.phien-ban-ms:600000}",
            initialDelayString = "${crm.jobs.dot-e.tre-dau-ms:90000}")
    @Transactional
    public void trangThaiPhienBan() {
        if (!khoa(2)) return;
        for (Long tenantId : tenants()) {
            datTenant(tenantId);
            jdbcTemplate.update("""
                    UPDATE product_versions SET status = s.moi, updated_at = now()
                      FROM (SELECT id, CASE WHEN valid_from > now() THEN 'draft'
                                            WHEN valid_to IS NOT NULL AND valid_to <= now() THEN 'expired'
                                            ELSE 'active' END AS moi
                              FROM product_versions WHERE tenant_id = ?) s
                     WHERE product_versions.id = s.id AND product_versions.status <> s.moi""", tenantId);
        }
    }

    private boolean khoa(int key) {
        Boolean lay = jdbcTemplate.queryForObject("SELECT pg_try_advisory_xact_lock(?, ?)", Boolean.class,
                LOCK_NAMESPACE, key);
        return Boolean.TRUE.equals(lay);
    }

    private List<Long> tenants() {
        return jdbcTemplate.queryForList("SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
    }

    private void datTenant(Long tenantId) {
        jdbcTemplate.queryForObject("SELECT set_config('crm.tenant_id', ?, true)", String.class, String.valueOf(tenantId));
    }
}
