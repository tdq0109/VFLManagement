package vn.vfl.crm.service.customer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.exception.ProblemException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Phần luật thuần của hồ sơ khách SRS v1.0 (SYS-06/08/10). Không cần DB. */
class HoSoKhachServiceTest {

    @Test
    @DisplayName("SYS-10: SĐT che giữ 3 số đầu và 2 số cuối")
    void cheSdt() {
        assertThat(HoSoKhachService.cheSdt("0901234567")).isEqualTo("090*****67");
        assertThat(HoSoKhachService.cheSdt("12345")).isEqualTo("*****");
        assertThat(HoSoKhachService.cheSdt(null)).isNull();
    }

    @Test
    @DisplayName("SĐT chuẩn hoá: bỏ khoảng trắng, chấm, gạch; rỗng thành null")
    void chuanHoaSdt() {
        assertThat(HoSoKhachService.chuanHoaSdt(" 090.123-4567 ")).isEqualTo("0901234567");
        assertThat(HoSoKhachService.chuanHoaSdt("  ")).isNull();
    }

    @Test
    @DisplayName("AC-006: đổi SĐT đang có mà không có lý do → REASON_REQUIRED")
    void doiSdtCanLyDo() {
        Map<String, Object[]> doi = new LinkedHashMap<>();
        doi.put("SĐT", new Object[]{"0901234567", "0907654321"});
        assertThatThrownBy(() -> HoSoKhachService.kiemTraLyDo(doi, " ", "lyDo"))
                .isInstanceOfSatisfying(ProblemException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("REASON_REQUIRED");
                    assertThat(e.getErrors()).containsKey("lyDo");
                });
        assertThatCode(() -> HoSoKhachService.kiemTraLyDo(doi, "Khách đổi số", "lyDo")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("điền ô đang trống, hoặc giữ nguyên giá trị, thì không cần lý do")
    void dienOTrongKhongCanLyDo() {
        Map<String, Object[]> doi = new LinkedHashMap<>();
        doi.put("SĐT", new Object[]{null, "0907654321"});
        doi.put("email", new Object[]{"", "a@b.vn"});
        doi.put("địa chỉ", new Object[]{"Q1", "Q1"});
        assertThatCode(() -> HoSoKhachService.kiemTraLyDo(doi, null, "lyDo")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("SYS-08: tuổi tính theo ngày Việt Nam; dưới 18 khi biết ngày sinh")
    void tuoi() {
        LocalDate homNay = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        assertThat(HoSoKhachService.tuoi(homNay.minusYears(18))).isEqualTo(18);
        assertThat(HoSoKhachService.tuoi(homNay.minusYears(18).plusDays(1))).isEqualTo(17);
        assertThat(HoSoKhachService.tuoi(null)).isNull();

        Customer be = new Customer();
        be.setDateOfBirth(homNay.minusYears(12));
        assertThat(HoSoKhachService.duoi18(be)).isTrue();
        Customer khongRo = new Customer();
        assertThat(HoSoKhachService.duoi18(khongRo)).isFalse();
    }
}
