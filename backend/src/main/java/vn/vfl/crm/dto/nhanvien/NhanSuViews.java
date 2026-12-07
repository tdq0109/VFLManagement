package vn.vfl.crm.dto.nhanvien;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * Màn Nhân sự (ngoài danh bạ) — khớp {@code CRM-VFL/src/features/nhan-vien/nhanSuTypes.ts}.
 * Nghỉ phép / OFF / công bù, bảng lương (BHXH, lương cơ bản, hoa hồng, lương lớp, phiếu
 * lương), Pro Skill HLV và cài đặt HR. Quy ước thế hệ 2: id chuỗi, ngày yyyy-MM-dd, mốc thời
 * gian ISO UTC, tiền là số nguyên VND, field null không ghi ra.
 */
public final class NhanSuViews {

    private NhanSuViews() {}

    /** Người trong một dòng báo cáo. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NguoiRutGon(String id, String maNhanVien, String hoTen, String bietDanh, String vaiTro,
                              String locationId, String locationName) {}

    /* ═══════════════ Cài đặt HR ═══════════════ */

    public record GiaTheoHang(Long lop60, Long sgt) {}

    public record LoaiHlv(String ma, String ten, List<String> chuyenSau) {}

    /** tenants.settings → hr. */
    public record CaiDatHr(
            long mucDongBhNhanVien,
            long mucDongBhQuanLy,
            double tyLeDnDong,
            double tyLeNldDong,
            /* vai trò FE → % hoa hồng trên doanh số đã xác minh */
            Map<String, Double> hoaHongTheoVaiTro,
            /* Junior | Senior | Master → đơn giá */
            Map<String, GiaTheoHang> giaTheoHang,
            List<LoaiHlv> loaiHlv,
            boolean suaDuoc) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CaiDatHrInput(Long mucDongBhNhanVien, Long mucDongBhQuanLy,
                                Map<String, Double> hoaHongTheoVaiTro,
                                Map<String, GiaTheoHang> giaTheoHang,
                                List<LoaiHlv> loaiHlv) {}

    /* ═══════════════ Lương của một người (tab Lương & BH trong hồ sơ) ═══════════════ */

    public record MocLuong(String tuNgay, String denNgay, long luongTong) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LuongNhanVien(Long luongTong, long p1, long p2, boolean dongBh, long dnDong, long nldDong,
                                List<MocLuong> lichSu, boolean suaDuoc) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LuongInput(Long luongTong, String tuNgay) {}

    /* ═══════════════ Nghỉ phép / OFF / công bù ═══════════════ */

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DonNghi(
            String id,
            NguoiRutGon nhanVien,
            /* weekly_off | annual_paid | personal_paid | unpaid | sick_bhxh */
            String loai,
            String tuNgay,
            String denNgay,
            /* 0.5 for a half day (V71) */
            double soNgay,
            boolean coLuong,
            /* requested | approved | rejected | cancelled */
            String trangThai,
            String lyDo,
            String nguoiTao,
            String taoLuc,
            String nguoiDuyet,
            String duyetLuc,
            String ghiChuDuyet,
            boolean duyetDuoc,
            boolean huyDuoc,
            /* full | morning | afternoon (V71) */
            String dayPart) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DangKyOff(String nhanVienId, List<String> ngay) {}

    public record LoiNgay(String ngay, String lyDo) {}

    public record KetQuaDangKyOff(List<DonNghi> daGui, List<LoiNgay> loi) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DonPhepInput(String nhanVienId, String loai, String tuNgay, String denNgay, String lyDo,
                               /* full (default) | morning | afternoon — half day on a one-day request (V71) */
                               String dayPart) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record QuyetDinh(String quyetDinh, String ghiChu) {}

    public record SoDuNghi(int phepNamTong, double phepNamDaDung, double phepNamConLai, int congBu) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongCongBu(String id, String ngay, String loai, int giaTri, String ghiChu, String nguoiGhi,
                             String ghiLuc) {}

    public record SoDuCongBu(NguoiRutGon nhanVien, int soDu) {}

    public record SoCongBu(NguoiRutGon nhanVien, int soDu, List<DongCongBu> dong) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CongBuInput(String nhanVienId, String ngay, String loai, String ghiChu) {}

    /* ═══════════════ Bảng lương ═══════════════ */

    public record DongBhxh(NguoiRutGon nhanVien, long p1, long p2, long luongTong, long dnDong, long nldDong,
                           long tongNop) {}

    public record BangBhxh(double tyLeDn, double tyLeNld, List<DongBhxh> dong, long tongP1, long tongDn,
                           long tongNld) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongLuongCoBan(NguoiRutGon nhanVien, long luongTong, int congChuan, double congThucTe,
                                 double phepCoLuong, double khongLuong, double phepNamConLai,
                                 /* true = chưa có chấm công, công thực tế ước theo lịch OFF & đơn nghỉ */
                                 boolean uocTinh, long chiPhiLuong) {}

    public record BangLuongCoBan(String thang, int soNgayThang, List<DongLuongCoBan> dong, long tongLuong,
                                 long tongChiPhi) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongHoaHong(NguoiRutGon nhanVien, long doanhSoXacMinh, Long chiTieu, Double phanTramDat,
                              double tyLeHoaHong, long hoaHongBan, int buoiLop, int buoiSgt, long luongDay,
                              long luongThucTe, long tongNhan) {}

    public record BangHoaHong(String thang, List<DongHoaHong> dong, long tongDoanhSo, long tongHoaHong,
                              long tongLuongDay, long tongNhan) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongHlv(NguoiRutGon nhanVien, String hang, List<String> monDay, Long donGiaLop, Long donGiaSgt,
                          int buoiLop, int buoiSgt, long thanhTien, boolean suaDuoc) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BuoiDay(String id, String batDau, String ten, String loai, int phut, String hlvId, String hlvTen,
                          int soNguoi, double heSo, long luongBuoi,
                          /* chua-gan-hlv | chua-co-nguoi | chua-co-don-gia */
                          String lyDoKhong) {}

    public record BangLuongLop(String thang, Map<String, Double> heSoThoiLuong, List<DongHlv> hlv,
                               List<BuoiDay> buoi, long tongThanhTien) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DonGiaInput(Long donGiaLop, Long donGiaSgt) {}

    /* ═══════════════ Phiếu lương ═══════════════ */

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DongPhieu(String id, String nhom, String noiDung, double soLuong, long donGia, long thanhTien) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PhieuLuong(String id, NguoiRutGon nhanVien, String ky, long thucNhan,
                             /* draft | issued */
                             String trangThai, String phatHanhLuc, String nguoiPhatHanh, String daXemLuc,
                             String ghiChu, List<DongPhieu> dong) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DongPhieuInput(String nhom, String noiDung, Double soLuong, Long donGia) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PhieuLuongInput(String nhanVienId, String ky, String ghiChu, List<DongPhieuInput> dong) {}

    public record QuyenPhieu(boolean suaDuoc, boolean phatHanhDuoc) {}

    public record DanhSachPhieu(String ky, List<PhieuLuong> phieu, QuyenPhieu quyen) {}

    /* ═══════════════ Pro Skill ═══════════════ */

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BangCap(String ten, String toChuc, String nam, String fileUrl) {}

    /** One past job of a coach (S-26). {@code toYear} empty = still there. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Experience(String place, String role, String fromYear, String toYear) {}

    /** Stored as staff_pro_skills.bio. {@code experience} added by S-26 (stays inside bio, no new column). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GioiThieu(String chucDanh, String namKinhNghiem, String ngonNgu, String soThich,
                            String trietLy, List<String> thanhTich, List<Experience> experience) {}

    /** HR SRS v1.1 / S-26: no teaching rates here any more — they live in pay terms and the class-pay tab. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProSkill(NguoiRutGon nhanVien, String anhUrl, List<String> loaiHlv, List<String> chuyenSau,
                           List<BangCap> bangCap, GioiThieu gioiThieu, String hang, String capNhatLuc,
                           boolean suaDuoc, boolean xepHangDuoc) {}

    public record DanhSachProSkill(List<LoaiHlv> loaiHlv, List<ProSkill> hoSo, List<NguoiRutGon> chuaCo,
                                   boolean themDuoc) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProSkillInput(String anhUrl, List<String> loaiHlv, List<String> chuyenSau,
                                List<BangCap> bangCap, GioiThieu gioiThieu, String hang, String bietDanh) {}
}
