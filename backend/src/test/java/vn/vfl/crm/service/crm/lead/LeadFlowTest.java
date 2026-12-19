package vn.vfl.crm.service.crm.lead;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.ProblemException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Luật 9 giai đoạn Lead theo SRS v1.0 (mục 6.4, CRM-10, BR-41). Không cần DB. */
class LeadFlowTest {

    @Test
    @DisplayName("đúng 9 giai đoạn, đúng thứ tự SRS; 7 giai đoạn chưa đóng")
    void chinGiaiDoan() {
        assertThat(LeadFlow.STAGES).containsExactly(
                "new", "assigned", "contacted", "appointment", "visited", "trial", "consulting", "won", "lost");
        assertThat(LeadFlow.MO).hasSize(7).doesNotContain("won", "lost");
        assertThat(LeadFlow.THU_TU).hasSize(9);
    }

    @Test
    @DisplayName("AC-014: được nhảy giai đoạn tới bất kỳ giai đoạn chưa đóng phía sau")
    void nhayGiaiDoan() {
        assertThat(LeadFlow.loiChuyenTay("contacted", "consulting")).isNull();
        assertThat(LeadFlow.loiChuyenTay("new", "trial")).isNull();
        assertThat(LeadFlow.chuyenDuoc("assigned", "visited")).isTrue();
    }

    @Test
    @DisplayName("AC-015: sale không tự đặt Thành công")
    void wonChiDoHeThong() {
        assertThat(LeadFlow.loiChuyenTay("consulting", "won")).isEqualTo("WON_SET_BY_SYSTEM_ONLY");
        // Hệ thống (xác nhận khoản thu đầu tiên) thì được, từ mọi giai đoạn chưa đóng.
        for (String tu : LeadFlow.MO) {
            assertThat(LeadFlow.chuyenDuoc(tu, "won")).as(tu).isTrue();
        }
    }

    @Test
    @DisplayName("không lùi, không đứng yên, không mở lại lead đã đóng")
    void khongLui() {
        assertThat(LeadFlow.loiChuyenTay("trial", "visited")).isEqualTo("INVALID_STAGE_CHANGE");
        assertThat(LeadFlow.loiChuyenTay("trial", "trial")).isEqualTo("INVALID_STAGE_CHANGE");
        assertThat(LeadFlow.loiChuyenTay("lost", "new")).isEqualTo("INVALID_STAGE_CHANGE");
        assertThat(LeadFlow.loiChuyenTay("won", "consulting")).isEqualTo("INVALID_STAGE_CHANGE");
        assertThat(LeadFlow.chuyenDuoc("lost", "won")).isFalse();
        assertThat(LeadFlow.chuyenDuoc("visited", "contacted")).isFalse();
    }

    @Test
    @DisplayName("BR-41: lùi duy nhất là Đã hẹn → Đang liên hệ (huỷ hẹn / không đến)")
    void hoanHen() {
        assertThat(LeadFlow.chuyenDuoc("appointment", "contacted")).isTrue();
        // ... nhưng sale không tự chọn lùi được.
        assertThat(LeadFlow.loiChuyenTay("appointment", "contacted")).isEqualTo("INVALID_STAGE_CHANGE");
    }

    @Test
    @DisplayName("Không thành công từ mọi giai đoạn chưa đóng")
    void lost() {
        for (String tu : LeadFlow.MO) {
            assertThat(LeadFlow.chuyenDuoc(tu, "lost")).as(tu).isTrue();
        }
    }

    @Test
    @DisplayName("sự kiện chỉ đẩy tới khi giai đoạn đích nằm phía sau")
    void laSau() {
        assertThat(LeadFlow.laSau("new", "contacted")).isTrue();
        assertThat(LeadFlow.laSau("assigned", "contacted")).isTrue();
        assertThat(LeadFlow.laSau("contacted", "contacted")).isFalse();
        assertThat(LeadFlow.laSau("trial", "appointment")).isFalse();
        assertThat(LeadFlow.laSau("consulting", "won")).isFalse();
        assertThat(LeadFlow.laSau("caring", "visited")).isFalse();
    }

    @Test
    @DisplayName("lọc phễu: mỗi bước một giá trị, mbs = won; giá trị cũ bị từ chối")
    void locBuoc() {
        assertThat(LeadFlow.stagesCuaBuoc("trial")).isEqualTo(List.of("trial"));
        assertThat(LeadFlow.stagesCuaBuoc("mbs")).isEqualTo(List.of("won"));
        assertThat(LeadFlow.stagesCuaBuoc(null)).isNull();
        assertThatThrownBy(() -> LeadFlow.stagesCuaBuoc("caring")).isInstanceOf(ProblemException.class);
    }

    @Test
    @DisplayName("S-30B: quay lại đúng một bước; Mới và Đã giao không có bước trước; lead đóng thì không")
    void buocTruoc() {
        assertThat(LeadFlow.buocTruoc("contacted")).isEqualTo("assigned");
        assertThat(LeadFlow.buocTruoc("appointment")).isEqualTo("contacted");
        assertThat(LeadFlow.buocTruoc("consulting")).isEqualTo("trial");
        assertThat(LeadFlow.buocTruoc("assigned")).isNull();
        assertThat(LeadFlow.buocTruoc("new")).isNull();
        assertThat(LeadFlow.buocTruoc("won")).isNull();
        assertThat(LeadFlow.buocTruoc("lost")).isNull();
        assertThat(LeadFlow.buocTruoc(null)).isNull();
    }

    @Test
    @DisplayName("phone: Vietnamese numbers stay 10 digits; foreign numbers are not length-limited")
    void phoneRule() {
        assertThat(LeadFlow.sdtHopLe(LeadFlow.chuanHoaSdt("0912 345 678"))).isTrue();
        assertThat(LeadFlow.sdtHopLe("091234567")).isFalse();
        assertThat(LeadFlow.sdtHopLe("09123456789")).isFalse();
        assertThat(LeadFlow.sdtHopLe(LeadFlow.chuanHoaSdt("+55 47 98886-9714"))).isTrue();
        assertThat(LeadFlow.sdtHopLe("8613095765736")).isTrue();
        assertThat(LeadFlow.sdtHopLe("+" + "1".repeat(29))).isTrue();
        assertThat(LeadFlow.sdtHopLe("+55a4798886")).isFalse();
        assertThat(LeadFlow.sdtHopLe("12345")).isFalse();
    }
}
