package vn.vfl.crm.service.lichpt;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** Chu kỳ 3 tháng của suất F0 / FA hội viên, neo vào ngày thành hội viên (giờ CLB). */
class TapThuF0FaChuKyTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private static OffsetDateTime luc(String s) {
        return OffsetDateTime.parse(s + "T10:00+07:00");
    }

    @Test
    void chuKyDauTuNgayThanhHoiVien() {
        var ck = TapThuF0Fa.chuKy(luc("2026-10-15"), luc("2026-11-01"), VN);
        assertThat(ck.so()).isZero();
        assertThat(ck.tu().toLocalDate()).hasToString("2026-10-15");
        assertThat(ck.den().toLocalDate()).hasToString("2027-01-15");
    }

    @Test
    void sangChuKyMoiDungNgayTronBaThang() {
        assertThat(TapThuF0Fa.chuKy(luc("2026-10-15"), luc("2027-01-14"), VN).so()).isZero();
        var ck = TapThuF0Fa.chuKy(luc("2026-10-15"), luc("2027-01-15"), VN);
        assertThat(ck.so()).isEqualTo(1);
        assertThat(ck.tu().toLocalDate()).hasToString("2027-01-15");
        assertThat(ck.den().toLocalDate()).hasToString("2027-04-15");
    }

    @Test
    void ngayCuoiThangKhongTroi() {
        // 30/11 + 3 tháng = 28/02 (2027 không nhuận); 28/02 thuộc chu kỳ 2, 27/02 vẫn chu kỳ 1.
        assertThat(TapThuF0Fa.chuKy(luc("2026-11-30"), luc("2027-02-27"), VN).so()).isZero();
        assertThat(TapThuF0Fa.chuKy(luc("2026-11-30"), luc("2027-02-28"), VN).so()).isEqualTo(1);
        // Chu kỳ 3 tính lại từ mốc gốc (30/11 + 6 tháng = 30/05), không trôi theo 28/02.
        assertThat(TapThuF0Fa.chuKy(luc("2026-11-30"), luc("2027-05-30"), VN).tu().toLocalDate())
                .hasToString("2027-05-30");
    }

    @Test
    void truocMocLaChuKyDau() {
        assertThat(TapThuF0Fa.chuKy(luc("2026-10-15"), luc("2026-10-01"), VN).so()).isZero();
    }

    @Test
    void soCuaLoai() {
        assertThat(TapThuF0Fa.soCua("f0")).isEqualTo((short) 1);
        assertThat(TapThuF0Fa.soCua("FA")).isEqualTo((short) 2);
    }
}
