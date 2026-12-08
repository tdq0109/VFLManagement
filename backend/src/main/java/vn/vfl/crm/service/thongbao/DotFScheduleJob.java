package vn.vfl.crm.service.thongbao;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.vfl.crm.service.membership.renewal.RenewalJobService;

import java.util.List;
import java.util.function.Consumer;

/**
 * Lịch chạy các job của đợt F (SRS mục 10).
 *
 * <ul>
 *   <li>JOB-04 tái tục — 07:00 hằng ngày.</li>
 *   <li>Lịch PT — mỗi 5 phút: PTB-12 lịch chờ xác nhận quá hạn tự huỷ; lịch đã xác nhận hết ngày mà khách
 *       chưa check-in tự huỷ, không trừ buổi (sổ lỗi #8, thay PTB-08 tự đánh Vắng); PTP-08 gói PT hết buổi.</li>
 *   <li>JOB-18 đối soát hồ sơ hội viên — 01:00 hằng ngày.</li>
 *   <li>Chuông thông báo (SYS-05) — mỗi 5 phút.</li>
 * </ul>
 *
 * Mỗi job lặp qua tenant {@code active}; một tenant hỏng không dừng tenant khác. Mỗi lượt một
 * transaction riêng cho từng tenant (service tự mở). Tắt cả cụm bằng {@code crm.jobs.dot-f.enabled=false}.
 */
@Component
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.dot-f.enabled", havingValue = "true", matchIfMissing = true)
public class DotFScheduleJob {

    private final JdbcTemplate jdbcTemplate;
    private final RenewalJobService taiTuc;
    private final DotFJobService dotF;
    private final ThongBaoJobService thongBao;

    @Scheduled(cron = "${crm.jobs.dot-f.tai-tuc-cron:0 0 7 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void taiTuc() {
        moiTenant("JOB-04", taiTuc::quet);
    }

    @Scheduled(fixedDelayString = "${crm.jobs.dot-f.lich-pt-ms:300000}",
            initialDelayString = "${crm.jobs.dot-f.tre-dau-ms:120000}")
    public void lichPt() {
        moiTenant("PTB-12", dotF::huyLichPtQuaHan);
        moiTenant("PT-NO-SHOW", dotF::cancelUnattendedPastDay);
        moiTenant("PTP-08", dotF::dongBoHetBuoi);
    }

    @Scheduled(cron = "${crm.jobs.dot-f.hoi-vien-cron:0 0 1 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void hoiVien() {
        moiTenant("JOB-18", dotF::doiSoatHoiVien);
    }

    @Scheduled(fixedDelayString = "${crm.jobs.dot-f.thong-bao-ms:300000}",
            initialDelayString = "${crm.jobs.dot-f.tre-dau-ms:120000}")
    public void thongBao() {
        moiTenant("SYS-05", thongBao::sinh);
    }

    private void moiTenant(String ten, Consumer<Long> viec) {
        List<Long> ds = jdbcTemplate.queryForList("SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
        for (Long t : ds) {
            try {
                viec.accept(t);
            } catch (RuntimeException e) {
                log.warn("{} hỏng ở tenant {}: {}", ten, t, e.toString());
            }
        }
    }
}
