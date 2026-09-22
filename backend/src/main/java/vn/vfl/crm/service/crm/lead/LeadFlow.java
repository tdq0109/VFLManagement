package vn.vfl.crm.service.crm.lead;

import vn.vfl.crm.exception.ProblemException;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Luật Lead Flow 8 stage — bản phía server của {@code features/lead/flow.ts}.
 * DB chặn giá trị stage (ck_leads_stage); lớp này chặn bước chuyển.
 */
public final class LeadFlow {

    private LeadFlow() {}

    public static final List<String> STAGES =
            List.of("new", "caring", "booked", "visited", "trial_club", "trial_pt", "won", "lost");

    public static final Set<String> CLOSED = Set.of("won", "lost");

    /** booked → caring là khi khách vắng / huỷ hẹn. */
    private static final Map<String, Set<String>> CHUYEN = Map.of(
            "new", Set.of("caring", "visited", "lost"),
            "caring", Set.of("booked", "visited", "lost"),
            "booked", Set.of("visited", "caring", "lost"),
            "visited", Set.of("trial_club", "trial_pt", "won", "lost"),
            "trial_club", Set.of("trial_pt", "won", "lost"),
            "trial_pt", Set.of("won", "lost"),
            "won", Set.of(),
            "lost", Set.of()
    );

    public static final Map<String, Integer> THU_TU = Map.of(
            "new", 0, "caring", 1, "booked", 2, "visited", 3,
            "trial_club", 4, "trial_pt", 5, "won", 6, "lost", 7);

    public static final List<String> LOC_NHANH =
            List.of("hen-hom-nay", "qua-han", "chua-giao-sale", "chua-co-so", "lech-du-lieu");

    public static final Set<String> LOAI_HOAT_DONG = Set.of("call", "message", "meeting", "note");
    public static final Set<String> KET_QUA_HOAT_DONG =
            Set.of("answered", "no_answer", "busy", "wrong_number", "callback", "interested", "rejected");
    public static final Set<String> KET_QUA_TAP_THU = Set.of("hai-long", "can-nhac", "khong-phu-hop");

    /** Tên hiển thị mặc định của trial_outcomes khi tenant chưa khai báo. */
    public static final Map<String, String> TEN_KET_QUA_TAP_THU = Map.of(
            "hai-long", "Hài lòng",
            "can-nhac", "Còn cân nhắc",
            "khong-phu-hop", "Không phù hợp");

    public static final List<String> LY_DO_KHONG_DANG_KY_MAC_DINH = List.of(
            "Giá cao so với ngân sách",
            "Nhà / nơi làm xa CLB",
            "Đã chọn phòng tập khác",
            "Chưa sắp xếp được thời gian",
            "Không liên lạc được",
            "Chỉ hỏi tham khảo");

    /** Lý do hệ thống ghi vào cột NOT NULL nhưng không hiện lên dòng thời gian. */
    public static final String AUTO_REASON = "[auto]";

    /** Giá trị saleId = "chưa giao sale" (flow.ts SALE_CHUA_GIAO). */
    public static final String SALE_CHUA_GIAO = "__none";

    public static boolean dangMo(String stage) {
        return !CLOSED.contains(stage);
    }

    public static boolean chuyenDuoc(String tu, String den) {
        return CHUYEN.getOrDefault(tu, Set.of()).contains(den);
    }

    public static String stageTapThu(String loai) {
        return "pt".equals(loai) ? "trial_pt" : "trial_club";
    }

    /** Các stage thuộc một nhóm bước trên phễu (null = không lọc). */
    public static List<String> stagesCuaBuoc(String buoc) {
        if (buoc == null || buoc.isBlank()) return null;
        return switch (buoc) {
            case "trial" -> List.of("trial_club", "trial_pt");
            case "mbs" -> List.of("won");
            default -> {
                if (!STAGES.contains(buoc)) throw ProblemException.badRequest("Bước lọc không hợp lệ.");
                yield List.of(buoc);
            }
        };
    }

    /** Múi giờ của CLB; không có CLB thì giờ Việt Nam. */
    public static ZoneId zone(vn.vfl.crm.entity.platform.Branch branch) {
        String tz = branch == null ? null : branch.getTimezone();
        try {
            return ZoneId.of(tz == null ? MUI_GIO_MAC_DINH : tz);
        } catch (Exception e) {
            return ZoneId.of(MUI_GIO_MAC_DINH);
        }
    }

    public static final String MUI_GIO_MAC_DINH = "Asia/Ho_Chi_Minh";

    /** Tên CLB để ghép vào thông báo. */
    public static String tenClb(vn.vfl.crm.entity.platform.Branch branch) {
        return branch == null ? "(chưa gắn CLB)" : branch.getName();
    }

    /* ---------------- Số điện thoại ---------------- */

    private static final Pattern SDT = Pattern.compile("^0\\d{9}$");

    public static String chuanHoaSdt(String input) {
        if (input == null) return null;
        String s = input.replaceAll("[\\s.\\-()]", "");
        return s.isEmpty() ? null : s;
    }

    public static boolean sdtHopLe(String chuanHoa) {
        return chuanHoa == null || SDT.matcher(chuanHoa).matches();
    }

    public static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    /* ---------------- Thời gian ---------------- */

    /** ISO-8601 UTC, luôn đủ mili-giây để so sánh chuỗi đúng thứ tự thời gian. */
    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    public static String iso(OffsetDateTime t) {
        return t == null ? null : ISO_UTC.format(t);
    }

    public static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    /**
     * Đọc mốc thời gian FE gửi: ISO có offset/Z, hoặc giờ địa phương không offset
     * (ô datetime-local) — khi đó hiểu theo múi giờ của CLB.
     */
    public static OffsetDateTime parseTime(String value, String field, ZoneId zone) {
        String v = trimToNull(value);
        if (v == null) return null;
        try {
            return OffsetDateTime.parse(v);
        } catch (DateTimeParseException ignored) {
            // thử dạng khác
        }
        try {
            return Instant.parse(v).atOffset(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            // thử dạng khác
        }
        try {
            return LocalDateTime.parse(v).atZone(zone).toOffsetDateTime();
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Thời gian không hợp lệ.", field, "Thời gian không hợp lệ.");
        }
    }

    /* ---------------- Id ---------------- */

    /** Id từ URL/body. Sai định dạng coi như không tồn tại. */
    public static Long parseId(String value, String what) {
        Long id = parseIdOrNull(value);
        if (id == null) throw ProblemException.notFound("Không tìm thấy " + what + ".");
        return id;
    }

    public static Long parseIdOrNull(String value) {
        String v = trimToNull(value);
        if (v == null) return null;
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String str(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    /* ---------------- Tìm kiếm không dấu ---------------- */

    /** Chữ có dấu tiếng Việt (thường) và chữ không dấu tương ứng, dùng cho SQL translate(). */
    public static final String VI_FROM =
            "àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ";
    public static final String VI_TO =
            "aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd";

    public static String boDau(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase().replace('đ', 'd');
        String nfd = Normalizer.normalize(lower, Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{M}+", "").trim();
    }
}
