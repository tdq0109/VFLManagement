package vn.vfl.crm.dto.sales;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/**
 * Đơn phí dịch vụ (ORD-06) — khớp {@code CRM-VFL/src/features/don-phi-dich-vu/types.ts}.
 * Tiền là số nguyên VND đã gồm thuế; id là chuỗi.
 */
public final class DonPhiDichVuDtos {

    private DonPhiDichVuDtos() {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DongInput(String sanPhamId, Integer soLuong) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TaoDon(
            String khachHangId,
            String locationId,
            /* Yêu cầu thay đổi gói (tạm khóa, chuyển nhượng…) đã duyệt — tùy chọn. */
            String yeuCauId,
            String ghiChu,
            List<DongInput> dong) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ThuTien(
            /* cash | bank_transfer | card | other */
            String phuongThuc,
            /* Bỏ trống = thu đủ phần còn lại. */
            BigDecimal soTien,
            String maThamChieu,
            String ghiChu) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Huy(String lyDo) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Dong(String sanPhamId, String ten, int soLuong, long donGia, long thanhTien) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PhieuThu(String soPhieu, long soTien, String phuongThuc, String luc) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DonPhi(
            String id,
            String maDon,
            /* da-chot | da-huy */
            String trangThai,
            /* chua-thu | thu-mot-phan | da-thu-du */
            String thanhToan,
            String khachHangId,
            String khachHangTen,
            String khachHangSdt,
            String locationId,
            String locationTen,
            String yeuCauId,
            /* transfer | extension | … — loại yêu cầu gắn kèm */
            String loaiYeuCau,
            String ghiChu,
            String ngayTao,
            List<Dong> dong,
            long tongTien,
            long daThu,
            long conLai,
            List<PhieuThu> phieuThu) {}

    public record KetQuaThu(DonPhi don, String soPhieu, long soTien, boolean idempotentReplay) {}
}
