package vn.vfl.crm.dto.customer;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Hồ sơ khách theo SRS v1.0 (SYS-01/06/07/08/10/11) — phần thêm vào màn Khách hàng.
 * Mốc thời gian là chuỗi ISO-8601 UTC; id là chuỗi như các màn mới khác.
 */
public final class HoSoKhachViews {

    private HoSoKhachViews() {}

    /**
     * Một hồ sơ khớp khi tra cứu / dò trùng. {@code daChe} = khách không thuộc phạm vi của người
     * xem: chỉ có họ tên và SĐT đã che một phần (SYS-10), không mở được hồ sơ đầy đủ.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record KhachTimThay(
            String id,
            String maKhach,
            String hoTen,
            String soDienThoai,
            boolean daChe,
            boolean ngungDung) {}

    public record KhachRutGon(String id, String maKhach, String hoTen) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record YeuCauDoiTen(
            String id,
            String khachHangId,
            String maKhach,
            String hoTenCu,
            String hoTenMoi,
            String lyDo,
            String trangThai,
            String nguoiYeuCau,
            String yeuCauLuc,
            String nguoiDuyet,
            String duyetLuc,
            String ghiChuDuyet) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TrangThaiDongY(boolean dongY, String luc, String nguoiGhi) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongDongY(
            String id,
            String loai,
            boolean dongY,
            String mucDich,
            String nguon,
            String ghiChu,
            String nguoiGhi,
            String luc) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    /**
     * The guardian: a linked customer profile (id, maKhach set), or details typed on the child's profile
     * (V93, id null). cccdCuoi4 = last 4 characters of the typed ID / passport number.
     */
    public record GiamHo(String id, String maKhach, String hoTen, String soDienThoai, String quanHe, String cccdCuoi4) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NgungDung(String luc, String lyDo, String nguoi, KhachRutGon giuLai) {}

    /** Phần SRS của một hồ sơ, đọc kèm màn chi tiết khách. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HoSoSrs(
            /* SYS-06: đã có hợp đồng ký → đổi họ tên cần Quản lý CLB duyệt */
            boolean khoaTen,
            YeuCauDoiTen yeuCauDoiTenDangCho,
            /* người xem duyệt được yêu cầu đổi tên / ngừng dùng hồ sơ này */
            boolean duyetDoiTenDuoc,
            boolean ngungDungDuoc,
            TrangThaiDongY dongYDuLieu,
            TrangThaiDongY dongYTiepThi,
            List<DongDongY> lichSuDongY,
            /* SYS-08 */
            Integer tuoi,
            boolean canGiamHo,
            GiamHo giamHo,
            List<KhachRutGon> duocGiamHo,
            /* SYS-11 */
            NgungDung ngungDung) {}

    /* ---------- Lệnh ---------- */

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GhiDongY(String loai, Boolean dongY, String mucDich, String ghiChu) {}

    /**
     * nguoiGiamHoId set → link that customer profile. Otherwise hoTen set → store the typed details (V93); cccd
     * blank keeps the stored number. Both blank → remove the guardian.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GanGiamHo(String nguoiGiamHoId, String quanHe, String hoTen, String soDienThoai, String cccd) {
        public GanGiamHo(String nguoiGiamHoId, String quanHe) {
            this(nguoiGiamHoId, quanHe, null, null, null);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LenhNgungDung(String giuLaiId, String lyDo) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DuyetDoiTen(Boolean dongY, String ghiChu) {}
}
