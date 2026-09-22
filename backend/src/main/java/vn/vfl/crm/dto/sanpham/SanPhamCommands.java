package vn.vfl.crm.dto.sanpham;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Thân request của các lệnh ghi màn Sản phẩm — khớp
 * {@code CRM-VFL/src/features/san-pham/types.ts} và {@code api.ts}.

 * Kiểm tra dữ liệu làm trong service để trả lỗi field bằng tiếng Việt đúng tên
 * field frontend đang gắn.
 */
public final class SanPhamCommands {

    private SanPhamCommands() {}

    /** POST /san-pham và PUT /san-pham/{id}. Giá sàn KHÔNG nằm ở đây — đặt qua
        endpoint riêng vì cần quyền cao hơn. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SanPhamInput(
            String ten,
            String loai,
            String moTa,
            Long giaNiemYet,
            Double thueSuat,
            Double uuDaiToiDa,
            String loaiHinh,
            String nhomPt,
            Integer soThang,
            Integer thoiHanNgay,
            Integer soBuoi,
            Integer soNguoi,
            Integer gioiHanMoiNguoi,
            List<String> locationIds) {}

    /** Đặt ngưỡng bán thấp nhất. Gửi tiền, gửi phần trăm, hay gửi cả hai đều
        được — gửi cả hai thì TIỀN thắng, phần trăm tính lại từ tiền. Không gửi
        gì (hoặc giá sàn 0) = xoá ngưỡng. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DatGiaSan(Long giaSan, Double uuDaiToiDa) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiTrangThai(String trangThai) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KhuyenMaiInput(
            String ma,
            String ten,
            /* phan-tram | so-tien */
            String loaiGiam,
            /* BigDecimal, KHÔNG phải Double: đây là giá trị tiền hoặc phần trăm giảm, và
               double không biểu diễn chính xác được số thập phân thập cơ. Jackson đọc thẳng số
               JSON vào BigDecimal theo đúng chữ số trong payload, nên frontend không phải đổi. */
            java.math.BigDecimal giaTri,
            String tuNgay,
            String denNgay,
            List<String> sanPhamIds,
            Boolean kichHoat) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiKichHoat(Boolean kichHoat) {}
}
