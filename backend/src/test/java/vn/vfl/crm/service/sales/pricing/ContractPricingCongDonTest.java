package vn.vfl.crm.service.sales.pricing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;
import vn.vfl.crm.service.sales.pricing.ContractPricing.KetQuaCongDon;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Line;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Program;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Request;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Bộ tính có CỘNG DỒN khoản giảm — đợt C (PAY-02, ORD-01, PAY-10).
 *
 * <p>Giá niêm yết trong hệ thống là gross (đã gồm VAT 8%): gói 10.000.000 chưa VAT niêm yết
 * 10.800.000. Giảm theo tỷ lệ trên gross cho đúng tỷ lệ trên giá chưa VAT, nên AC-020/021 kiểm được
 * bằng con số gross.
 */
class ContractPricingCongDonTest {

    private static final BigDecimal VAT8 = new BigDecimal("0.08");
    private static final Program KM20 = new Program(5L, "KM20", "Giảm 20%", "percent",
            new BigDecimal("20"), List.of());

    private static BigDecimal bd(long v) {
        return new BigDecimal(v).setScale(2);
    }

    private static Request req(DiscountSource s, Long promotionId, Long manual, String reason) {
        Line l = new Line(1L, 10L, 1, bd(10_800_000), bd(10_800_000), null, VAT8);
        return new Request(7L, ContractType.NEW, List.of(l), s, promotionId,
                manual == null ? null : bd(manual), reason, true, false);
    }

    @Test
    @DisplayName("AC-021: KM 20% + giảm tay 15% vượt trần 30% → DISCOUNT_CAP_EXCEEDED")
    void ac021() {
        assertThatThrownBy(() -> ContractPricingCalculator.tinhCongDon(
                req(DiscountSource.PROGRAM, 5L, 1_620_000L, "Khách quen"), KM20, null))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("vượt trần 30%")
                .extracting(e -> ((ProblemException) e).getStatus())
                .isEqualTo(409);
    }

    @Test
    @DisplayName("KM 20% + giảm tay 10%: số phải trả = (niêm yết − KM − giảm tay) + VAT 8% (PAY-02, QĐ1)")
    void congDonDungSo() {
        KetQuaCongDon kq = ContractPricingCalculator.tinhCongDon(
                req(DiscountSource.PROGRAM, 5L, 1_080_000L, "Khách quen"), KM20, null);

        assertThat(kq.giamKhuyenMai()).isEqualByComparingTo(bd(2_160_000));
        assertThat(kq.giamTay()).isEqualByComparingTo(bd(1_080_000));
        Breakdown t = kq.tong();
        assertThat(t.totalNet()).isEqualByComparingTo(bd(7_560_000));
        assertThat(t.totalTax()).isEqualByComparingTo(bd(604_800));
        assertThat(t.totalGross()).isEqualByComparingTo(bd(8_164_800));
        assertThat(t.manualReason()).isEqualTo("Khách quen");
        assertThat(kq.theoNguon()).hasSize(2);
        assertThat(kq.theoNguon().get(0).discountAmount()
                .add(kq.theoNguon().get(1).discountAmount())).isEqualByComparingTo(t.discountAmount());
    }

    @Test
    @DisplayName("voucher đã tiêu chiếm trần dù không trừ vào giá")
    void voucherChiemTran() {
        // KM 20% (2.160.000) + giảm tay 5% (540.000) + voucher 600.000 = 3.300.000 > 3.240.000
        assertThatThrownBy(() -> ContractPricingCalculator.tinhCongDon(
                req(DiscountSource.PROGRAM, 5L, 540_000L, "x"), KM20, bd(600_000)))
                .hasMessageContaining("vượt trần 30%");
    }

    @Test
    @DisplayName("giảm tay thiếu lý do → 400 REASON_REQUIRED")
    void thieuLyDo() {
        assertThatThrownBy(() -> ContractPricingCalculator.tinhCongDon(
                req(DiscountSource.MANUAL, null, 500_000L, " "), null, null))
                .isInstanceOf(ProblemException.class)
                .extracting(e -> ((ProblemException) e).getStatus())
                .isEqualTo(400);
    }

    @Test
    @DisplayName("một nguồn, không voucher: vân tay trùng bộ tính cũ — preview cũ vẫn khớp")
    void vanTayTuongThich() {
        Request r = req(DiscountSource.MANUAL, null, 500_000L, "x");
        assertThat(ContractPricingCalculator.tinhCongDon(r, null, null).tong().fingerprint())
                .isEqualTo(ContractPricingCalculator.tinh(r, null).fingerprint());
    }
}
