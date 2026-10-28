package vn.vfl.crm.service.membership;

import vn.vfl.crm.entity.membership.Membership;

import java.util.Optional;
import java.util.Set;

/**
 * Luật huỷ gói dùng chung cho lúc lập yêu cầu và lúc áp dụng (MEM-10, PTP-09) — một chỗ, để hai
 * bước không bao giờ trả lời khác nhau cho cùng một gói.
 */
public final class HuyGoiLuat {

    private HuyGoiLuat() {
    }

    /** MEM-10: Chờ kích hoạt (pending / scheduled), Đang hiệu lực, Tạm khoá. */
    private static final Set<String> HUY_DUOC = Set.of("pending", "scheduled", "active", "frozen");

    /** Gói PT là {@code memberships} sinh từ sản phẩm {@code pt_package}. */
    public static boolean laGoiPt(Membership m) {
        return Optional.ofNullable(m)
                .map(Membership::getOrderItem)
                .map(oi -> oi.getProductVersion())
                .map(pv -> pv.getProduct())
                .map(p -> "pt_package".equals(p.getProductType()))
                .orElse(false);
    }

    /** PTP-09 thêm "Hết buổi" ({@code exhausted}) cho gói PT. */
    public static boolean huyDuoc(String trangThai, boolean laGoiPt) {
        return HUY_DUOC.contains(trangThai) || (laGoiPt && "exhausted".equals(trangThai));
    }

    /**
     * Bên khởi xướng: FE gửi {@code khach | clb} (từ vựng đợt C), DB lưu {@code customer | club}.
     * Nhận cả hai cách viết để client cũ / công cụ gọi thẳng DB-term không vỡ.
     *
     * @return giá trị DB, hoặc {@code null} nếu không hợp lệ
     */
    public static String benKhoiXuongDb(String vao) {
        if (vao == null) {
            return null;
        }
        return switch (vao.trim()) {
            case "khach", "customer" -> "customer";
            case "clb", "club" -> "club";
            default -> null;
        };
    }

    /** DB → FE. */
    public static String benKhoiXuongFe(String db) {
        if (db == null) {
            return null;
        }
        return switch (db) {
            case "customer" -> "khach";
            case "club" -> "clb";
            default -> db;
        };
    }
}
