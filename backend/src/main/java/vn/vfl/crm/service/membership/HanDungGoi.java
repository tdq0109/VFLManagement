package vn.vfl.crm.service.membership;

import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;

import java.time.OffsetDateTime;

/**
 * Thời hạn (hạn dùng) của gói sinh từ một dòng đơn — một chỗ tính duy nhất cho kích hoạt, kiểm điều
 * kiện, màn Hợp đồng và bản in.
 *
 * <p><b>Gói PT tính hạn theo số buổi:</b> mỗi buổi PT có hạn {@value #NGAY_MOI_BUOI_PT} ngày, nhân
 * theo số buổi. Phần của gói đã nằm sẵn trên phiên bản giá ({@code duration_days = số buổi × 4},
 * màn Sản phẩm tự tính, V50 sửa các bản cũ). Buổi PT tặng kèm của dòng ({@code bonus_sessions})
 * cũng là buổi, nên cộng thêm {@code bonus_sessions × 4} ngày ở đây. Tháng / ngày tặng của dòng
 * (khuyến mãi) vẫn cộng như mọi gói khác.
 *
 * <p>Gói khác: tháng + ngày của phiên bản giá, cộng tháng + ngày tặng của dòng.
 */
public final class HanDungGoi {

    /** Mỗi buổi PT có hạn 4 ngày. */
    public static final int NGAY_MOI_BUOI_PT = 4;

    private HanDungGoi() {}

    /** Tổng thời hạn: cộng {@code thang} tháng rồi {@code ngay} ngày. Cả hai 0 = không có thời hạn. */
    public record ThoiHan(int thang, int ngay) {
        public boolean coThoiHan() {
            return thang + ngay > 0;
        }

        /** Mốc hết hạn (loại trừ) của khoảng nửa mở {@code [tu, ketThuc)}. */
        public OffsetDateTime ketThuc(OffsetDateTime tu) {
            return tu.plusMonths(thang).plusDays(ngay);
        }
    }

    public static boolean laGoiPt(ProductVersion pv) {
        return pv != null && pv.getProduct() != null && "pt_package".equals(pv.getProduct().getProductType());
    }

    /** Số ngày hạn dùng của {@code soBuoi} buổi PT; null / âm = 0. */
    public static int ngayTheoBuoi(Integer soBuoi) {
        return soBuoi == null || soBuoi <= 0 ? 0 : soBuoi * NGAY_MOI_BUOI_PT;
    }

    /** Số ngày do buổi PT tặng của dòng mang lại; dòng không phải gói PT = 0. */
    public static int ngayTuBuoiTang(OrderItem item) {
        if (item == null || !laGoiPt(item.getProductVersion())) return 0;
        return ngayTheoBuoi(item.getBonusSessions());
    }

    /** Thời hạn gói sinh từ dòng: phiên bản giá + phần tặng của dòng (kể cả buổi PT tặng). */
    public static ThoiHan cuaDong(OrderItem item) {
        ProductVersion pv = item.getProductVersion();
        int thang = khong(pv == null ? null : pv.getDurationMonths()) + khong(item.getBonusMonths());
        int ngay = khong(pv == null ? null : pv.getDurationDays()) + khong(item.getBonusDays())
                + ngayTuBuoiTang(item);
        return new ThoiHan(thang, ngay);
    }

    private static int khong(Integer n) {
        return n == null || n < 0 ? 0 : n;
    }
}
