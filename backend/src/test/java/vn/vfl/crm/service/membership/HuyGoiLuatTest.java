package vn.vfl.crm.service.membership;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Luật huỷ gói dùng chung lúc lập và lúc áp dụng (MEM-10, PTP-09 — đợt C). */
class HuyGoiLuatTest {

    @Test
    @DisplayName("MEM-10: Chờ kích hoạt / Đang hiệu lực / Tạm khoá huỷ được; Hết hạn / Đã huỷ thì không")
    void trangThaiHuyDuoc() {
        for (String s : new String[]{"pending", "scheduled", "active", "frozen"}) {
            assertThat(HuyGoiLuat.huyDuoc(s, false)).as(s).isTrue();
        }
        assertThat(HuyGoiLuat.huyDuoc("expired", false)).isFalse();
        assertThat(HuyGoiLuat.huyDuoc("cancelled", true)).isFalse();
    }

    @Test
    @DisplayName("PTP-09: chỉ gói PT được huỷ khi Hết buổi")
    void hetBuoiChiGoiPt() {
        assertThat(HuyGoiLuat.huyDuoc("exhausted", true)).isTrue();
        assertThat(HuyGoiLuat.huyDuoc("exhausted", false)).isFalse();
    }

    @Test
    @DisplayName("bên khởi xướng: khach/clb ↔ customer/club")
    void benKhoiXuong() {
        assertThat(HuyGoiLuat.benKhoiXuongDb("khach")).isEqualTo("customer");
        assertThat(HuyGoiLuat.benKhoiXuongDb("clb")).isEqualTo("club");
        assertThat(HuyGoiLuat.benKhoiXuongDb("customer")).isEqualTo("customer");
        assertThat(HuyGoiLuat.benKhoiXuongDb("x")).isNull();
        assertThat(HuyGoiLuat.benKhoiXuongDb(null)).isNull();
        assertThat(HuyGoiLuat.benKhoiXuongFe("club")).isEqualTo("clb");
    }
}
