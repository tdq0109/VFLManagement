package vn.vfl.crm.service.membership;

import org.junit.jupiter.api.Test;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Hạn dùng gói: gói PT mỗi buổi 4 ngày (kể cả buổi tặng); gói khác theo tháng / ngày của phiên bản. */
class HanDungGoiTest {

    private static OrderItem dong(String loai, int thang, int ngay, int tangThang, int tangNgay, int tangBuoi) {
        Product p = new Product();
        p.setProductType(loai);
        ProductVersion pv = new ProductVersion();
        pv.setProduct(p);
        pv.setDurationMonths(thang);
        pv.setDurationDays(ngay);
        OrderItem i = new OrderItem();
        i.setProductVersion(pv);
        i.setBonusMonths(tangThang);
        i.setBonusDays(tangNgay);
        i.setBonusSessions(tangBuoi);
        return i;
    }

    @Test
    void moiBuoiPtBonNgay() {
        assertThat(HanDungGoi.ngayTheoBuoi(1)).isEqualTo(4);
        assertThat(HanDungGoi.ngayTheoBuoi(12)).isEqualTo(48);
        assertThat(HanDungGoi.ngayTheoBuoi(8)).isEqualTo(32);
        assertThat(HanDungGoi.ngayTheoBuoi(null)).isZero();
        assertThat(HanDungGoi.ngayTheoBuoi(0)).isZero();
    }

    @Test
    void goiPt12BuoiHetHanSau48Ngay() {
        // Phiên bản giá gói PT 12 buổi mang 48 ngày (màn Sản phẩm / V50 ghi).
        var th = HanDungGoi.cuaDong(dong("pt_package", 0, 48, 0, 0, 0));
        assertThat(th.ketThuc(OffsetDateTime.parse("2026-10-31T00:00+07:00")))
                .isEqualTo(OffsetDateTime.parse("2026-12-18T00:00+07:00"));
    }

    @Test
    void buoiPtTangCongThemBonNgayMoiBuoi() {
        // 12 buổi + tặng 2 buổi = 14 buổi = 56 ngày.
        var th = HanDungGoi.cuaDong(dong("pt_package", 0, 48, 0, 0, 2));
        assertThat(th.ngay()).isEqualTo(56);
        assertThat(HanDungGoi.ngayTuBuoiTang(dong("pt_package", 0, 48, 0, 0, 2))).isEqualTo(8);
    }

    @Test
    void thangNgayTangVanCongNhuCu() {
        var th = HanDungGoi.cuaDong(dong("pt_package", 0, 48, 1, 3, 0));
        assertThat(th.thang()).isEqualTo(1);
        assertThat(th.ngay()).isEqualTo(51);
    }

    @Test
    void goiKhacKhongNhanNgayTuBuoiTang() {
        // bonus_sessions trên dòng hội viên không có sổ buổi PT → không đổi hạn.
        var th = HanDungGoi.cuaDong(dong("membership", 12, 0, 0, 0, 2));
        assertThat(th.thang()).isEqualTo(12);
        assertThat(th.ngay()).isZero();
    }

    @Test
    void goiPtChuaKhaiSoBuoiThiKhongCoThoiHan() {
        assertThat(HanDungGoi.cuaDong(dong("pt_package", 0, 0, 0, 0, 0)).coThoiHan()).isFalse();
    }
}
