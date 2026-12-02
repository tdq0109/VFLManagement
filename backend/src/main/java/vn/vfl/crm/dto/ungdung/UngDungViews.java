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

    public record Hlv(String id, String hoTen) {}

    /** {@code khachTen} chỉ gửi cho HLV. {@code thaoTac}: những nút người đang xem bấm được. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Buoi(String id, String goiId, String hlvId, String hlvTen, String khachTen, String locationId,
                       String locationTen, String batDau, String ketThuc, String trangThai, String loaiBuoi,
                       boolean daTruBuoi, String hanDoiLich, List<String> thaoTac) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DatLich(String goiId, String participantId, String hlvId, String batDau,
                          Integer thoiLuongPhut, String ghiChu) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiLich(String batDau) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Huy(String lyDo) {}
}
