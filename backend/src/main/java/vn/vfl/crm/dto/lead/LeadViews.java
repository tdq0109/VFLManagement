package vn.vfl.crm.dto.lead;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;
import java.util.Map;

/**
 * Dữ liệu trả về cho màn Khách tiềm năng — khớp từng field với
 * {@code CRM-VFL/src/features/lead/types.ts}.
 *
 * Quy ước: id và mốc thời gian là chuỗi (ISO-8601, UTC), tiền là số nguyên VND.
 * Field null không được ghi ra (tương đương {@code undefined} phía TS).
 */
public final class LeadViews {

    private LeadViews() {}

    /** customers — phần màn Lead cần. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record KhachHang(
            String id,
            String maKhach,
            String hoTen,
            String soDienThoai,
            String facebookUrl,
            String facebookPsid,
            boolean coSo,
            /* customers.notes — ghi chú theo khách, dùng chung mọi màn. */
            String ghiChu) {}

    /** lead_sources */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NguonLead(String id, String ma, String ten) {}

    /** source_details */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NguonChiTiet(String id, String nguonId, String ma, String ten) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NhanVienRutGon(String id, String hoTen, String vaiTro, String locationId) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DichVu(String id, String ten) {}

    /** consultation_appointments */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LichHen(
            String id,
            String batDau,
            String ketThuc,
            String nhanVienId,
            String nhanVienTen,
            /* scheduled | arrived | no_show | cancelled */
            String trangThai,
            String ghiChu) {}

    /** club_visits */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LuotDen(
            String id,
            String denLuc,
            String roiLuc,
            String leTanTen,
            String saleTen,
            String ptTen,
            String ketQua) {}

    /** bookings (is_trial) + sessions */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BuoiTapThu(
            String id,
            String maTapThu,
            /* club | pt */
            String loai,
            String batDau,
            String hlvId,
            String hlvTen,
            /* booked | checked_in | completed | no_show | cancelled */
            String trangThai,
            /* hai-long | can-nhac | khong-phu-hop */
            String ketQua) {}

    /** orders gắn lead */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HopDongRutGon(
            String id,
            String maHopDong,
            String tenGoi,
            long tongTien,
            long daThu,
            String locationId,
            String phieuThuId,
            String maPhieuThu) {}

    /**
     * Sản phẩm bán được ở bước chốt — bản rút gọn của màn Sản phẩm, phục vụ form
     * lập hợp đồng ngay trong màn Lead.
     *
     * Mọi giá đều CHƯA VAT, giống phần còn lại của hệ thống; {@code thueSuat} để
     * màn tự cộng VAT lúc hiển thị. {@code giaSan} null = chưa đặt giá sàn.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SanPhamBan(
            String id,
            String phienBanId,
            String ma,
            String ten,
            /* mbs | pt | ban-le */
            String loai,
            long giaNiemYet,
            Long giaSan,
            double thueSuat,
            int thoiHanThang,
            int thoiHanNgay) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record HoatDongGanNhat(String loai, String luc, String ketQua) {}

    /** Một dòng danh sách. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LeadTomTat(
            String id,
            KhachHang khachHang,
            String locationId,
            String locationTen,
            String stage,
            String loaiCoHoi,
            NguonLead nguon,
            NguonChiTiet nguonChiTiet,
            String nhuCau,
            String dichVuQuanTamId,
            String dichVuQuanTamTen,
            String saleId,
            String saleTen,
            String henChamSocLuc,
            HoatDongGanNhat hoatDongGanNhat,
            LichHen lichHen,
            LuotDen luotDen,
            BuoiTapThu tapThu,
            HopDongRutGon hopDong,
            String wonLuc,
            String lyDoKhongDangKy,
            String dongLuc,
            boolean laHoiVien,
            String maHoiVien,
            String taoLuc,
            String capNhatLuc) {}

    /** Một dòng trên dòng thời gian. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SuKienLead(
            String id,
            /* stage | hoat-dong | phu-trach | lich-hen | den-clb | tap-thu | hop-dong | hoi-vien | ho-so */
            String loai,
            String luc,
            String nguoiThucHien,
            String tuStage,
            String denStage,
            String loaiHoatDong,
            String ketQua,
            String noiDung,
            String moTaKhoa,
            Map<String, Object> moTaThamSo) {}

    /** LeadChiTiet = LeadTomTat + suKien (JSON phẳng như `extends` bên TS). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LeadChiTiet(@JsonUnwrapped LeadTomTat lead, List<SuKienLead> suKien) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}

    public record NguonDem(String ma, String ten, long soLuong) {}

    public record PheuLead(
            Map<String, Long> theoStage,
            long daVeMbs,
            List<NguonDem> theoNguon,
            Map<String, Long> locNhanh) {}

    public record DanhMucLead(
            List<NguonLead> nguon,
            List<NguonChiTiet> nguonChiTiet,
            List<NhanVienRutGon> sale,
            List<NhanVienRutGon> hlv,
            List<DichVu> dichVu,
            List<String> lyDoKhongDangKy) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LeadDangMo(String id, String stage, String locationTen) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record KetQuaTimKhach(KhachHang khachHang, LeadDangMo leadDangMo) {}
}
