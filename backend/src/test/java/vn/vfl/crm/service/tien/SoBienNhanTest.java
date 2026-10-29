package vn.vfl.crm.service.tien;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.ProblemException;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Số biên nhận BN-<CLB>-0001 và ảnh bill (phản hồi 29/10) — phần không cần DB. */
class SoBienNhanTest {

    @Test
    @DisplayName("Số gõ tay: nhận số trần, BN-số, BN-<CLB>-số (không phân biệt hoa thường), chuẩn hoá 4 chữ số")
    void docSoHopLe() {
        assertThat(PhieuThuGhi.docSo("12", "WESTBAY").so()).isEqualTo("BN-WESTBAY-0012");
        assertThat(PhieuThuGhi.docSo("0012", "WESTBAY").seq()).isEqualTo(12L);
        assertThat(PhieuThuGhi.docSo("BN-12", "WESTBAY").so()).isEqualTo("BN-WESTBAY-0012");
        assertThat(PhieuThuGhi.docSo(" bn-westbay-000012 ", "WESTBAY").so()).isEqualTo("BN-WESTBAY-0012");
        assertThat(PhieuThuGhi.docSo("12345", "LAKE").so()).isEqualTo("BN-LAKE-12345");
        assertThat(PhieuThuGhi.docSo("7", "t991-b1").so()).isEqualTo("BN-t991-b1-0007");
    }

    @Test
    @DisplayName("Số gõ tay sai mẫu / sai CLB / bằng 0 / quá 6 chữ số → báo lỗi, không đoán")
    void docSoSai() {
        assertThat(PhieuThuGhi.docSo("GD-WESTBAY-000012", "WESTBAY").loi()).isNotNull();
        assertThat(PhieuThuGhi.docSo("abc", "WESTBAY").loi()).isNotNull();
        assertThat(PhieuThuGhi.docSo("12a", "WESTBAY").loi()).isNotNull();
        assertThat(PhieuThuGhi.docSo("BN-LAKE-0012", "WESTBAY").loi()).contains("WESTBAY");
        assertThat(PhieuThuGhi.docSo("0", "WESTBAY").loi()).isNotNull();
        assertThat(PhieuThuGhi.docSo("1234567", "WESTBAY").loi()).isNotNull();
        assertThat(PhieuThuGhi.docSo("", "WESTBAY").loi()).isNotNull();
    }

    @Test
    @DisplayName("Biên nhận của khoản trong phiếu BN- mang số phiếu; phiếu nhiều khoản thêm /thứ tự; phiếu GD- cũ thì không")
    void soBienNhanTheoPhieu() {
        assertThat(BienNhanService.soTheoPhieu("BN-LAKE-0003", 1L, 1L)).isEqualTo("BN-LAKE-0003");
        assertThat(BienNhanService.soTheoPhieu("BN-LAKE-0003", 2L, 2L)).isEqualTo("BN-LAKE-0003/2");
        assertThat(BienNhanService.soTheoPhieu("GD-LAKE-000003", 1L, 1L)).isNull();
        assertThat(BienNhanService.soTheoPhieu(null, 0L, 0L)).isNull();
    }

    @Test
    @DisplayName("Ảnh bill: nhận JPEG/PNG theo chữ ký tệp, chặn tệp khác dù khai image/*")
    void anhBill() {
        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");
        var a = AnhBillPhieuThu.doc("data:image/png;base64," + Base64.getEncoder().encodeToString(png));
        assertThat(a.loai()).isEqualTo("image/png");
        assertThat(AnhBillPhieuThu.doc(null)).isNull();
        assertThat(AnhBillPhieuThu.doc("  ")).isNull();
        String gia = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString("<svg onload=x>".getBytes());
        assertThatThrownBy(() -> AnhBillPhieuThu.doc(gia)).isInstanceOf(ProblemException.class);
        assertThatThrownBy(() -> AnhBillPhieuThu.doc("khong-phai-data-url")).isInstanceOf(ProblemException.class);
        assertThatThrownBy(() -> AnhBillPhieuThu.doc("data:image/png;base64,@@@")).isInstanceOf(ProblemException.class);
    }
}
