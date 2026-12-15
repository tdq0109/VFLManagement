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
            String ghiChu,
            String email,
            /* customers.address */
            String diaChi) {}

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
            String maPhieuThu,
            /* orders.status: "draft" is still a quote, which cannot take a payment yet. */
            String status) {}

    /**
     * Sản phẩm bán được ở bước chốt — bản rút gọn của màn Sản phẩm, phục vụ form
     * lập hợp đồng ngay trong màn Lead.
     *
     * Mọi giá đều CHƯA VAT, giống phần còn lại của hệ thống; {@code thueSuat} để
     * màn tự cộng VAT lúc hiển thị. Hệ thống chỉ bán một mức giá: giá bán chính
     * là {@code giaNiemYet} (không còn giá sàn — bỏ từ 26/09/2026).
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
            List<String> quanTam,
            List<String> mucTieu,
            Long nganSachThang,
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
            String capNhatLuc,
            /* CRM-10 */
            Long giaTriDuKien,
            String ngayDuKienChot,
            /* Lead có vé trải nghiệm (chưa hủy) — bằng chứng của bước Trải nghiệm (CRM-08, V36). */
            boolean coVeTraiNghiem) {}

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

    /** Hồ sơ mở rộng theo bước: giá trị từng ô + các ô đánh dấu "Không áp dụng" (kèm lý do). */
    public record HoSoMoRong(Map<String, Object> giaTri, Map<String, String> khongApDung) {}

    /** LeadChiTiet = LeadTomTat + suKien + hồ sơ mở rộng (JSON phẳng như `extends` bên TS). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LeadChiTiet(@JsonUnwrapped LeadTomTat lead, List<SuKienLead> suKien, HoSoMoRong hoSoMoRong,
                              ParqViews.Summary parq,
                              /* last 4 digits of the customer's ID number (CCCD); null = none on file */
                              String cccdCuoi4,
                              /* ID card issue date, yyyy-MM-dd */
                              String ngayCapCccd) {}

    /** Một mục trong danh mục Quan tâm / Mục tiêu. */
    public record MucDanhMuc(String ma, String ten) {}

    /** lead_tasks */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ViecLead(
            String id,
            String leadId,
            String khachTen,
            String tieuDe,
            String ghiChu,
            String hanLuc,
            String nguoiLamId,
            String nguoiLamTen,
            /* open | done | cancelled */
            String trangThai,
            boolean quaHan,
            String xongLuc,
            String nguoiTaoTen,
            String taoLuc) {}

    /** GET /lead/viec/cua-toi — việc đang mở của người gọi. */
    public record ViecCuaToi(List<ViecLead> quaHan, List<ViecLead> homNay, List<ViecLead> sapToi) {}

    /** Một ô hồ sơ đổi giá trị: ai, lúc nào, từ gì sang gì (giá trị đã đọc được, không phải id). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ThayDoiTruong(String id, String luc, String nguoiThucHien, String truong, String cu, String moi) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}

    public record NguonDem(String ma, String ten, long soLuong) {}

    public record PheuLead(
            Map<String, Long> theoStage,
            long daVeMbs,
            List<NguonDem> theoNguon,
            Map<String, Long> locNhanh) {}

    /** Lead owner choice: {@code nhom} is {@code sale} or {@code pt}. One row per employee and club. */
    public record NguoiPhuTrach(String id, String hoTen, String vaiTro, String locationId, String nhom) {}

    public record DanhMucLead(
            List<NguonLead> nguon,
            List<NguonChiTiet> nguonChiTiet,
            List<NhanVienRutGon> sale,
            List<NhanVienRutGon> hlv,
            List<NguoiPhuTrach> phuTrach,
            List<DichVu> dichVu,
            List<String> lyDoKhongDangKy,
            List<MucDanhMuc> quanTam,
            List<MucDanhMuc> mucTieu) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LeadDangMo(String id, String stage, String locationTen) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    /** daChe = khách ngoài CLB của người tra (SYS-10): SĐT đã che, không có Facebook / email / ghi chú. */
    public record KetQuaTimKhach(KhachHang khachHang, boolean daChe, LeadDangMo leadDangMo) {}
}
