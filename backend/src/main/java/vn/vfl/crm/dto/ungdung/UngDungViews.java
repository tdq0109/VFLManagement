package vn.vfl.crm.dto.ungdung;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Dữ liệu cho Mini App A One. Cố ý gọn hơn {@code LichPtViews}: hội viên không nhận số điện thoại,
 * ghi chú nội bộ, lead hay mã quyền của màn CRM.
 */
public final class UngDungViews {

    private UngDungViews() {}

    /** {@code vaiTro}: hoi-vien | hlv. {@code ma}: mã đăng nhập thử đặt trên máy chủ. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DangNhapThu(String soDienThoai, String ma, String vaiTro) {}

    public record Phien(String token, long hetHanSauGiay, String vaiTro, String ten) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Goi(String goiId, String participantId, String tenGoi, String trangThai, String hlvPhuTrachId,
                      String hlvPhuTrachTen, String locationId, String locationTen, boolean khongGioiHan,
                      Integer tong, int daDung, Integer conLai, Integer khaDung, String hetHan, boolean datDuoc) {}

    public record ToiLa(String vaiTro, String ten, List<Goi> goi) {}

    /** Gói HLV phụ trách, để đặt hộ. Có tên hội viên, KHÔNG có số điện thoại. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoiHlv(String goiId, String participantId, String khachTen, String tenGoi, String locationTen,
                         boolean khongGioiHan, Integer conLai, Integer khaDung, String hetHan, boolean datDuoc) {}

    /** {@code dangKy}: null | buoi | ca-khoa. {@code thaoTac}: dang-ky, huy. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LopBuoi(String id, String ten, String danhMucTen, String batDau, String ketThuc, String hlvTen,
                          String studioTen, String locationTen, String trangThai, int siSoToiDa, int soDangKy,
                          String dangKy, String hanHuy, List<String> thaoTac) {}

    public record HocVien(String dangKyId, String khachTen, boolean caKhoa) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HocVienChon(String khachId, String hoTen, String maKhach) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ThemHocVien(String khachId) {}

    public record Clb(String id, String ten) {}

    /** {@code tuHuyDuoc}: lịch chặn do chính HLV tạo (quản lý tạo thì chỉ xem). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Ban(String id, String batDau, String ketThuc, String lyDo, boolean tuHuyDuoc) {}

    public record GioBan(List<Clb> clb, List<Ban> ban) {}

    /** {@code batDau} / {@code ketThuc}: HH:mm theo giờ CLB. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BaoBan(String locationId, String ngay, String batDau, String ketThuc, String lyDo) {}

    public record Hlv(String id, String hoTen) {}

    /** {@code khachTen} chỉ gửi cho HLV. {@code thaoTac}: những nút người đang xem bấm được. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Buoi(String id, String goiId, String hlvId, String hlvTen, String khachTen, String locationId,
                       String locationTen, String batDau, String ketThuc, String trangThai, String loaiBuoi,
                       boolean daTruBuoi, String hanDoiLich, List<String> thaoTac,
                       String customerConfirmedAt, boolean canConfirm) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DatLich(String goiId, String participantId, String hlvId, String batDau,
                          Integer thoiLuongPhut, String ghiChu) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiLich(String batDau) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Huy(String lyDo) {}
}
