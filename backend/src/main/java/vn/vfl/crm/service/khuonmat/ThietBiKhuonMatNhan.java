package vn.vfl.crm.service.khuonmat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews.KetQuaNhan;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.auth.AuthService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Nhận webhook của face-bridge (đã kiểm chữ ký ở controller) và điều phối các bước, mỗi bước một giao dịch.
 *
 * <pre>
 *  tra máy theo SN (SECURITY DEFINER) ─► ghi nhật ký (gd 1, chống trùng) ─► dựng phiên tài khoản máy
 *     ─► xử lý: ghép người → vào cửa / chấm công (gd 2) ─┬► xong: 200 + kết quả
 *                                                        ├► lỗi nghiệp vụ / cấu hình: rollback gd 2, ghi "error" (gd 3), 200
 *                                                        └► lỗi DB / tạm thời: 503 — bridge gửi lại, nhật ký vẫn "received"
 * </pre>
 *
 * <p><b>Luôn 2xx cho kết quả nghiệp vụ.</b> Bridge gửi tuần tự và dừng cả hàng đợi khi nhận non-2xx; một người
 * chưa ghép hay một gói hết hạn không được làm kẹt các sự kiện phía sau. Lỗi không lường trước trả 503 cho bridge
 * thử lại, nhưng sau {@link #GUI_LAI_TOI_DA} lần thì ghi "error" và đi tiếp.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ThietBiKhuonMatNhan {

    static final int GUI_LAI_TOI_DA = 5;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ThietBiKhuonMatGhi ghi;
    private final ThietBiKhuonMatXuLy xuLy;
    private final AuthService authService;

    public ResponseEntity<KetQuaNhan> nhan(String kindHeader, byte[] body) {
        JsonNode goc;
        try {
            goc = json.readTree(body);
        } catch (Exception e) {
            log.error("Webhook khuôn mặt: thân không phải JSON ({} byte) — bỏ qua", body == null ? 0 : body.length);
            return ResponseEntity.ok(KetQuaNhan.chi("ignored", "Thân không phải JSON"));
        }
        String loai = text(goc, "type");
        if (loai == null) loai = kindHeader;
        try {
            return switch (loai == null ? "" : loai) {
                case "attendance.recognized" -> nhanSuKien(goc);
                case "device.lost", "device.recovered", "device.online" -> ketNoi(goc, !"device.lost".equals(loai));
                default -> {
                    log.info("Webhook khuôn mặt: loại '{}' chưa hỗ trợ — bỏ qua", loai);
                    yield ResponseEntity.ok(KetQuaNhan.chi("ignored", "Loại sự kiện chưa hỗ trợ: " + loai));
                }
            };
        } catch (DataAccessException | TransactionException e) {
            log.error("Webhook khuôn mặt: lỗi DB tạm thời — trả 503 để bridge gửi lại", e);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(KetQuaNhan.chi("retry", "Lỗi tạm thời, gửi lại sau"));
        }
    }

    /* ════════════════════════ attendance.recognized ════════════════════════ */

    private ResponseEntity<KetQuaNhan> nhanSuKien(JsonNode goc) {
        JsonNode ev = goc.path("event");
        ThietBiKhuonMatGhi.SuKienMay sk;
        try {
            sk = docSuKien(ev);
        } catch (IllegalArgumentException e) {
            log.error("Webhook khuôn mặt: sự kiện thiếu trường bắt buộc — {}", e.getMessage());
            return ResponseEntity.ok(KetQuaNhan.chi("ignored", e.getMessage()));
        }
        ThietBiKhuonMatGhi.May may = traMay(sk.deviceSn());
        if (may == null || !may.active()) {
            log.warn("Webhook khuôn mặt: máy SN {} {} — bỏ qua sự kiện {}", sk.deviceSn(),
                    may == null ? "chưa khai báo trong CRM" : "đang tắt", sk.recordId());
            return ResponseEntity.ok(KetQuaNhan.chi("ignored",
                    may == null ? "Máy chưa khai báo trong CRM" : "Máy đang tắt trong CRM"));
        }
        ThietBiKhuonMatGhi.NhanVao nv = ghi.ghiNhan(may, sk, ev);
        if (!nv.canXuLy()) {
            return ResponseEntity.ok(ghi.ketQua(may.tenantId(), nv.eventId(), "duplicate"));
        }
        return ResponseEntity.ok(xuLyVoiThietBi(may, nv.eventId(), false, null, nv.soLanNhan()));
    }

    /**
     * Xử lý lại từ màn quản lý (sau khi ghép người, sửa quyền, hay Quản lý xác minh sự kiện cũ). Mỗi sự kiện một
     * giao dịch, chạy dưới tài khoản máy như lúc nhận; phiên của người bấm được trả lại sau đó.
     *
     * @return số sự kiện theo trạng thái mới
     */
    public Map<String, Long> xuLyLai(long tenantId, List<Long> eventIds, boolean boQuaCu, Long nguoiXuLy) {
        Map<String, Long> dem = new LinkedHashMap<>();
        for (Long id : ghi.datLaiDeXuLy(tenantId, eventIds)) {
            ThietBiKhuonMatGhi.May may = ghi.mayCuaSuKien(tenantId, id);
            if (may == null) continue;
            KetQuaNhan kq = xuLyVoiThietBi(may, id, boQuaCu, nguoiXuLy, 1);
            dem.merge(kq.status(), 1L, Long::sum);
        }
        return dem;
    }

    private KetQuaNhan xuLyVoiThietBi(ThietBiKhuonMatGhi.May may, long eventId, boolean boQuaCu, Long nguoiXuLy,
                                      int soLanNhan) {
        Optional<TenantUserPrincipal> p = authService.principalHeThong(may.tenantId(), may.systemUserId());
        if (p.isEmpty()) {
            return ghi.ghiLoi(may, eventId, "Tài khoản hệ thống của máy (id " + may.systemUserId()
                    + ") bị khoá hoặc không tồn tại");
        }
        SecurityContext cu = SecurityContextHolder.getContext();
        SecurityContext moi = SecurityContextHolder.createEmptyContext();
        moi.setAuthentication(new UsernamePasswordAuthenticationToken(p.get(), null, p.get().getAuthorities()));
        SecurityContextHolder.setContext(moi);
        try {
            return xuLy.xuLy(eventId, boQuaCu, nguoiXuLy);
        } catch (ProblemException e) {
            SecurityContextHolder.setContext(cu);
            log.error("Máy {} — sự kiện {} không xử lý được: {} ({})", may.sn(), eventId, e.getMessage(), e.getCode());
            return ghi.ghiLoi(may, eventId, e.getMessage() + (e.getCode() == null ? "" : " [" + e.getCode() + "]"));
        } catch (AccessDeniedException | vn.vfl.crm.exception.InsufficientScopeException e) {
            SecurityContextHolder.setContext(cu);
            log.error("Máy {} — tài khoản máy thiếu quyền khi xử lý sự kiện {}: {}", may.sn(), eventId, e.getMessage());
            return ghi.ghiLoi(may, eventId, "Tài khoản máy thiếu quyền: " + e.getMessage());
        } catch (DataAccessException | TransactionException e) {
            throw e;
        } catch (RuntimeException e) {
            SecurityContextHolder.setContext(cu);
            if (soLanNhan >= GUI_LAI_TOI_DA) {
                log.error("Máy {} — sự kiện {} lỗi {} lần, ghi 'error' và đi tiếp", may.sn(), eventId, soLanNhan, e);
                return ghi.ghiLoi(may, eventId, "Lỗi hệ thống: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            throw new org.springframework.dao.TransientDataAccessResourceException(
                    "Lỗi khi xử lý sự kiện khuôn mặt " + eventId, e);
        } finally {
            SecurityContextHolder.setContext(cu);
        }
    }

    /*
     * ═══════════ device.lost / device.recovered / device.online ═══════════
     * device.online: bridge báo máy đang kết nối (máy gửi Online, hoặc heartbeat — tối đa 1 lần / 5 phút), để màn
     * Thiết bị không còn "Chưa thấy tín hiệu" khi máy đã kết nối mà chưa có ai quét mặt.
     */
    private ResponseEntity<KetQuaNhan> ketNoi(JsonNode goc, boolean online) {
        String sn = text(goc, "device_sn");
        ThietBiKhuonMatGhi.May may = sn == null ? null : traMay(sn);
        if (may == null) return ResponseEntity.ok(KetQuaNhan.chi("ignored", "Máy chưa khai báo trong CRM"));
        String ip = text(goc, "ip");
        String chiTiet;
        if (!online) {
            chiTiet = "Không thấy tín hiệu ~" + goc.path("silent_seconds").asLong(0) + " giây (IP " + ip + ").";
        } else if (goc.has("down_seconds")) {
            chiTiet = "Kết nối lại sau ~" + goc.path("down_seconds").asLong(0) + " giây.";
        } else {
            chiTiet = "Máy đang kết nối" + (ip == null ? "." : " (IP " + ip + ").");
        }
        ghi.capNhatKetNoi(may, online, chiTiet);
        return ResponseEntity.ok(KetQuaNhan.chi("processed", chiTiet));
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    /** Tra máy theo SN trước khi biết tenant — hàm SECURITY DEFINER (V60), không giao dịch Spring. */
    public ThietBiKhuonMatGhi.May traMay(String sn) {
        List<ThietBiKhuonMatGhi.May> ds = jdbc.query(
                "select id, tenant_id, branch_id, system_user_id, is_active from crm_face_device_by_sn(?)",
                (rs, i) -> new ThietBiKhuonMatGhi.May(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
                        rs.getBoolean(5), sn), sn);
        return ds.isEmpty() ? null : ds.getFirst();
    }

    /** Đọc {@code event} của bridge ({@code event_public} trong face-bridge/app/ingest.py). */
    static ThietBiKhuonMatGhi.SuKienMay docSuKien(JsonNode ev) {
        if (ev == null || !ev.isObject()) throw new IllegalArgumentException("Thiếu 'event'");
        String sn = text(ev, "device_sn");
        if (sn == null) throw new IllegalArgumentException("Thiếu event.device_sn");
        String luc = text(ev, "event_time");
        if (luc == null) throw new IllegalArgumentException("Thiếu event.event_time");
        OffsetDateTime t;
        try {
            t = OffsetDateTime.parse(luc);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("event.event_time không đúng ISO-8601: " + luc);
        }
        Long bridgeId = ev.hasNonNull("id") && ev.get("id").canConvertToLong() ? ev.get("id").asLong() : null;
        String recordId = text(ev, "record_id");
        if (recordId == null) recordId = bridgeId != null ? "bridge-" + bridgeId : "t-" + t.toEpochSecond();
        BigDecimal sim = null;
        JsonNode s = ev.get("similarity");
        if (s != null && !s.isNull()) {
            try {
                sim = new BigDecimal(s.asText().trim());
            } catch (NumberFormatException ignored) {
                // để trống
            }
        }
        return new ThietBiKhuonMatGhi.SuKienMay(bridgeId, sn, text(ev, "event_type"), recordId, text(ev, "person_id"),
                text(ev, "person_name"), text(ev, "custom_id"), text(ev, "person_type"), text(ev, "verify_status"),
                sim, text(ev, "direction"), t, ev.path("is_resend").asBoolean(false));
    }

    /** Chuỗi đã trim; rỗng, chỉ khoảng trắng hay chữ "null" (máy gửi {@code "idCard":"null"}) coi là không có. */
    static String text(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        if (v == null || v.isNull()) return null;
        String s = v.asText().trim();
        return s.isEmpty() || "null".equalsIgnoreCase(s) ? null : s;
    }
}
