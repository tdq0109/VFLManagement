package vn.vfl.crm.service.khuonmat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.controller.tichhop.ThietBiKhuonMatWebhookController;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Webhook máy khuôn mặt: chữ ký HMAC và đọc payload của face-bridge")
class ThietBiKhuonMatWebhookTest {

    private static final String SECRET = "khoa-thu";
    /** Đúng dạng event_public của face-bridge (app/ingest.py), từ mẫu RecPush thật. */
    private static final String BODY = """
            {"type":"attendance.recognized","event":{"id":1,"device_sn":"2568049","event_type":"RecPush",
            "record_id":"21469","person_id":"711","person_name":"WIN_20261111_23_50_37_Pro","custom_id":null,
            "id_card":"null","phone":" ","person_type":"0","verify_status":"1","similarity":90.2,"direction":"entr",
            "open_door_way":"0","rfid_card":"0","event_time":"2026-11-12T00:16:57+07:00","event_date":"2026-11-12",
            "is_resend":false,"image_url":"/events/1/image","received_at":"2026-11-11T17:16:58+00:00"}}""";

    @Test
    @DisplayName("T1: chữ ký đúng qua; sai byte / sai khoá / thiếu / không phải hex đều trượt")
    void chuKy() {
        byte[] than = BODY.getBytes(StandardCharsets.UTF_8);
        String hex = HexFormat.of().formatHex(ThietBiKhuonMatWebhookController.hmac(SECRET, than));
        assertThat(ThietBiKhuonMatWebhookController.dungChuKy(SECRET, than, "sha256=" + hex)).isTrue();
        assertThat(ThietBiKhuonMatWebhookController.dungChuKy(SECRET, than, hex.toUpperCase())).isTrue();

        byte[] khac = (BODY + " ").getBytes(StandardCharsets.UTF_8);
        assertThat(ThietBiKhuonMatWebhookController.dungChuKy(SECRET, khac, "sha256=" + hex))
                .as("đổi một byte của thân").isFalse();
        assertThat(ThietBiKhuonMatWebhookController.dungChuKy("khoa-khac", than, "sha256=" + hex)).isFalse();
        assertThat(ThietBiKhuonMatWebhookController.dungChuKy(SECRET, than, null)).isFalse();
        assertThat(ThietBiKhuonMatWebhookController.dungChuKy(SECRET, than, "sha256=zz")).isFalse();
    }

    @Test
    @DisplayName("đọc sự kiện: giờ +07:00, similarity, customId rỗng / 'null' coi là không có")
    void docSuKien() throws Exception {
        var ev = ThietBiKhuonMatNhan.docSuKien(new ObjectMapper().readTree(BODY).get("event"));
        assertThat(ev.deviceSn()).isEqualTo("2568049");
        assertThat(ev.recordId()).isEqualTo("21469");
        assertThat(ev.personId()).isEqualTo("711");
        assertThat(ev.customId()).isNull();
        assertThat(ev.similarity()).isEqualByComparingTo(new BigDecimal("90.2"));
        assertThat(ev.eventTime()).isEqualTo(OffsetDateTime.parse("2026-11-11T17:16:57Z"));
        assertThat(ev.isResend()).isFalse();
        assertThat(ev.bridgeEventId()).isEqualTo(1L);

        var trong = ThietBiKhuonMatNhan.docSuKien(new ObjectMapper().readTree(
                "{\"device_sn\":\"1\",\"event_time\":\"2026-11-12T00:00:00+07:00\",\"custom_id\":\" \"}"));
        assertThat(trong.customId()).isNull();
        assertThat(trong.recordId()).as("thiếu record_id vẫn có khoá chống trùng").startsWith("t-");

        assertThatThrownBy(() -> ThietBiKhuonMatNhan.docSuKien(new ObjectMapper().readTree("{\"device_sn\":\"1\"}")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ThietBiKhuonMatNhan.docSuKien(new ObjectMapper().readTree(
                "{\"device_sn\":\"1\",\"event_time\":\"12/11/2026\"}")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("khoá chống lặp có giờ máy (RecordID quay về 0 khi reset máy) và vừa cột idempotency_key")
    void khoaChongLap() {
        OffsetDateTime t = OffsetDateTime.parse("2026-11-12T00:16:57+07:00");
        String k = ThietBiKhuonMatXuLy.khoaChongLap("2568049", "21469", t);
        assertThat(k).isEqualTo("face:2568049:21469:" + t.toEpochSecond());
        assertThat(ThietBiKhuonMatXuLy.khoaChongLap("2568049", "21469", t.plusDays(30))).isNotEqualTo(k);
        assertThat(ThietBiKhuonMatXuLy.khoaChongLap("x".repeat(40), "y".repeat(40), t).length()).isLessThan(150);
        assertThat(ThietBiKhuonMatXuLy.maThietBi("DAH1017", "2568049")).isEqualTo("DAH1017:2568049");
    }

    @Test
    @DisplayName("EditPerson: SĐT chỉ giữ số (và + đầu), giới tính male/female/Nam/Nữ → 0/1")
    void thongTinLenMay() {
        assertThat(LenhKhuonMatBridge.soDienThoai(" 0909.976-010 ")).isEqualTo("0909976010");
        assertThat(LenhKhuonMatBridge.soDienThoai("+84 909 976 010")).isEqualTo("+84909976010");
        assertThat(LenhKhuonMatBridge.soDienThoai("chưa có")).isNull();
        assertThat(LenhKhuonMatBridge.soDienThoai(null)).isNull();
        assertThat(LenhKhuonMatBridge.gioiTinh("male")).isZero();
        assertThat(LenhKhuonMatBridge.gioiTinh("Nam")).isZero();
        assertThat(LenhKhuonMatBridge.gioiTinh("FEMALE")).isEqualTo(1);
        assertThat(LenhKhuonMatBridge.gioiTinh("Nữ")).isEqualTo(1);
        assertThat(LenhKhuonMatBridge.gioiTinh("other")).isNull();
        assertThat(LenhKhuonMatBridge.gioiTinh(null)).isNull();
    }
}
