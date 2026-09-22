package vn.vfl.crm.dto.voucher;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Dữ liệu trả về cho tab Voucher của màn Sản phẩm.
 * Cùng quy ước với nhóm Lead và Sản phẩm: id là chuỗi, tiền là số nguyên VND
 * (chưa VAT), tỉ lệ là số thực 0–1, ngày là {@code yyyy-MM-dd}, field null
 * không ghi ra.
 */
public final class VoucherViews {

    private VoucherViews() {}

    /** Một đợt phát hành. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DotVoucher(
            String id,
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
            boolean choPhaSan,
            boolean kichHoat,
            /* Rỗng/bỏ trống = áp mọi sản phẩm. */
            List<String> sanPhamIds,
            /* Số mã lẻ đã sinh (đợt mã dùng chung luôn là 0). */
            long daPhatHanh,
            /* Số lượt đã tiêu — đếm trên voucher_redemptions. */
            long daDung,
            /* Còn bao nhiêu lượt; null = không giới hạn tổng. */
            Long conLai) {}

    /** Một mã lẻ. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MaVoucher(
            String id,
            String ma,
            String dotId,
            String dotMa,
            String dotTen,
            String khachHangId,
            String khachHangTen,
            /* chua-dung | da-dung | thu-hoi | het-han */
            String trangThai,
            String phatHanhLuc,
            String dungLuc,
            String thuHoiLuc,
            String lyDoThuHoi) {}

    /**
     * Kết quả kiểm một mã trước khi tiêu.
     * {@code hopLe = false} thì {@code lyDo} nói vì sao, và mọi số còn lại là 0
     * — màn cứ hiện thẳng {@code lyDo}, không phải tự đoán.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record KetQuaKiemMa(
            boolean hopLe,
            String lyDo,
            DotVoucher dot,
            String voucherId,
            long soTienGiam,
            Integer tangBuoi,
            Integer tangThang,
            Integer tangNgay,
            /* Mức sau giảm đã xuống dưới giá sàn của sản phẩm. */
            boolean duoiGiaSan,
            /* Phải Giám đốc duyệt mới tiêu được (chỉ khi đợt cho phép phá sàn). */
            boolean canDuyet) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}
}
