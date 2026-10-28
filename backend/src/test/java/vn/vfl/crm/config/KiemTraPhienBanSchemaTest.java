package vn.vfl.crm.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KiemTraPhienBanSchemaTest {

    @Test
    @DisplayName("so phiên bản theo số: 9 < 41, 27 < 27.1 < 28")
    void soSanhTheoSo() {
        assertThat(KiemTraPhienBanSchema.soSanh(KiemTraPhienBanSchema.khoa("9"), KiemTraPhienBanSchema.khoa("41"))).isNegative();
        assertThat(KiemTraPhienBanSchema.soSanh(KiemTraPhienBanSchema.khoa("27"), KiemTraPhienBanSchema.khoa("27.1"))).isNegative();
        assertThat(KiemTraPhienBanSchema.soSanh(KiemTraPhienBanSchema.khoa("27.1"), KiemTraPhienBanSchema.khoa("28"))).isNegative();
        assertThat(KiemTraPhienBanSchema.soSanh(KiemTraPhienBanSchema.khoa("44"), KiemTraPhienBanSchema.khoa("44.0"))).isZero();
    }

    @Test
    @DisplayName("migration cao nhất đọc từ classpath, không theo thứ tự chữ")
    void migrationCaoNhat() throws Exception {
        String v = KiemTraPhienBanSchema.migrationCaoNhat().orElseThrow();
        assertThat(KiemTraPhienBanSchema.soSanh(KiemTraPhienBanSchema.khoa(v), KiemTraPhienBanSchema.khoa("44"))).isGreaterThanOrEqualTo(0);
    }
}
