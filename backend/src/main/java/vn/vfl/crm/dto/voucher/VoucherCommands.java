package vn.vfl.crm.dto.voucher;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Thân request các lệnh ghi của tab Voucher.
 *
 * Hệ thống chỉ bán một mức giá niêm yết (từ 26/09/2026): không còn cờ cho phép /
 * duyệt giảm dưới giá sàn — client cũ còn gửi thì bị bỏ qua (ignoreUnknown).
 */
public final class VoucherCommands {

    private VoucherCommands() {}

    /** Tạo / sửa đợt phát hành. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DotInput(
            String ma,
            String ten,
            /* chung | ma-le */
            String loai,
            /* so-tien | phan-tram | tang-them */
            String loaiUuDai,
            Long soTienGiam,
            Double phanTramGiam,
            Long giamToiDa,
            Integer tangBuoi,
            Integer tangThang,
            Integer tangNgay,
            String tuNgay,
            String denNgay,
            Long donToiThieu,
            Integer gioiHanTong,
            Integer gioiHanMoiKhach,
            Boolean kichHoat,
            List<String> sanPhamIds) {}

    /**
     * Phát hành mã lẻ cho một đợt {@code ma-le}.
     *
     * Gửi {@code soLuong} để sinh N mã vô danh, hoặc {@code khachHangIds} để
     * phát đích danh mỗi khách một mã. Gửi cả hai thì danh sách khách thắng.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PhatHanhInput(Integer soLuong, List<String> khachHangIds) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ThuHoiInput(String lyDo) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiKichHoat(Boolean kichHoat) {}

    /**
     * Kiểm mã, và tiêu mã.
     *
     * {@code soTien} là tiền hàng CHƯA VAT của phần mà voucher áp vào — cùng
     * đơn vị với giá niêm yết, đúng như mọi phép tính giá khác trong hệ.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KiemMaInput(
            String ma,
            String khachHangId,
            String sanPhamId,
            Long soTien) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SuDungInput(
            String ma,
            String khachHangId,
            String sanPhamId,
            Long soTien,
            String hopDongId) {}
}
