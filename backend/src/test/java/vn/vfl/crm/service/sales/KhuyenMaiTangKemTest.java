package vn.vfl.crm.service.sales;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;
import vn.vfl.crm.service.sales.pricing.ContractPricing.KetQuaCongDon;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Line;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Program;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Request;
import vn.vfl.crm.service.sales.pricing.ContractPricingCalculator;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V48 — khuyến mãi dạng tặng kèm (phản hồi 30/10/2026): tặng tháng / buổi PT / vật phẩm.
 */
class KhuyenMaiTangKemTest {

    private static final BigDecimal VAT8 = new BigDecimal("0.08");

    private static BigDecimal bd(long v) {
        return new BigDecimal(v).setScale(2);
    }

    private static ProductVersion pv(long productId, String loai) {
        Product p = new Product();
        p.setId(productId);
        p.setProductType(loai);
        ProductVersion v = new ProductVersion();
        v.setProduct(p);
        return v;
    }

    /** Chỉ tặng kèm: 1 tháng, 2 buổi, 1 áo — áp cho sản phẩm 1 và 2. */
    private static final Program TANG = new Program(9L, "TANG12", "Mua 12 tặng 1", "gift",
            BigDecimal.ZERO, List.of(1L, 2L), 1, 2, "1 áo VFL");

    @Test
    @DisplayName("Chương trình chỉ tặng kèm không giảm tiền: tổng hợp đồng giữ nguyên giá niêm yết + VAT")
    void tangKemKhongGiamTien() {
        Line l = new Line(1L, 10L, 1, bd(12_000_000), bd(12_000_000), null, VAT8);
        Request req = new Request(7L, ContractType.NEW, List.of(l), DiscountSource.PROGRAM, 9L,
                null, null, false, false);

        KetQuaCongDon kq = ContractPricingCalculator.tinhCongDon(req, TANG, null);

        assertThat(kq.giamKhuyenMai()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(kq.tong().discountAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(kq.tong().totalGross()).isEqualByComparingTo(bd(12_960_000));
        assertThat(kq.tong().promotionKind()).isEqualTo("gift");
    }

    @Test
    @DisplayName("Gói PT trong phạm vi: nhận cả tháng lẫn buổi tặng, và vật phẩm ở dòng đầu")
    void goiPtNhanThangVaBuoi() {
        OrderService.QuaDong qua = OrderService.quaChoDong(TANG, pv(1L, "pt_package"), true);

        assertThat(qua.thang()).isEqualTo(1);
        assertThat(qua.buoi()).isEqualTo(2);
        assertThat(qua.vatPham()).isEqualTo("Tặng kèm (TANG12): 1 áo VFL");
    }

    @Test
    @DisplayName("Thẻ hội viên: nhận tháng, KHÔNG nhận buổi PT (không có sổ buổi để cộng)")
    void theHoiVienChiNhanThang() {
        OrderService.QuaDong qua = OrderService.quaChoDong(TANG, pv(2L, "membership"), false);

        assertThat(qua.thang()).isEqualTo(1);
        assertThat(qua.buoi()).isZero();
        assertThat(qua.vatPham()).as("vật phẩm đã ghi ở dòng trước").isNull();
    }

    @Test
    @DisplayName("Gift days go to membership and PT packages, never to retail products")
    void giftDaysOnPackagesOnly() {
        Program days = new Program(11L, "NGAY15", "Tặng 15 ngày", "gift", BigDecimal.ZERO, List.of(),
                0, 0, null, 15);

        assertThat(days.coQuaTang()).isTrue();
        assertThat(OrderService.quaChoDong(days, pv(1L, "membership"), true).ngay()).isEqualTo(15);
        assertThat(OrderService.quaChoDong(days, pv(2L, "pt_package"), true).ngay()).isEqualTo(15);
        assertThat(OrderService.quaChoDong(days, pv(3L, "retail"), true).ngay()).isZero();
    }

    @Test
    @DisplayName("Sản phẩm ngoài phạm vi chương trình không nhận quà")
    void ngoaiPhamVi() {
        OrderService.QuaDong qua = OrderService.quaChoDong(TANG, pv(3L, "pt_package"), true);

        assertThat(qua).isEqualTo(OrderService.QuaDong.KHONG);
    }

    @Test
    @DisplayName("Chương trình giảm tiền cũ (không quà) không đổi dòng đơn")
    void chuongTrinhGiamTienKhongQua() {
        Program km = new Program(5L, "KM20", "Giảm 20%", "percent", new BigDecimal("20"), List.of());

        assertThat(km.coQuaTang()).isFalse();
        assertThat(OrderService.quaChoDong(km, pv(1L, "membership"), true)).isEqualTo(OrderService.QuaDong.KHONG);
    }
}
