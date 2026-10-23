package vn.vfl.crm.dto.trial;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Vé trải nghiệm (CRM-08, CHK-05) — khớp {@code CRM-VFL/src/features/ve-trai-nghiem/types.ts}.
 * Tiền là số nguyên VND đã gồm thuế; thời điểm là chuỗi giờ VN "yyyy-MM-dd HH:mm".
 */
public final class VeTraiNghiemDtos {

    private VeTraiNghiemDtos() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CapVe(String sanPhamId, String locationId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VaoCua(String locationId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Huy(String lyDo) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ThuTien(String phuongThuc, String maThamChieu) {}

    /** Một loại vé đang cấp / bán được. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LoaiVe(
            String sanPhamId,
            String ten,
            /* mbs | pt | class */
            String dichVu,
            /* theo-buoi | theo-ngay */
            String cachTinh,
            Integer soBuoi,
            Integer soNgay,
            /* ngay-cap | lan-dau */
            String tinhTu,
            Integer hanDung,
            long gia,
            int gioiHanMoiKhach,
            /* Chỉ khi hỏi theo một khách. */
            Integer daNhan,
            Boolean conNhanDuoc,
            List<String> locationIds) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LuotDung(String luc, String loai, String locationTen, int truBuoi) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Ve(
            String id,
            String ma,
            String sanPhamId,
            String tenLoai,
            String dichVu,
            String cachTinh,
            Integer soBuoi,
            int daDung,
            Integer conLai,
            Integer soNgay,
            String tinhTu,
            /* cho-thu-tien | con-hieu-luc | da-dung-het | het-han | da-huy */
            String trangThai,
            String khachHangId,
            String leadId,
            String locationId,
            String locationTen,
            String ngayCap,
            String nguoiCap,
            /* Hết hạn từ thời điểm này (loại trừ). Vé "từ lần dùng đầu" chưa dùng: hạn kích hoạt. */
            String hanDen,
            String lanDauDung,
            long gia,
            String donId,
            String maDon,
            long conPhaiThu,
            String lyDoHuy,
            List<LuotDung> lichSu) {}

    public record KetQuaVaoCua(Ve ve, int truBuoi, boolean vaoLaiTrongNgay) {}
}
