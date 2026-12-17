package vn.vfl.crm.service.push;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushOutboxPlanTest {

    private static final LocalTime NIGHT = LocalTime.of(22, 0);
    private static final LocalTime MORNING = LocalTime.of(7, 0);

    @Test
    @DisplayName("quiet hours cross midnight: 22:00–07:00 holds messages, the rest of the day sends")
    void quietHours() {
        assertThat(PushOutboxService.quiet(LocalTime.of(23, 30), NIGHT, MORNING)).isTrue();
        assertThat(PushOutboxService.quiet(LocalTime.of(2, 0), NIGHT, MORNING)).isTrue();
        assertThat(PushOutboxService.quiet(LocalTime.of(7, 0), NIGHT, MORNING)).isFalse();
        assertThat(PushOutboxService.quiet(LocalTime.of(21, 59), NIGHT, MORNING)).isFalse();
        assertThat(PushOutboxService.quiet(LocalTime.of(13, 0), LocalTime.of(12, 0), LocalTime.of(14, 0))).isTrue();
        assertThat(PushOutboxService.quiet(LocalTime.of(3, 0), MORNING, MORNING)).as("equal ends = off").isFalse();
    }

    @Test
    @DisplayName("up to two waiting messages go one by one; three or more for one user become one summary")
    void summary() {
        var messages = PushOutboxService.messages(List.of(
                new PushOutboxService.Pending(1, 10, "Lead mới", "A", "/lead/cua-toi/lam-viec"),
                new PushOutboxService.Pending(2, 10, "Lịch PT chờ xác nhận", "B", "/lich-pt"),
                new PushOutboxService.Pending(3, 20, "Lead mới", "C", "/lead/cua-toi/lam-viec"),
                new PushOutboxService.Pending(4, 20, "Lead mới", "D", "/lead/cua-toi/lam-viec"),
                new PushOutboxService.Pending(5, 20, "Sinh nhật hội viên", "E", "/m")));

        assertThat(messages).hasSize(3);
        assertThat(messages.get(0).ids()).containsExactly(1L);
        assertThat(messages.get(0).url()).isEqualTo("/lead/cua-toi/lam-viec");
        var summary = messages.get(2);
        assertThat(summary.userId()).isEqualTo(20);
        assertThat(summary.ids()).containsExactly(3L, 4L, 5L);
        assertThat(summary.title()).isEqualTo("3 thông báo mới");
        assertThat(summary.body()).isEqualTo("Lead mới · Sinh nhật hội viên");
        assertThat(summary.url()).isEqualTo("/m");
    }

    @Test
    @DisplayName("tapping a push opens the same screen as the bell")
    void links() {
        assertThat(PushLinks.forEvent("duyet.yeu_cau_goi", 7)).isEqualTo("/hoi-vien/quan-ly?requestId=7");
        assertThat(PushLinks.forEvent("hop_dong.tra_gop_qua_han", 9)).isEqualTo("/ban-hang/hop-dong?mo=9");
        assertThat(PushLinks.forEvent("lich_pt.cho_xac_nhan", 1)).isEqualTo("/lich-pt");
        assertThat(PushLinks.forEvent("duyet.giam_tay_l1", 1)).isEqualTo("/ban-hang/duyet-giam");
        assertThat(PushLinks.forEvent("duyet.ngay_bat_dau", 25)).isEqualTo("/ban-hang/hop-dong?mo=25");
        assertThat(PushLinks.forEvent("work_log.reminder", 1)).isEqualTo("/m/work-log");
        assertThat(PushLinks.forEvent("hoi_vien.sinh_nhat", 1)).isEqualTo("/m");
    }
}
