package vn.vfl.crm.dto.sales;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Hình dạng dây của duyệt giảm tay vượt hạn mức (ORD-01, RV-T25) — {@code /api/v1/duyet-giam}.
 *
 * <p>Quy ước như màn Hợp đồng: id là chuỗi, tiền là số đồng nguyên, thời điểm ISO-8601 UTC. Trạng thái
 * theo từ vựng đợt C ({@code TuVungDotC}): {@code cho-duyet | da-duyet | tu-choi | da-huy}; cấp
 * {@code L1} (Quản lý CLB) / {@code L2} (Ban điều hành).
 */
public final class GiamTayViews {

    private GiamTayViews() {
    }

    public record Nguoi(String id, String ten) {
    }

    /**
     * Một yêu cầu duyệt.
     *
     * @param giaNiemYet tổng giá niêm yết của đơn — mẫu số của {@code tyLe}
     * @param giamKhac   khuyến mại + voucher đã áp trước giảm tay (để người duyệt thấy trần còn lại)
     * @param duocDuyet  người đang xem duyệt / từ chối được (đúng cấp tại CLB, còn chờ; người lập cũng duyệt được từ 14/12)
     * @param duocRut    người đang xem là người lập và yêu cầu còn chờ
     * @param conHieuLuc yêu cầu khớp báo giá hiện tại (vân tay + số tiền); false = báo giá đã sửa
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record YeuCau(
            String id,
            String hopDongId,
            String maHopDong,
            String donHangId,
            String khachTen,
            String locationId,
            String locationTen,
            long giaNiemYet,
            long soTienGiam,
            double tyLe,
            long giamKhac,
            String cap,
            String lyDo,
            String trangThai,
            Nguoi nguoiLap,
            String luc,
            Nguoi nguoiDuyet,
            String lucDuyet,
            String ghiChu,
            boolean duocDuyet,
            boolean duocRut,
            boolean conHieuLuc) {
    }

    /** {@code GET /api/v1/contracts/{id}/duyet-giam}: tình trạng chặn chốt bán + yêu cầu mới nhất. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CuaHopDong(
            /** {@code khong-can | cho-duyet | da-duyet | tu-choi}. */
            String tinhTrang,
            YeuCau yeuCau) {
    }

    /** Thân lệnh duyệt / từ chối. Từ chối bắt buộc {@code ghiChu}. */
    public record GhiChu(String ghiChu) {
    }

    /**
     * The company's discount limits, sent with the price preview. Same for every role.
     *
     * @param tyLe     total discount rate applied without approval (0..1)
     * @param tranTong hard ceiling of the total discount rate, even with approval (0..1)
     */
    public record HanMuc(double tyLe, double tranTong) {
    }
}
