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
                req(DiscountSource.MANUAL, null, 500_000L, " "), (Program) null, null))
                .isInstanceOf(ProblemException.class)
                .extracting(e -> ((ProblemException) e).getStatus())
                .isEqualTo(400);
    }

    @Test
    @DisplayName("một nguồn, không voucher: vân tay trùng bộ tính cũ — preview cũ vẫn khớp")
    void vanTayTuongThich() {
        Request r = req(DiscountSource.MANUAL, null, 500_000L, "x");
        assertThat(ContractPricingCalculator.tinhCongDon(r, (Program) null, null).tong().fingerprint())
                .isEqualTo(ContractPricingCalculator.tinh(r, null).fingerprint());
    }

    // ════════════════════════════════════════════════════════════════════
    // 31/10: nhiều khuyến mãi trong một hợp đồng — áp NỐI TIẾP, trần 30% trên tổng
    // ════════════════════════════════════════════════════════════════════

    private static final Program KM10 = new Program(11L, "KM10", "Giảm 10%", "percent",
            new BigDecimal("10"), List.of());
    private static final Program KM5 = new Program(12L, "KM5", "Giảm 5%", "percent",
            new BigDecimal("5"), List.of());
    private static final Program TRU500K = new Program(13L, "T500", "Giảm 500.000", "amount",
            new BigDecimal("500000"), List.of());

    private static Request nhieuKm(List<Line> lines, List<Long> ids, Long manual, String reason) {
        return new Request(7L, ContractType.NEW, lines, DiscountSource.PROGRAM, null,
                manual == null ? null : bd(manual), reason, true, false, ids);
    }

    private static Line dong(long productId, long gia) {
        return new Line(productId, productId * 10, 1, bd(gia), bd(gia), null, VAT8);
    }

    @Test
    @DisplayName("10% rồi 5%: 5% tính trên phần còn lại (1.000.000 + 450.000), không cộng thẳng 15%")
    void noiTiepPhanTram() {
        KetQuaCongDon kq = ContractPricingCalculator.tinhCongDon(
                nhieuKm(List.of(dong(1, 10_000_000)), List.of(11L, 12L), null, null),
                List.of(KM10, KM5), null);

        assertThat(kq.giamKhuyenMai()).isEqualByComparingTo(bd(1_450_000));
        Breakdown t = kq.tong();
        assertThat(t.khuyenMai()).extracting(k -> k.giam())
                .containsExactly(bd(1_000_000), bd(450_000));
        assertThat(t.totalNet()).isEqualByComparingTo(bd(8_550_000));

        var dongs = kq.theoNguon();
        assertThat(dongs).hasSize(2);
        assertThat(dongs).extracting(Breakdown::promotionId).containsExactly(11L, 12L);
        assertThat(dongs.get(0).discountAmount().add(dongs.get(1).discountAmount()))
                .isEqualByComparingTo(t.discountAmount());
    }

    @Test
    @DisplayName("phần trăm áp trước số tiền cố định, bất kể thứ tự chọn")
    void phanTramTruocSoTien() {
        KetQuaCongDon kq = ContractPricingCalculator.tinhCongDon(
                nhieuKm(List.of(dong(1, 10_000_000)), List.of(13L, 11L), null, null),
                List.of(TRU500K, KM10), null);

        assertThat(kq.tong().khuyenMai()).extracting(k -> k.program().code())
                .containsExactly("KM10", "T500");
        assertThat(kq.giamKhuyenMai()).isEqualByComparingTo(bd(1_500_000));
    }

    @Test
    @DisplayName("mỗi chương trình chỉ trừ trên dòng thuộc phạm vi nó, nối tiếp trên phần còn lại")
    void noiTiepTheoPhamVi() {
        Program km10ChoSp1 = new Program(11L, "KM10", "Giảm 10% SP1", "percent",
                new BigDecimal("10"), List.of(1L));
        KetQuaCongDon kq = ContractPricingCalculator.tinhCongDon(
                nhieuKm(List.of(dong(1, 6_000_000), dong(2, 4_000_000)), List.of(11L, 12L), null, null),
                List.of(km10ChoSp1, KM5), null);

        // 10% × 6.000.000 = 600.000; còn 5.400.000 + 4.000.000 = 9.400.000 × 5% = 470.000
        assertThat(kq.tong().khuyenMai()).extracting(k -> k.giam())
                .containsExactly(bd(600_000), bd(470_000));
        assertThat(kq.giamKhuyenMai()).isEqualByComparingTo(bd(1_070_000));
    }

    @Test
    @DisplayName("nhiều KM + giảm tay: một dòng mỗi chương trình + một dòng giảm tay, cộng ra đúng tổng")
    void nhieuKmVaGiamTay() {
        KetQuaCongDon kq = ContractPricingCalculator.tinhCongDon(
                nhieuKm(List.of(dong(1, 10_000_000)), List.of(11L, 12L), 500_000L, "Khách quen"),
                List.of(KM10, KM5), null);

        var dongs = kq.theoNguon();
        assertThat(dongs).extracting(Breakdown::source)
                .containsExactly(DiscountSource.PROGRAM, DiscountSource.PROGRAM, DiscountSource.MANUAL);
        BigDecimal cong = dongs.stream().map(Breakdown::discountAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(cong).isEqualByComparingTo(kq.tong().discountAmount());
        assertThat(kq.tong().discountAmount()).isEqualByComparingTo(bd(1_950_000));
    }

    @Test
    @DisplayName("trần 30% trên TỔNG các khuyến mãi: 20% rồi 15% (2.000.000 + 1.200.000) vượt 3.000.000")
    void nhieuKmVuotTran() {
        Program km20 = new Program(14L, "KM20B", "Giảm 20%", "percent", new BigDecimal("20"), List.of());
        Program km15 = new Program(15L, "KM15", "Giảm 15%", "percent", new BigDecimal("15"), List.of());
        assertThatThrownBy(() -> ContractPricingCalculator.tinhCongDon(
                nhieuKm(List.of(dong(1, 10_000_000)), List.of(14L, 15L), null, null),
                List.of(km20, km15), null))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("vượt trần 30%");
    }

    @Test
    @DisplayName("một chương trình qua danh sách: con số và vân tay trùng đường promotionId cũ")
    void motKmQuaDanhSachTuongThich() {
        Line l = dong(1, 10_000_000);
        Request cu = new Request(7L, ContractType.NEW, List.of(l), DiscountSource.PROGRAM, 11L,
                null, null, true, false);
        Request moi = nhieuKm(List.of(l), List.of(11L), null, null);
        Breakdown a = ContractPricingCalculator.tinhCongDon(cu, KM10, null).tong();
        Breakdown b = ContractPricingCalculator.tinhCongDon(moi, List.of(KM10), null).tong();
        assertThat(b.fingerprint()).isEqualTo(a.fingerprint());
        assertThat(b.discountAmount()).isEqualByComparingTo(a.discountAmount());
        assertThat(ContractPricingCalculator.tinh(cu, KM10).fingerprint()).isEqualTo(a.fingerprint());
    }

    @Test
    @DisplayName("thiếu chương trình đã đọc so với danh sách id → 400")
    void thieuChuongTrinh() {
        assertThatThrownBy(() -> ContractPricingCalculator.tinhCongDon(
                nhieuKm(List.of(dong(1, 10_000_000)), List.of(11L, 12L), null, null),
                List.of(KM10), null))
                .isInstanceOf(ProblemException.class)
                .extracting(e -> ((ProblemException) e).getStatus())
                .isEqualTo(400);
    }
}
