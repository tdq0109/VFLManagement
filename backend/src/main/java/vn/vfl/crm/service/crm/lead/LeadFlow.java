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
 * Luật giai đoạn Lead theo SRS v1.0 (mục 6.4, CRM-10, BR-41) — bản phía server của
 * {@code features/lead/flow.ts}. DB chặn giá trị (ck_leads_stage, V31); lớp này chặn bước chuyển.
 *
 * <ul>
 *   <li>Chín giai đoạn theo thứ tự: Mới → Đã giao → Đang liên hệ → Đã hẹn → Đã đến CLB →
 *       Trải nghiệm → Đang tư vấn → Thành công | Không thành công.</li>
 *   <li>Từ một giai đoạn chưa đóng được chuyển tới BẤT KỲ giai đoạn chưa đóng nào phía sau,
 *       không cần đi lần lượt (RV-Q18). Mỗi lần chuyển ghi một dòng lịch sử.</li>
 *   <li>Lùi duy nhất: Đã hẹn → Đang liên hệ khi lịch hẹn bị huỷ hoặc khách không đến (BR-41).</li>
 *   <li>Không thành công: từ mọi giai đoạn chưa đóng, bắt buộc lý do.</li>
 *   <li>Thành công: CHỈ hệ thống đặt, khi khoản thu đầu tiên của đơn gắn Lead được xác nhận
 *       (CRM-13). Sale chọn Thành công → {@value #LOI_WON}.</li>
 * </ul>
 */
public final class LeadFlow {

    /** Trial and every open stage after it need a valid PAR-Q form. */
    public static boolean requiresParq(String stage) {
        return TRIAL.equals(stage) || CONSULTING.equals(stage);
    }

    private LeadFlow() {}

    public static final String NEW = "new";
    public static final String ASSIGNED = "assigned";
    public static final String CONTACTED = "contacted";
    public static final String APPOINTMENT = "appointment";
    public static final String VISITED = "visited";
    public static final String TRIAL = "trial";
    public static final String CONSULTING = "consulting";
    public static final String WON = "won";
    public static final String LOST = "lost";

    /** Đúng thứ tự của SRS; cũng là thứ tự cột phễu. */
    public static final List<String> STAGES = List.of(
            NEW, ASSIGNED, CONTACTED, APPOINTMENT, VISITED, TRIAL, CONSULTING, WON, LOST);

    /** Bảy giai đoạn chưa đóng, theo thứ tự. */
    public static final List<String> MO = STAGES.subList(0, 7);

    public static final Set<String> CLOSED = Set.of(WON, LOST);

    /** Mã lỗi CRM-10. */
    public static final String LOI_CHUYEN = "INVALID_STAGE_CHANGE";
    public static final String LOI_WON = "WON_SET_BY_SYSTEM_ONLY";
    /** S-30B: the lead is at a step it cannot return from. */
    public static final String LOI_QUAY_LAI = "CANNOT_GO_BACK";
    /** S-30B: a confirmed receipt or an issued contract exists. */
    public static final String LOI_QUAY_LAI_DA_THU = "ROLLBACK_BLOCKED_BY_PAYMENT";
    /** S-30B: prefix of lead_stage_history.idempotency_key on manual return rows; the return report counts these. */
    public static final String KHOA_QUAY_LAI = "quay-lai:";

    public static final Map<String, Integer> THU_TU = Map.of(
            NEW, 0, ASSIGNED, 1, CONTACTED, 2, APPOINTMENT, 3, VISITED, 4,
            TRIAL, 5, CONSULTING, 6, WON, 7, LOST, 8);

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
        return stage != null && !CLOSED.contains(stage);
    }

    /** {@code den} là giai đoạn chưa đóng nằm SAU {@code tu} trong chuỗi SRS. */
    public static boolean laSau(String tu, String den) {
        Integer a = THU_TU.get(tu);
        Integer b = THU_TU.get(den);
        return a != null && b != null && MO.contains(den) && b > a;
    }

    /**
     * The step a lead returns to (S-30B): the open step just before the current one, but never back to
     * {@code new} — a lead with an owner is {@code assigned} at the earliest. Null when there is none.
     */
    public static String buocTruoc(String stage) {
        if (stage == null) return null;
        int i = MO.indexOf(stage);
        return i >= 2 ? MO.get(i - 1) : null;
    }

    /**
     * Bước chuyển hợp lệ ở mức luật (không xét ai bấm): từ giai đoạn chưa đóng sang giai đoạn
     * chưa đóng phía sau, sang lost, sang won (do hệ thống), hoặc Đã hẹn → Đang liên hệ.
     */
    public static boolean chuyenDuoc(String tu, String den) {
        if (!dangMo(tu) || !STAGES.contains(den) || tu.equals(den)) return false;
        if (CLOSED.contains(den)) return true;
        if (APPOINTMENT.equals(tu) && CONTACTED.equals(den)) return true;
        return laSau(tu, den);
    }

    /**
     * Sale tự chuyển giai đoạn (CRM-10): chỉ tiến, không tự đặt Thành công. Không thành công đi
     * qua lệnh đóng lead vì cần lý do. Trả mã lỗi, hoặc null nếu hợp lệ.
     */
    public static String loiChuyenTay(String tu, String den) {
        if (WON.equals(den)) return LOI_WON;
        if (!dangMo(tu) || !laSau(tu, den)) return LOI_CHUYEN;
        return null;
    }

    /** Các stage thuộc một nhóm bước trên phễu (null = không lọc). mbs = won đã là hội viên. */
    public static List<String> stagesCuaBuoc(String buoc) {
        if (buoc == null || buoc.isBlank()) return null;
        if ("mbs".equals(buoc)) return List.of(WON);
        if (!STAGES.contains(buoc)) throw ProblemException.badRequest("Bước lọc không hợp lệ.");
        return List.of(buoc);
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

    /** Vietnamese number: 0 + 9 digits. Foreign number: optional +, then digits; no length cap beyond the 30-char column. */
    private static final Pattern SDT = Pattern.compile("^(0\\d{9}|\\+?[1-9]\\d{6,28})$");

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
