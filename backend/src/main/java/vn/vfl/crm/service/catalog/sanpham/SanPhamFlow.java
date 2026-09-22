package vn.vfl.crm.service.catalog.sanpham;

import vn.vfl.crm.dto.sanpham.SanPhamViews;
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
 * Luật dùng chung của màn Sản phẩm: ánh xạ mã DB ↔ mã frontend, và bốn cảnh báo
 * của danh mục.
 *
 * Cảnh báo phải khớp từng chữ với {@code canhBaoSanPham()} trong
 * {@code CRM-VFL/src/features/san-pham/gia.ts} (và {@code canhBaoCua} của
 * tools/mock-dotnet.mjs): màn tô lại trên từng dòng, máy chủ đếm và lọc. Hai
 * nơi cùng luật — sửa một bên thì sửa nốt bên kia.
 */
public final class SanPhamFlow {

    private SanPhamFlow() {}

    /* ───────── Loại thẻ: products.product_type ↔ `loai` ───────── */

    public static final String MBS = "mbs";
    public static final String PT = "pt";
    public static final String BAN_LE = "ban-le";

    /** Thứ tự hiện trên màn (LOAI_SAN_PHAM_ORDER bên frontend). */
    public static final List<String> LOAI_ORDER = List.of(MBS, PT, BAN_LE);

    public static String loaiCuaProductType(String productType) {
        if ("membership_plan".equals(productType)) return MBS;
        if ("pt_package".equals(productType)) return PT;
        return BAN_LE;
    }

    /** Bán lẻ gom day_pass + retail; sản phẩm mới mặc định là retail. */
    public static String productTypeCuaLoai(String loai) {
        return switch (loai == null ? "" : loai) {
            case MBS -> "membership_plan";
            case PT -> "pt_package";
            case BAN_LE -> "retail";
            default -> null;
        };
    }

    /** products.revenue_category đi kèm loại thẻ — dùng cho sổ doanh số. */
    public static String revenueCategoryCuaLoai(String loai) {
        return switch (loai == null ? "" : loai) {
            case MBS -> "membership";
            case PT -> "pt";
            default -> "retail";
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

    /* ───────── Cảnh báo ───────── */

    public static final String CB_CHUA_GIA_SAN = "chua-gia-san";
    public static final String CB_BIEN_MONG = "bien-mong";
    public static final String CB_KM_PHA_SAN = "km-pha-san";
    public static final String CB_NGUNG_BAN = "ngung-ban";

    public static final List<String> CANH_BAO_ORDER =
            List.of(CB_CHUA_GIA_SAN, CB_KM_PHA_SAN, CB_BIEN_MONG, CB_NGUNG_BAN);

    /** Dưới ngưỡng này thì một nhịp giảm giá là chạm sàn. Cùng số với BIEN_MONG
        của frontend và mock. */
    public static final double BIEN_MONG = 0.15;

    /** Khuyến mãi đã lọc "đang chạy", kèm tập sản phẩm nó áp (rỗng = mọi sản phẩm). */
    public record KmDangChay(long id, String kind, BigDecimal value, java.util.Set<Long> productIds) {

        public boolean apCho(long productId) {
            return productIds.isEmpty() || productIds.contains(productId);
        }

        public long giaSauGiam(long giaGoc) {
            long giam = "percent".equals(kind)
                    ? value.multiply(BigDecimal.valueOf(giaGoc))
                        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValue()
                    : value.setScale(0, RoundingMode.HALF_UP).longValue();
            return Math.max(0, giaGoc - giam);
        }
    }

    /**
     * Danh sách mã cảnh báo của một sản phẩm. Chỉ xét GIÁ và TRẠNG THÁI BÁN:
     * doanh số thuộc màn Báo cáo & thống kê, không phải màn này.
     */
    public static List<String> canhBaoCua(SanPhamViews.SanPham sp, List<KmDangChay> kmDangChay) {
        /* Hàng ngừng bán không xét giá nữa — nhắc cũng không sửa gì. */
        if (NGUNG_BAN.equals(sp.trangThai())) return List.of(CB_NGUNG_BAN);

        java.util.List<String> ra = new java.util.ArrayList<>(2);
        long niemYet = sp.giaNiemYet();
        long san = sp.giaSan();
        if (san <= 0) {
            ra.add(CB_CHUA_GIA_SAN);
        } else if (niemYet > 0 && (double) (niemYet - san) / niemYet < BIEN_MONG) {
            ra.add(CB_BIEN_MONG);
        }
        if (san > 0) {
            long id = Long.parseLong(sp.id());
            for (KmDangChay km : kmDangChay) {
                if (km.apCho(id) && km.giaSauGiam(niemYet) < san) {
                    ra.add(CB_KM_PHA_SAN);
                    break;
                }
            }
        }
        return ra;
    }

    /* ───────── Ngưỡng bán thấp nhất: tiền ↔ phần trăm ─────────

       Giá sàn và trần ưu đãi là MỘT ngưỡng, hai đơn vị (quyết định 19/09): cột
       giá sàn là giá ưu đãi thấp nhất, nhìn vào đó là biết bán thấp nhất bao
       nhiêu. Người dùng nhập ô nào cũng được, ô kia suy ra — nhưng TIỀN là bản
       gốc, vì phần trăm chỉ lưu được 4 chữ số thập phân (numeric(5,4)). */

    /** Giá sàn suy từ trần ưu đãi: niêm yết × (1 − u), làm tròn tới đồng. */
    public static BigDecimal giaSanTu(long giaNiemYet, BigDecimal uuDai) {
        if (uuDai == null) return null;
        return BigDecimal.valueOf(giaNiemYet)
                .multiply(BigDecimal.ONE.subtract(uuDai))
                .setScale(0, RoundingMode.HALF_UP);
    }

    /** Trần ưu đãi suy từ giá sàn: (niêm yết − sàn) / niêm yết. */
    public static BigDecimal uuDaiTu(long giaNiemYet, BigDecimal giaSan) {
        if (giaSan == null || giaNiemYet <= 0) return null;
        return BigDecimal.valueOf(giaNiemYet).subtract(giaSan)
                .divide(BigDecimal.valueOf(giaNiemYet), 4, RoundingMode.HALF_UP);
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
