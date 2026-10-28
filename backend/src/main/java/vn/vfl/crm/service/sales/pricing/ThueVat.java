package vn.vfl.crm.service.sales.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Thuế GTGT theo QĐ1 (13/10/2026) — SRS v2.1 PRD-03, PAY-02, BR-37, AC-020.
 *
 * <p>Giá niêm yết ({@code product_versions.list_price_gross}) là giá <strong>CHƯA VAT</strong>.
 * Số phải trả của một dòng = (niêm yết − khuyến mại − voucher − giảm tay) + VAT; tiền thuế tính
 * theo thuế suất của từng dòng, làm tròn tới đồng, lưu theo dòng.
 *
 * <pre>
 *   net   = tiền dòng sau mọi khoản giảm (chưa VAT)
 *   tax   = round(net × rate)            ← CỘNG thêm, không tách ra
 *   gross = net + tax                    ← số khách trả
 * </pre>
 *
 * AC-020: niêm yết 10.000.000đ, thuế 8%, không giảm → khách trả 10.800.000đ, thuế 800.000đ.
 *
 * <p>Tên cột {@code *_gross} giữ nguyên từ V0 (đổi tên cột là đổi mọi câu SQL và báo cáo).
 * Với dòng đơn lập từ V39, {@code order_items.unit_price_gross} là đơn giá CHƯA VAT và
 * {@code ck_order_items_7} kiểm {@code net_amount}; dòng cũ có {@code price_includes_tax = true}.
 *
 * <p>Đây là nơi DUY NHẤT tính thuế của một dòng tiền bán; mọi luồng lập dòng đơn (hợp đồng, Lead
 * chốt đăng ký, đơn phí dịch vụ, vé trải nghiệm, bán vé tại quầy) gọi nó.
 */
public final class ThueVat {

    private ThueVat() {
    }

    /** Một dòng tiền đã tính thuế. {@code gross = net + tax} đúng tuyệt đối (ck_order_items_6). */
    public record Dong(BigDecimal net, BigDecimal tax, BigDecimal gross) {
    }

    /** Thuế cộng trên số tiền chưa VAT: {@code round(net × rate)} tới đồng, scale 2. */
    public static BigDecimal thue(BigDecimal net, BigDecimal rate) {
        if (net == null || rate == null || rate.signum() == 0 || net.signum() == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return net.multiply(rate).setScale(0, RoundingMode.HALF_UP).setScale(2, RoundingMode.UNNECESSARY);
    }

    /** Cộng thuế vào số tiền chưa VAT của một dòng. */
    public static Dong tuChuaThue(BigDecimal net, BigDecimal rate) {
        BigDecimal n = net.setScale(2, RoundingMode.HALF_UP);
        BigDecimal t = thue(n, rate);
        return new Dong(n, t, n.add(t));
    }

    /**
     * Dòng đơn theo đúng số học của {@code ck_order_items_7} (V39, dòng chưa VAT):
     * {@code net = round(qty × đơn giá × (1 − discount_rate), 2) − discount_amount}.
     *
     * @return null nếu khoản giảm vượt giá trị dòng (bên gọi báo lỗi trường của mình)
     */
    public static Dong dongDon(BigDecimal donGiaChuaThue, int soLuong, BigDecimal discountRate,
                               BigDecimal discountAmount, BigDecimal rate) {
        BigDecimal r = discountRate == null ? BigDecimal.ZERO : discountRate;
        BigDecimal a = discountAmount == null ? BigDecimal.ZERO : discountAmount;
        BigDecimal net = donGiaChuaThue.multiply(BigDecimal.valueOf(soLuong))
                .multiply(BigDecimal.ONE.subtract(r))
                .setScale(2, RoundingMode.HALF_UP)
                .subtract(a);
        if (net.signum() < 0) return null;
        return tuChuaThue(net, rate);
    }
}
