package vn.vfl.crm.service.sales.pricing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Line;
import vn.vfl.crm.service.sales.pricing.ContractPricing.LineBreakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Program;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Request;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Các luật về tiền của hợp đồng, viết theo bộ ca nghiệm thu bắt buộc (§9: Discount,
 * Discount race, Discount bypass, Đối soát).
 *
 * <p>Mỗi ca kiểm một luật có hậu quả thật — trần bị vượt, thuế tách sai, tổng dòng không khớp
 * tổng hợp đồng — chứ không kiểm getter.
 */
class ContractPricingCalculatorTest {

    private static final BigDecimal VAT8 = new BigDecimal("0.08");

    private static Line dong(long list, long unit, int qty) {
        return new Line(1L, 10L, qty, bd(list), bd(unit), null, VAT8);
    }

    private static Line dong(long productId, long list, long unit, int qty) {
        return new Line(productId, 10L + productId, qty, bd(list), bd(unit), null, VAT8);
    }

    private static BigDecimal bd(long v) {
        return new BigDecimal(v).setScale(2);
    }

    private static Request req(DiscountSource source, Long promotionId, BigDecimal manual,
                               String reason, boolean mayManual, Line... lines) {
        return new Request(7L, ContractType.NEW, List.of(lines), source, promotionId,
                manual, reason, mayManual, false);
    }

    private static Request khongGiam(Line... lines) {
        return req(DiscountSource.NONE, null, null, null, false, lines);
    }

    // ════════════════════════════════════════════════════════════════════
    // Trần 30%
    // ════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Trần 30% trên giá trị hợp đồng trước giảm")
    class Cap {

        /** Ví dụ trong yêu cầu: base 20.000.000, giảm 6.000.000 hợp lệ. */
        @Test
        void dungTranThiQua() {
            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(6_000_000), "Khách cũ giới thiệu", true,
                            dong(20_000_000, 20_000_000, 1)),
                    null);

            assertThat(b.baseAmount()).isEqualByComparingTo(bd(20_000_000));
            assertThat(b.capAmount()).isEqualByComparingTo(bd(6_000_000));
            assertThat(b.discountAmount()).isEqualByComparingTo(bd(6_000_000));
            assertThat(b.effectiveRate()).isEqualByComparingTo(new BigDecimal("0.300000"));
            // QĐ1: trần và khoản giảm trên giá chưa VAT; VAT 8% cộng sau giảm.
            assertThat(b.totalNet()).isEqualByComparingTo(bd(14_000_000));
            assertThat(b.totalTax()).isEqualByComparingTo(bd(1_120_000));
            assertThat(b.totalGross()).isEqualByComparingTo(bd(15_120_000));
        }

        /** Một đồng quá trần là quá trần. VND nguyên đồng nên "6.000.001" có nghĩa. */
        @Test
        void quaTranMotDongThiTuChoi() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(6_000_001), "Khách cũ giới thiệu", true,
                            dong(20_000_000, 20_000_000, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("vượt trần 30%");
        }

        @Test
        void khongQuyenNaoVuotDuocTran() {
            // mayDiscountManually = true là quyền NHẬP, không phải quyền vượt trần.
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(10_000_000), "Giám đốc duyệt", true,
                            dong(20_000_000, 20_000_000, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("vượt trần 30%");
        }

        @Test
        void giamAmBiTuChoi() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(-1_000_000), "Âm", true,
                            dong(20_000_000, 20_000_000, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("Số tiền giảm");
        }

        /** Base 0: không chia để tính %, và không im lặng cho qua khoản giảm. */
        @Test
        void baseBangKhongThiKhongApDuocGiam() {
            Breakdown b = ContractPricingCalculator.tinh(khongGiam(dong(0, 0, 1)), null);
            assertThat(b.baseAmount()).isEqualByComparingTo(bd(0));
            assertThat(b.effectiveRate()).isEqualByComparingTo(BigDecimal.ZERO);

            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(1), "Gói tặng", true, dong(0, 0, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("bằng 0");
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Chống lách trần
    // ════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Không lách được trần bằng đường khác")
    class ChongLach {

        /**
         * Hạ đơn giá 20% rồi xin giảm thêm 30%: tổng 50% phải bị chặn.
         *
         * <p>Đây là ca quan trọng nhất của cả lớp. Nếu base tính theo đơn giá đã hạ
         * (16.000.000) thì trần thành 4.800.000 và khoản 4.800.000 sẽ "hợp lệ" — tổng thực
         * giảm 8.800.000 = 44%. Base phải lấy theo giá NIÊM YẾT.
         */
        @Test
        void haDonGiaRoiVanGiamThemBiChan() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(4_800_000), "Giảm thêm", true,
                            dong(20_000_000, 16_000_000, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("vượt trần 30%");
        }

        @Test
        void haDonGiaTinhVaoTongGiam() {
            Breakdown b = ContractPricingCalculator.tinh(
                    khongGiam(dong(20_000_000, 16_000_000, 1)), null);

            assertThat(b.baseAmount()).isEqualByComparingTo(bd(20_000_000));
            assertThat(b.lineDiscount()).isEqualByComparingTo(bd(4_000_000));
            assertThat(b.discountAmount()).isEqualByComparingTo(bd(4_000_000));
            assertThat(b.effectiveRate()).isEqualByComparingTo(new BigDecimal("0.200000"));
        }

        /** Hạ đơn giá quá 30% tự nó đã vượt trần, không cần thêm nguồn nào. */
        @Test
        void chiHaDonGiaQua30PhanTramCungBiChan() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    khongGiam(dong(20_000_000, 13_000_000, 1)), null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("vượt trần 30%");
        }

        /**
         * Giảm từng dòng rồi giảm tổng: mọi cấp chảy về một con số.
         *
         * <p>base 20.000.000 → trần 6.000.000. Hai dòng hạ giá 2.000.000 mỗi dòng đã chiếm
         * 4.000.000, nên chỉ còn 2.000.000 dư địa. Đúng 2.000.000 thì qua; thêm một đồng thì
         * không.
         */
        @Test
        void giamTungDongCongGiamTongDungChungTran() {
            Breakdown vua = ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(2_000_000), "Giảm tổng", true,
                            dong(1L, 10_000_000, 8_000_000, 1),
                            dong(2L, 10_000_000, 8_000_000, 1)),
                    null);
            assertThat(vua.lineDiscount()).isEqualByComparingTo(bd(4_000_000));
            assertThat(vua.discountAmount()).isEqualByComparingTo(bd(6_000_000));
            assertThat(vua.capAmount()).isEqualByComparingTo(bd(6_000_000));

            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(2_000_001), "Giảm tổng", true,
                            dong(1L, 10_000_000, 8_000_000, 1),
                            dong(2L, 10_000_000, 8_000_000, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("vượt trần 30%");
        }

        /** D09: gửi cả chương trình lẫn số tiền nhập tay → từ chối, không cộng dồn. */
        @Test
        void haiNguonGiamCungLucBiTuChoi() {
            Request r = new Request(7L, ContractType.NEW,
                    List.of(dong(20_000_000, 20_000_000, 1)),
                    DiscountSource.MANUAL, 99L, bd(1_000_000), "Lý do", true, false);

            assertThatThrownBy(() -> ContractPricingCalculator.tinh(r, null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("một nguồn giảm");
        }

        @Test
        void nguonNONEKhongDuocGuiKemSoTien() {
            Request r = new Request(7L, ContractType.NEW,
                    List.of(dong(20_000_000, 20_000_000, 1)),
                    DiscountSource.NONE, null, bd(1_000_000), null, true, false);

            assertThatThrownBy(() -> ContractPricingCalculator.tinh(r, null))
                    .isInstanceOf(ProblemException.class);
        }

        /** Bán TRÊN giá niêm yết không được thành khoản giảm âm. */
        @Test
        void banTrenGiaNiemYetKhongSinhGiamAm() {
            Breakdown b = ContractPricingCalculator.tinh(
                    khongGiam(dong(10_000_000, 12_000_000, 1)), null);

            assertThat(b.lineDiscount()).isEqualByComparingTo(bd(0));
            assertThat(b.baseAmount()).isEqualByComparingTo(bd(12_000_000));
            assertThat(b.totalNet()).isEqualByComparingTo(bd(12_000_000));
            assertThat(b.totalGross()).isEqualByComparingTo(bd(12_960_000));
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Quyền và lý do
    // ════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Giảm nhập tay cần quyền và lý do")
    class NhapTay {

        @Test
        void thieuQuyenThiTuChoi() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(1_000_000), "Lý do", false,
                            dong(20_000_000, 20_000_000, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("CONTRACT_DISCOUNT_MANUAL");
        }

        @Test
        void thieuLyDoThiTuChoi() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(1_000_000), "   ", true,
                            dong(20_000_000, 20_000_000, 1)),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("lý do");
        }

        @Test
        void lyDoDuocGiuTrongKetQua() {
            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(1_000_000), "Khách VIP tái tục", true,
                            dong(20_000_000, 20_000_000, 1)),
                    null);
            assertThat(b.manualReason()).isEqualTo("Khách VIP tái tục");
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Chương trình khuyến mãi
    // ════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Chương trình chỉ tính trên dòng đủ điều kiện, trần vẫn của cả hợp đồng")
    class ChuongTrinh {

        private final Program giam20PhanTramChoSanPham1 = new Program(
                5L, "KM20", "Giảm 20% gói A", "percent", new BigDecimal("20"), List.of(1L));

        @Test
        void phanTramChiTinhTrenPhamVi() {
            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.PROGRAM, 5L, null, null, false,
                            dong(1L, 10_000_000, 10_000_000, 1),
                            dong(2L, 10_000_000, 10_000_000, 1)),
                    giam20PhanTramChoSanPham1);

            assertThat(b.baseAmount()).isEqualByComparingTo(bd(20_000_000));
            assertThat(b.eligibleBase()).isEqualByComparingTo(bd(10_000_000));
            // 20% của 10 triệu trong phạm vi, không phải 20% của 20 triệu.
            assertThat(b.sourceDiscount()).isEqualByComparingTo(bd(2_000_000));
            assertThat(b.promotionCode()).isEqualTo("KM20");
        }

        /** Chương trình hợp lệ theo phạm vi vẫn phải nằm trong trần của TOÀN hợp đồng. */
        @Test
        void chuongTrinhVuotTranHopDongBiChan() {
            Program nua = new Program(6L, "KM50", "Giảm 50%", "percent",
                    new BigDecimal("50"), List.of(1L));

            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    req(DiscountSource.PROGRAM, 6L, null, null, false,
                            dong(1L, 20_000_000, 20_000_000, 1)),
                    nua))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("vượt trần 30%");
        }

        @Test
        void khongDongNaoTrongPhamViThiGiamBangKhong() {
            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.PROGRAM, 5L, null, null, false,
                            dong(2L, 10_000_000, 10_000_000, 1)),
                    giam20PhanTramChoSanPham1);

            assertThat(b.eligibleBase()).isEqualByComparingTo(bd(0));
            assertThat(b.sourceDiscount()).isEqualByComparingTo(bd(0));
            assertThat(b.notes()).anySatisfy(n -> assertThat(n).contains("KM20"));
        }

        @Test
        void soTienCoDinhKhongVuotQuaPhamViCuaChinhNo() {
            Program coDinh = new Program(8L, "KM-FIX", "Giảm 3 triệu", "amount",
                    bd(3_000_000), List.of(1L));

            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.PROGRAM, 8L, null, null, false,
                            dong(1L, 2_000_000, 2_000_000, 1),
                            dong(2L, 20_000_000, 20_000_000, 1)),
                    coDinh);

            // Phạm vi chỉ có 2 triệu nên không giảm được 3 triệu.
            assertThat(b.sourceDiscount()).isEqualByComparingTo(bd(2_000_000));
        }

        @Test
        void phamViRongApChoMoiSanPham() {
            Program moiSanPham = new Program(9L, "KM-ALL", "Giảm 10%", "percent",
                    new BigDecimal("10"), List.of());

            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.PROGRAM, 9L, null, null, false,
                            dong(1L, 10_000_000, 10_000_000, 1),
                            dong(2L, 10_000_000, 10_000_000, 1)),
                    moiSanPham);

            assertThat(b.eligibleBase()).isEqualByComparingTo(bd(20_000_000));
            assertThat(b.sourceDiscount()).isEqualByComparingTo(bd(2_000_000));
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Đối soát: phân bổ, làm tròn, thuế
    // ════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Tổng dòng khớp tổng hợp đồng, VAT cộng thêm theo dòng (QĐ1)")
    class DoiSoat {

        @Test
        void tongDongLuonKhopTongHopDong() {
            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(1_000_000), "Chia lẻ", true,
                            dong(1L, 3_333_333, 3_333_333, 1),
                            dong(2L, 3_333_333, 3_333_333, 1),
                            dong(3L, 3_333_334, 3_333_334, 1)),
                    null);

            BigDecimal tongDong = b.lines().stream()
                    .map(LineBreakdown::grossAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(tongDong).isEqualByComparingTo(b.totalGross());

            BigDecimal tongPhanBo = b.lines().stream()
                    .map(LineBreakdown::allocatedDiscount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(tongPhanBo).isEqualByComparingTo(b.sourceDiscount());

            assertThat(b.totalNet()).isEqualByComparingTo(bd(9_000_000));
            // Thuế làm tròn THEO DÒNG rồi cộng: Σ thuế dòng ≡ tổng thuế, tổng = net + thuế.
            BigDecimal tongThue = b.lines().stream()
                    .map(LineBreakdown::taxAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(tongThue).isEqualByComparingTo(b.totalTax());
            assertThat(b.totalGross()).isEqualByComparingTo(b.totalNet().add(b.totalTax()));
        }

        /**
         * AC-020 (SRS v2.1, QĐ1): giá niêm yết CHƯA VAT, VAT cộng thêm.
         *
         * <p>Niêm yết 10.000.000, thuế 8%, không giảm → số phải trả 10.800.000, thuế lưu 800.000.
         * Ràng buộc {@code ck_order_items_6} đòi gross = net + tax.
         */
        @Test
        void ac020GiaChuaVatCongThueKhiTinhTien() {
            Breakdown b = ContractPricingCalculator.tinh(
                    khongGiam(dong(10_000_000, 10_000_000, 1)), null);

            assertThat(b.totalNet()).isEqualByComparingTo(bd(10_000_000));
            assertThat(b.totalTax()).isEqualByComparingTo(bd(800_000));
            assertThat(b.totalGross()).isEqualByComparingTo(bd(10_800_000));
        }

        /** PAY-02: thuế tính trên tiền SAU giảm, không trên giá niêm yết. */
        @Test
        void thueTinhSauGiam() {
            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(2_000_000), "Khách cũ", true,
                            dong(10_000_000, 10_000_000, 1)),
                    null);

            assertThat(b.totalNet()).isEqualByComparingTo(bd(8_000_000));
            assertThat(b.totalTax()).isEqualByComparingTo(bd(640_000));
            assertThat(b.totalGross()).isEqualByComparingTo(bd(8_640_000));
        }

        /** Làm tròn tới đồng: 1.234.567 × 8% = 98.765,36 → 98.765. */
        @Test
        void thueLamTronToiDong() {
            Breakdown b = ContractPricingCalculator.tinh(
                    khongGiam(dong(1_234_567, 1_234_567, 1)), null);

            assertThat(b.totalTax()).isEqualByComparingTo(bd(98_765));
            assertThat(b.totalGross()).isEqualByComparingTo(bd(1_333_332));
        }

        @Test
        void tungDongCungThoaGrossBangNetCongThue() {
            Breakdown b = ContractPricingCalculator.tinh(
                    req(DiscountSource.MANUAL, null, bd(1_234_567), "Số lẻ", true,
                            dong(1L, 5_000_000, 5_000_000, 2),
                            dong(2L, 7_777_777, 7_777_777, 1)),
                    null);

            for (LineBreakdown l : b.lines()) {
                assertThat(l.netAmount().add(l.taxAmount()))
                        .as("dòng %d: gross = net + tax", l.lineNo())
                        .isEqualByComparingTo(l.grossAmount());
            }
        }

        @Test
        void thueSuatKhongThiThueBangKhong() {
            Line mienThue = new Line(1L, 10L, 1, bd(5_000_000), bd(5_000_000), null, BigDecimal.ZERO);
            Breakdown b = ContractPricingCalculator.tinh(khongGiam(mienThue), null);

            assertThat(b.totalTax()).isEqualByComparingTo(bd(0));
            assertThat(b.totalNet()).isEqualByComparingTo(bd(5_000_000));
        }

        @Test
        void soLuongLonHonMotTinhDungBase() {
            Breakdown b = ContractPricingCalculator.tinh(
                    khongGiam(dong(2_000_000, 2_000_000, 3)), null);
            assertThat(b.baseAmount()).isEqualByComparingTo(bd(6_000_000));
        }

        @Test
        void soLuongKhongHopLeBiChan() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    khongGiam(dong(2_000_000, 2_000_000, 0)), null))
                    .isInstanceOf(ProblemException.class);
        }

        @Test
        void hopDongKhongDongNaoBiChan() {
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    new Request(7L, ContractType.NEW, List.of(), DiscountSource.NONE,
                            null, null, null, false, false),
                    null))
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("ít nhất một dòng");
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Fingerprint: phát hiện preview đã cũ
    // ════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Fingerprint đổi khi input hoặc kết quả đổi")
    class Fingerprint {

        @Test
        void cungInputChoCungFingerprint() {
            Breakdown a = ContractPricingCalculator.tinh(
                    khongGiam(dong(10_000_000, 10_000_000, 1)), null);
            Breakdown b = ContractPricingCalculator.tinh(
                    khongGiam(dong(10_000_000, 10_000_000, 1)), null);
            assertThat(a.fingerprint()).isEqualTo(b.fingerprint()).isNotEmpty();
        }

        @Test
        void boMotDongThiFingerprintDoi() {
            Breakdown hai = ContractPricingCalculator.tinh(
                    khongGiam(dong(1L, 10_000_000, 10_000_000, 1),
                            dong(2L, 10_000_000, 10_000_000, 1)), null);
            Breakdown mot = ContractPricingCalculator.tinh(
                    khongGiam(dong(1L, 10_000_000, 10_000_000, 1)), null);
            assertThat(hai.fingerprint()).isNotEqualTo(mot.fingerprint());
        }

        @Test
        void doiSoLuongThiFingerprintDoi() {
            Breakdown mot = ContractPricingCalculator.tinh(
                    khongGiam(dong(10_000_000, 10_000_000, 1)), null);
            Breakdown hai = ContractPricingCalculator.tinh(
                    khongGiam(dong(10_000_000, 10_000_000, 2)), null);
            assertThat(mot.fingerprint()).isNotEqualTo(hai.fingerprint());
        }

        /**
         * Chương trình bị sửa giữa preview và confirm: input giống hệt, kết quả khác, và
         * fingerprint phải phát hiện ra. Đây là lý do hàm băm lấy cả kết quả.
         */
        @Test
        void suaChuongTrinhGiuaPreviewVaConfirmThiFingerprintDoi() {
            Program truoc = new Program(5L, "KM", "Giảm 10%", "percent",
                    new BigDecimal("10"), List.of(1L));
            Program sau = new Program(5L, "KM", "Giảm 20%", "percent",
                    new BigDecimal("20"), List.of(1L));

            Request r = req(DiscountSource.PROGRAM, 5L, null, null, false,
                    dong(1L, 10_000_000, 10_000_000, 1));

            Breakdown a = ContractPricingCalculator.tinh(r, truoc);
            Breakdown b = ContractPricingCalculator.tinh(r, sau);

            assertThat(a.fingerprint()).isNotEqualTo(b.fingerprint());
            assertThat(a.discountAmount()).isEqualByComparingTo(bd(1_000_000));
            assertThat(b.discountAmount()).isEqualByComparingTo(bd(2_000_000));
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Giá sàn
    // ════════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Giá sàn là điều kiện THÊM, không thay trần hợp đồng")
    class GiaSan {

        @Test
        void duoiGiaSanMaKhongCoQuyenDuyetThiChan() {
            Line l = new Line(1L, 10L, 1, bd(10_000_000), bd(8_000_000), bd(9_000_000), VAT8);
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    new Request(7L, ContractType.NEW, List.of(l), DiscountSource.NONE,
                            null, null, null, false, false),
                    null))
                    .isInstanceOf(ProblemException.class)
                    // Lỗi gắn vào ĐÚNG dòng, không chỉ là một câu chung: form phải tô được ô.
                    .satisfies(e -> assertThat(((ProblemException) e).getErrors())
                            .hasEntrySatisfying("dong[0]",
                                    msgs -> assertThat(msgs).anySatisfy(
                                            m -> assertThat(m).contains("giá sàn"))));
        }

        @Test
        void coQuyenDuyetThiQuaNhungVanChiuTran() {
            Line l = new Line(1L, 10L, 1, bd(10_000_000), bd(6_000_000), bd(9_000_000), VAT8);
            assertThatThrownBy(() -> ContractPricingCalculator.tinh(
                    new Request(7L, ContractType.NEW, List.of(l), DiscountSource.NONE,
                            null, null, null, false, true),
                    null))
                    .as("duyệt phá sàn không miễn trần 30%")
                    .isInstanceOf(ProblemException.class)
                    .hasMessageContaining("vượt trần 30%");
        }

        @Test
        void duoiGiaSanTrongTranVaCoQuyenThiQua() {
            Line l = new Line(1L, 10L, 1, bd(10_000_000), bd(8_000_000), bd(9_000_000), VAT8);
            Breakdown b = ContractPricingCalculator.tinh(
                    new Request(7L, ContractType.NEW, List.of(l), DiscountSource.NONE,
                            null, null, null, false, true),
                    null);
            assertThat(b.discountAmount()).isEqualByComparingTo(bd(2_000_000));
        }
    }
}
