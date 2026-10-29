package vn.vfl.crm.service.sales.contract.pdf;

import org.junit.jupiter.api.Test;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;

import java.time.OffsetDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** Ngày kết thúc in trên từng dòng hợp đồng: ngày bắt đầu hẹn + thời hạn gói + phần tặng. */
class NgayKetThucDongTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private static OrderItem dong(String batDau, int thang, int ngay, int tangThang, int tangNgay) {
        ProductVersion pv = new ProductVersion();
        pv.setDurationMonths(thang);
        pv.setDurationDays(ngay);
        OrderItem i = new OrderItem();
        i.setProductVersion(pv);
        i.setBonusMonths(tangThang);
        i.setBonusDays(tangNgay);
        i.setRequestedStartAt(batDau == null ? null : OffsetDateTime.parse(batDau));
        return i;
    }

    @Test
    void moiDongTinhTuNgayBatDauRieng() {
        // Mua cùng lúc: hội viên 12 tháng (tặng 1) từ 01/11, PT 3 tháng từ 15/11 — hai ngày kết thúc khác nhau.
        assertThat(HopDongPdfService.ngayKetThuc(dong("2026-11-01T00:00+07:00", 12, 0, 1, 0), VN))
                .isEqualTo("01/12/2027");
        assertThat(HopDongPdfService.ngayKetThuc(dong("2026-11-15T00:00+07:00", 3, 0, 0, 0), VN))
                .isEqualTo("15/02/2027");
    }

    @Test
    void ngayKhongCoOThangDichThiLuiVeCuoiThang() {
        assertThat(HopDongPdfService.ngayKetThuc(dong("2027-01-31T00:00+07:00", 1, 0, 0, 0), VN))
                .isEqualTo("28/02/2027");
        assertThat(HopDongPdfService.ngayKetThuc(dong("2026-11-01T00:00+07:00", 0, 30, 0, 7), VN))
                .isEqualTo("08/12/2026");
    }

    @Test
    void khongHenNgayHoacKhongCoThoiHanThiKhongIn() {
        assertThat(HopDongPdfService.ngayKetThuc(dong(null, 12, 0, 0, 0), VN)).isNull();
        assertThat(HopDongPdfService.ngayKetThuc(dong("2026-11-01T00:00+07:00", 0, 0, 0, 0), VN)).isNull();
    }
}
