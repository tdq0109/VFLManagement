package vn.vfl.crm.service.catalog.voucher;

import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * Luật dùng chung của tính năng voucher: ánh xạ mã DB ↔ mã frontend, sinh mã, và
 * phép tính giảm giá.
 *
 * MỌI SỐ TIỀN Ở ĐÂY LÀ CHƯA VAT, giống hệt màn Sản phẩm: giảm trên giá chưa
 * thuế rồi mới cộng VAT ở bước cuối. Giảm trên giá đã thuế là lệch vài chục
 * nghìn mỗi hợp đồng và không đối chiếu được với sổ doanh số.
 */
public final class VoucherFlow {

    private VoucherFlow() {}

    /* ───────── Kiểu đợt ───────── */

    public static final String CHUNG = "chung";
    public static final String MA_LE = "ma-le";

    private static final Map<String, String> LOAI_RA = Map.of("shared", CHUNG, "unique", MA_LE);
    private static final Map<String, String> LOAI_VAO = Map.of(CHUNG, "shared", MA_LE, "unique");

    public static String loaiRa(String db) {
        return db == null ? null : LOAI_RA.get(db);
    }

    public static String loaiVao(String fe) {
        return fe == null ? null : LOAI_VAO.get(fe);
    }

    /* ───────── Kiểu ưu đãi ───────── */

    public static final String SO_TIEN = "so-tien";
    public static final String PHAN_TRAM = "phan-tram";
    public static final String TANG_THEM = "tang-them";

    private static final Map<String, String> UU_DAI_RA =
            Map.of("amount", SO_TIEN, "percent", PHAN_TRAM, "bonus", TANG_THEM);
    private static final Map<String, String> UU_DAI_VAO =
            Map.of(SO_TIEN, "amount", PHAN_TRAM, "percent", TANG_THEM, "bonus");

    public static String uuDaiRa(String db) {
        return db == null ? null : UU_DAI_RA.get(db);
    }

    public static String uuDaiVao(String fe) {
        return fe == null ? null : UU_DAI_VAO.get(fe);
    }

    /* ───────── Trạng thái mã lẻ ───────── */

    public static final String CHUA_DUNG = "chua-dung";
    public static final String DA_DUNG = "da-dung";
    public static final String THU_HOI = "thu-hoi";
    public static final String HET_HAN = "het-han";

    /**
     * Trạng thái hiện lên màn. "Hết hạn" không nằm trong DB — nó suy từ ngày kết
     * thúc của đợt, và chỉ che trạng thái {@code active}: mã đã tiêu rồi thì vẫn
     * là "đã dùng" dù đợt đã đóng.
     */
    public static String trangThaiRa(String status, LocalDate denNgay, LocalDate homNay) {
        if ("used".equals(status)) return DA_DUNG;
        if ("revoked".equals(status)) return THU_HOI;
        return denNgay != null && denNgay.isBefore(homNay) ? HET_HAN : CHUA_DUNG;
    }

    /* ───────── Sinh mã ───────── */

    /* Bỏ 0/O, 1/I/L, 2/Z, 5/S, 8/B: mã voucher bị đọc qua điện thoại và chép tay,
       nhầm một ký tự là một cuộc gọi hỗ trợ. */
    private static final char[] CHU_CAI = "ACDEFGHJKMNPQRTUVWXY34679".toCharArray();
    private static final SecureRandom NGAU_NHIEN = new SecureRandom();

    /** Mã lẻ dạng {@code <mã đợt>-XXXXXX}, cắt cho vừa 40 ký tự của cột. */
    public static String sinhMa(String maDot) {
        StringBuilder duoi = new StringBuilder(6);
        for (int i = 0; i < 6; i++) duoi.append(CHU_CAI[NGAU_NHIEN.nextInt(CHU_CAI.length)]);
        String dau = maDot == null ? "V" : maDot;
        if (dau.length() > 33) dau = dau.substring(0, 33);
        return dau + "-" + duoi;
    }

    /* ───────── Phép tính giảm ───────── */

    /**
     * Số tiền giảm của một lượt tiêu, trên {@code soTien} chưa VAT.
     *
     * Không bao giờ vượt quá chính số tiền đang tính: voucher 500k áp vào đơn
     * 300k thì giảm 300k, không sinh ra tiền thừa trả lại khách.
     */
    public static long tienGiam(String benefitKind, BigDecimal soTienGiam, BigDecimal tyLe,
                                BigDecimal tranGiam, long soTien) {
        if (soTien <= 0) return 0;
        long giam;
        if ("amount".equals(benefitKind)) {
            giam = soTienGiam == null ? 0 : soTienGiam.setScale(0, RoundingMode.HALF_UP).longValue();
        } else if ("percent".equals(benefitKind)) {
            if (tyLe == null) return 0;
            giam = tyLe.multiply(BigDecimal.valueOf(soTien)).setScale(0, RoundingMode.HALF_UP).longValue();
            if (tranGiam != null) {
                giam = Math.min(giam, tranGiam.setScale(0, RoundingMode.HALF_UP).longValue());
            }
        } else {
            /* Tặng thêm buổi/tháng/ngày thì không đụng tới tiền. */
            return 0;
        }
        return Math.max(0, Math.min(giam, soTien));
    }

    /* ───────── Tiện ích ───────── */

    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    /** Hôm nay theo giờ Việt Nam — voucher hết hạn theo lịch của CLB, không theo UTC. */
    public static LocalDate homNay() {
        return LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    }

    public static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    public static String iso(OffsetDateTime t) {
        return t == null ? null : ISO_UTC.format(t);
    }

    public static String ngay(LocalDate d) {
        return d == null ? null : d.toString();
    }

    public static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    public static String str(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    public static Long parseId(String value, String what) {
        String v = trimToNull(value);
        if (v == null) throw ProblemException.notFound("Không tìm thấy " + what + ".");
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            throw ProblemException.notFound("Không tìm thấy " + what + ".");
        }
    }

    public static LocalDate parseNgay(String value, String field) {
        String v = trimToNull(value);
        if (v == null) return null;
        try {
            return LocalDate.parse(v.length() > 10 ? v.substring(0, 10) : v);
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày không hợp lệ.");
        }
    }

    public static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    public static Integer duong(Integer v) {
        return v == null || v <= 0 ? null : v;
    }

    public static String khongDau(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd').replace('Đ', 'D');
        return n.toLowerCase(java.util.Locale.ROOT);
    }
}
