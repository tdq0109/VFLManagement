package vn.vfl.crm.dto.sanpham;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * Dữ liệu trả về cho màn Sản phẩm — khớp từng field với
 * {@code CRM-VFL/src/features/san-pham/types.ts}.

 * Quy ước: id là chuỗi, tiền là số nguyên VND (chưa VAT), tỷ lệ là số thực 0–1.
 * Field null không được ghi ra (tương đương {@code undefined} phía TS).

 * Hệ thống chỉ bán MỘT mức giá niêm yết (từ 26/09/2026): không còn giá sàn,
 * trần ưu đãi hay cảnh báo biên — chỉ khuyến mãi / voucher mới giảm giá.

 * Một {@link SanPham} là một sản phẩm GỘP với version đang hiệu lực của nó:
 * frontend làm việc trên bảng giá phẳng, còn DB giữ lịch sử giá theo
 * {@code product_versions}. Đổi giá là sinh version mới, không sửa version cũ.
 */
public final class SanPhamViews {

    private SanPhamViews() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SanPham(
            String id,
            /* Phiên bản giá đang hiệu lực; form hợp đồng phải gửi ID này cho pricing preview. */
            String phienBanId,
            String maSanPham,
            String ten,
            /* mbs | pt | ban-le */
            String loai,
            String moTa,
            /* products.list_price_gross — giá treo bảng, chưa VAT. */
            long giaNiemYet,
            Double thueSuat,
            /* gym-class | class | gym — chỉ thẻ hội viên. */
            String loaiHinh,
            /* pt-1-1 | pt-1-2 | pt-smart | pt-uu-dai — chỉ gói PT. */
            String nhomPt,
            Integer soThang,
            Integer thoiHanNgay,
            Integer soBuoi,
            Integer soNguoi,
            Integer gioiHanMoiNguoi,
            /**
             * Phiên bản giá kèm theo có ĐANG trong thời gian hiệu lực không.
             *
             * <p>Truy vấn danh mục cố ý trả về version mới nhất KỂ CẢ khi đã đóng, để màn Sản
             * phẩm vẫn hiện được giá cuối cùng của hàng ngừng bán. Nhưng form hợp đồng cần
             * biết "bán được ngay bây giờ không" — hai câu hỏi khác nhau trên cùng một bản ghi.
             *
             * <p>Thiếu cờ này (bản trước 24/09) thì sản phẩm hết hiệu lực vẫn nằm trong ô chọn
             * của form hợp đồng, preview cũ còn trả 200, và người dùng chỉ biết mình chọn sai
             * lúc bấm Lưu.
             */
            boolean phienBanConHieuLuc,
            /* Rỗng = bán ở mọi CLB. */
            List<String> locationIds,
            List<String> locationNames,
            /* dang-ban | ngung-ban */
            String trangThai,
            /* yyyy-MM-dd */
            String ngayTao,
            /* PRD-01 "có cần hợp đồng" (V36). */
            boolean canHopDong,
            /* PRD-02: nhap | dang-hieu-luc | het-hieu-luc — của phiên bản kèm theo. */
            String phienBanTrangThai,
            /* Chỉ vé trải nghiệm. */
            VeTraiNghiem ve,
            /* Phiên bản giá đã lên lịch, chưa tới ngày hiệu lực. */
            PhienBanNhap phienBanNhap,
            /* Phí dịch vụ dùng cho: tam-khoa | chuyen-nhuong | gia-han. */
            String phiDung,
            /* 03/11 — % tối thiểu phải thu để phát hành / ký / kích hoạt (100 = thu đủ). */
            int thuToiThieuPhanTram,
            /* S-15: minimum amount (VND) to collect; when present it replaces thuToiThieuPhanTram. */
            Long activationMinAmount) {}

    /** Cấu hình một loại vé trải nghiệm (CRM-08, RV-T21/T22). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VeTraiNghiem(
            /* mbs | pt | class */
            String dichVu,
            /* theo-buoi | theo-ngay */
            String cachTinh,
            Integer soBuoi,
            Integer soNgay,
            /* ngay-cap | lan-dau — vé theo ngày */
            String tinhTu,
            /* Hạn dùng (ngày) tính từ ngày cấp. */
            Integer hanDung) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PhienBanNhap(String id, int soPhienBan, long giaNiemYet, Double thueSuat, String hieuLucTu) {}

    /** Một dòng lịch sử phiên bản giá (PRD-02). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PhienBan(
            String id,
            int soPhienBan,
            long giaNiemYet,
            Double thueSuat,
            Integer soThang,
            Integer thoiHanNgay,
            /* yyyy-MM-dd HH:mm, giờ VN */
            String hieuLucTu,
            String hieuLucDen,
            /* nhap | dang-hieu-luc | het-hieu-luc */
            String trangThai,
            /* Số dòng đơn đã bán theo phiên bản này — > 0 thì không sửa / xoá được (BR-36). */
            long soDongDon,
            VeTraiNghiem ve) {}

    public record TongQuanLoai(long tong, long dangBan) {}

    /** Đếm trên TOÀN danh mục, không phải trang đang xem. */
    public record TongQuanSanPham(
            long tong,
            long dangBan,
            Map<String, TongQuanLoai> theoLoai,
            long soKhuyenMaiDangChay) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record KhuyenMai(
            String id,
            String ma,
            String ten,
            /* phan-tram | so-tien | tang-kem (V48: chỉ tặng kèm, giaTri = 0) */
            String loaiGiam,
            /* BigDecimal: giá trị giảm ra khỏi hệ thống đúng như đã lưu, không qua double. */
            java.math.BigDecimal giaTri,
            /* yyyy-MM-dd */
            String tuNgay,
            String denNgay,
            /* Rỗng/bỏ trống = áp mọi sản phẩm. */
            List<String> sanPhamIds,
            boolean kichHoat,
            /* V48 — quà tặng kèm (mọi kiểu đều có thể kèm). 0 / null = không tặng. */
            int tangThang,
            int tangBuoi,
            String quaTang,
            /* V80 — gift days. */
            int tangNgay) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}

    /** Kết quả bổ sung hạn dùng: phiên bản đã sửa và số gói cùng phiên bản đang chờ kích hoạt. */
    public record KetQuaBoSungThoiHan(String phienBanId, String sanPham, int soThang, int soGoiCho) {}

    /** S-15: result of a bulk threshold change; skipped products keep their threshold. */
    public record ActivationThresholdResult(int updated, List<SkippedProduct> skipped) {}

    public record SkippedProduct(String productId, String name, String reason) {}
}
