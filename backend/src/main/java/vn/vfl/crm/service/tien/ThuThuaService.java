package vn.vfl.crm.service.tien;

import org.springframework.stereotype.Service;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;

/**
 * PAY-19 / QĐ13 — thu thừa. ĐIỂM MÓC đợt C: thân lớp do <b>c_tien</b> viết; chữ ký do giám sát chốt.
 *
 * <p>Gọi ở mọi chỗ LẬP phiếu thu theo hợp đồng (HopDongCommandService.thuTien,
 * LeadHopDongService.ghiPhieuThu, PaymentService.recordPayment):
 * <ol>
 *   <li>{@link #tach} TRƯỚC khi lập phiếu: trả số được ghi vào phiếu và phần dư.</li>
 *   <li>Lập phiếu với {@code ghiNhan} (không phải số khách đưa).</li>
 *   <li>{@link #sauKhiGhiPhieu} SAU khi phiếu đã lưu (có id) nếu {@code phanDu > 0}.</li>
 * </ol>
 *
 * <h2>Luật (PAY-19: "chỉ xác nhận khoản thu đúng bằng số còn phải trả")</h2>
 * <ul>
 *   <li>Phiếu không bao giờ vượt số còn phải thu: {@code ghiNhan = min(soTienDua, conPhaiThu)}. Hết chặn
 *       cứng "thu vượt" — khách đưa dư là chuyện thường, không phải lỗi nhập.</li>
 *   <li>Đã thu đủ ({@code conPhaiThu = 0}) thì không lập phiếu nào: 409 — không có gì để thu.</li>
 *   <li><b>Tiền mặt</b>: phần dư là tiền thối lại ngay tại quầy, KHÔNG lập yêu cầu hoàn (giả định G4) —
 *       tiền dư không bao giờ vào két nên đối soát ca không lệch. Màn hình hiện "thối lại Y".</li>
 *   <li><b>Chuyển khoản / thẻ / khác</b>: tiền dư đã nằm trong tài khoản công ty mà không có chứng từ, nên
 *       lập ngay một yêu cầu hoàn {@code tra_thua} (G3) do người thu đứng tên — đi luồng duyệt PAY-09 như
 *       mọi khoản hoàn ({@link HoanTienService#lapTraThua}).</li>
 * </ul>
 */
@Service
public class ThuThuaService {

    private final HoanTienService hoanTien;

    public ThuThuaService(HoanTienService hoanTien) {
        this.hoanTien = hoanTien;
    }

    /** Kết quả tách: {@code ghiNhan} ≤ số còn phải thu; {@code phanDu} ≥ 0. */
    public record TachKhoanThu(BigDecimal ghiNhan, BigDecimal phanDu) {
        public boolean coDu() {
            return phanDu != null && phanDu.signum() > 0;
        }
    }

    /**
     * @param order     đơn của hợp đồng
     * @param soTienDua số khách đưa / chuyển
     * @param conPhaiThu số còn phải thu = tổng − đã xác nhận − đang chờ xác minh (≥ 0)
     * @param method    {@code cash | bank_transfer | card | other}
     * @param truong    tên field để báo lỗi ({@code soTien})
     */
    public TachKhoanThu tach(Order order, BigDecimal soTienDua, BigDecimal conPhaiThu, String method, String truong) {
        if (soTienDua == null || soTienDua.signum() <= 0) {
            throw ProblemException.field(400, "Nhập số tiền lớn hơn 0.", truong, "Nhập số tiền lớn hơn 0.");
        }
        BigDecimal con = conPhaiThu == null || conPhaiThu.signum() < 0 ? BigDecimal.ZERO : conPhaiThu;
        if (con.signum() == 0) {
            throw new ProblemException(409, "Hợp đồng đã thu đủ — không còn gì để thu.", null, "ORDER_FULLY_PAID");
        }
        if (soTienDua.compareTo(con) <= 0) {
            return new TachKhoanThu(soTienDua, BigDecimal.ZERO);
        }
        return new TachKhoanThu(con, soTienDua.subtract(con));
    }

    /**
     * Sau khi đã lưu phiếu {@code phieu} (số = ghiNhan): phần dư chuyển khoản / thẻ thành yêu cầu hoàn
     * {@code tra_thua}. Tiền mặt: không làm gì (đã thối lại tại quầy).
     */
    public void sauKhiGhiPhieu(Payment phieu, BigDecimal phanDu, String method) {
        if (phieu == null || phanDu == null || phanDu.signum() <= 0) return;
        if ("cash".equals(method)) return;
        hoanTien.lapTraThua(phieu, phanDu, method);
    }
}
