package vn.vfl.crm.service.catalog.sanpham;

import vn.vfl.crm.exception.ProblemException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Luật dùng chung của màn Sản phẩm: ánh xạ mã DB ↔ mã frontend.
 *
 * Hệ thống chỉ bán MỘT mức giá niêm yết (quyết định 26/09/2026): bộ cảnh báo
 * giá sàn / biên / khuyến mãi xuống dưới ngưỡng và phép quy đổi ngưỡng ↔ phần
 * trăm đã bỏ hẳn cùng khái niệm giá sàn.
 */
public final class SanPhamFlow {

    private SanPhamFlow() {}

    /* ───────── Loại thẻ: products.product_type ↔ `loai` ───────── */

    public static final String MBS = "mbs";
    public static final String PT = "pt";
    public static final String BAN_LE = "ban-le";
    /** Phí dịch vụ (phí tạm khóa, phí chuyển nhượng…) — không sinh gói, không cần hợp đồng (ORD-06). */
    public static final String PHI_DICH_VU = "phi-dich-vu";
    /** Vé trải nghiệm nhiều loại (CRM-08, QĐ9 họp 15/10). */
    public static final String VE_TRAI_NGHIEM = "ve-trai-nghiem";

    /** Thứ tự hiện trên màn (LOAI_SAN_PHAM_ORDER bên frontend). */
    public static final List<String> LOAI_ORDER = List.of(MBS, PT, BAN_LE, PHI_DICH_VU, VE_TRAI_NGHIEM);

    /* Từ vựng product_type / revenue_category là của baseline V0 (ck_products_1 / _2), dùng chung
       với cấp gói, kích hoạt, bảo lưu… Supabase từng lưu `membership_plan` và revenue viết thường;
       V26 đã đổi dữ liệu. Đọc vẫn nhận tên cũ cho chắc. */
    public static String loaiCuaProductType(String productType) {
        if ("membership".equals(productType) || "membership_plan".equals(productType)) return MBS;
        if ("pt_package".equals(productType)) return PT;
        if ("service_fee".equals(productType)) return PHI_DICH_VU;
        if ("trial_pass".equals(productType)) return VE_TRAI_NGHIEM;
        return BAN_LE;
    }

    /** Bán lẻ gom day_pass + retail; sản phẩm mới mặc định là retail. */
    public static String productTypeCuaLoai(String loai) {
        return switch (loai == null ? "" : loai) {
            case MBS -> "membership";
            case PT -> "pt_package";
            case BAN_LE -> "retail";
            case PHI_DICH_VU -> "service_fee";
            case VE_TRAI_NGHIEM -> "trial_pass";
            default -> null;
        };
    }

    /** BR-51: mặc định cần hợp đồng cho MBS / PT; phí dịch vụ và vé trải nghiệm KHÔNG BAO GIỜ cần. */
    public static boolean canHopDongMacDinh(String loai) {
        return MBS.equals(loai) || PT.equals(loai);
    }

    public static boolean khongBaoGioCanHopDong(String loai) {
        return PHI_DICH_VU.equals(loai) || VE_TRAI_NGHIEM.equals(loai);
    }

    /* ───────── Vé trải nghiệm: mã DB ↔ mã frontend ───────── */

    private static final Map<String, String> CACH_TINH_RA = Map.of("sessions", "theo-buoi", "days", "theo-ngay");
    private static final Map<String, String> CACH_TINH_VAO = Map.of("theo-buoi", "sessions", "theo-ngay", "days");
    private static final Map<String, String> TINH_TU_RA = Map.of("issue", "ngay-cap", "first_use", "lan-dau");
    private static final Map<String, String> TINH_TU_VAO = Map.of("ngay-cap", "issue", "lan-dau", "first_use");
    /** Dịch vụ của vé dùng nguyên mã: mbs | pt | class. */
    public static final List<String> DICH_VU_VE = List.of("mbs", "pt", "class");

    public static String cachTinhRa(String db) {
        return db == null ? null : CACH_TINH_RA.get(db);
    }

    public static String cachTinhVao(String fe) {
        return fe == null ? null : CACH_TINH_VAO.get(fe);
    }

    public static String tinhTuRa(String db) {
        return db == null ? null : TINH_TU_RA.get(db);
    }

    public static String tinhTuVao(String fe) {
        return fe == null ? null : TINH_TU_VAO.get(fe);
    }

    /* ───────── Phí dịch vụ dùng cho (V37) ───────── */

    private static final Map<String, String> PHI_DUNG_RA =
            Map.of("freeze", "tam-khoa", "transfer", "chuyen-nhuong", "extension", "gia-han", "upgrade", "nang-cap");
    private static final Map<String, String> PHI_DUNG_VAO =
            Map.of("tam-khoa", "freeze", "chuyen-nhuong", "transfer", "gia-han", "extension", "nang-cap", "upgrade");

    public static String phiDungRa(String db) {
        return db == null ? null : PHI_DUNG_RA.get(db);
    }

    public static String phiDungVao(String fe) {
        return fe == null ? null : PHI_DUNG_VAO.get(fe);
    }

    /* ───────── Trạng thái phiên bản giá (PRD-02) ───────── */

    public static String trangThaiPhienBanRa(String db) {
        return switch (db == null ? "" : db) {
            case "draft" -> "nhap";
            case "expired" -> "het-hieu-luc";
            default -> "dang-hieu-luc";
        };
    }

    /** products.revenue_category đi kèm loại thẻ — dùng cho sổ doanh số. */
    public static String revenueCategoryCuaLoai(String loai) {
        return switch (loai == null ? "" : loai) {
            case MBS -> "MBS";
            case PT -> "PT";
            default -> "RETAIL";
        };
    }

    /* ───────── Loại hình tập & nhóm PT ───────── */

    private static final Map<String, String> LOAI_HINH_RA =
            Map.of("gym_class", "gym-class", "class", "class", "gym", "gym");
    private static final Map<String, String> LOAI_HINH_VAO =
            Map.of("gym-class", "gym_class", "class", "class", "gym", "gym");

    private static final Map<String, String> NHOM_PT_RA =
            Map.of("pt_1_1", "pt-1-1", "pt_1_2", "pt-1-2", "pt_smart", "pt-smart", "pt_promo", "pt-uu-dai");
    private static final Map<String, String> NHOM_PT_VAO =
            Map.of("pt-1-1", "pt_1_1", "pt-1-2", "pt_1_2", "pt-smart", "pt_smart", "pt-uu-dai", "pt_promo");

    public static String loaiHinhRa(String db) {
        return db == null ? null : LOAI_HINH_RA.get(db);
    }

    public static String loaiHinhVao(String fe) {
        return fe == null ? null : LOAI_HINH_VAO.get(fe);
    }

    public static String nhomPtRa(String db) {
        return db == null ? null : NHOM_PT_RA.get(db);
    }

    public static String nhomPtVao(String fe) {
        return fe == null ? null : NHOM_PT_VAO.get(fe);
    }

    /* ───────── Trạng thái ───────── */

    public static final String DANG_BAN = "dang-ban";
    public static final String NGUNG_BAN = "ngung-ban";

    /* ───────── Khuyến mãi đang chạy ───────── */

    /** Khuyến mãi đã lọc "đang chạy", kèm tập sản phẩm nó áp (rỗng = mọi sản phẩm). */
    public record KmDangChay(long id, String kind, BigDecimal value, java.util.Set<Long> productIds) {

        public boolean apCho(long productId) {
            return productIds.isEmpty() || productIds.contains(productId);
        }

        public long giaSauGiam(long giaGoc) {
            // V48: chương trình chỉ tặng kèm không giảm giá.
            if ("gift".equals(kind)) return giaGoc;
            long giam = "percent".equals(kind)
                    ? value.multiply(BigDecimal.valueOf(giaGoc))
                        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue()
                    : value.setScale(0, RoundingMode.HALF_UP).longValue();
            return Math.max(0, giaGoc - giam);
        }
    }

    /* ───────── Tiện ích ───────── */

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

    public static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    /** Tiền VND: DB numeric(18,2), màn hình số nguyên. */
    public static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    public static Double tyLe(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }

    /** 0 hoặc null đều là "không có" với các trường kỳ hạn/số buổi/số người. */
    public static Integer duong(Integer v) {
        return v == null || v <= 0 ? null : v;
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

    /** Bỏ dấu để tìm kiếm không dấu, cùng cách với ô tìm kiếm của frontend. */
    public static String khongDau(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd').replace('Đ', 'D');
        return n.toLowerCase(Locale.ROOT);
    }
}
