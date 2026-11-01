package vn.vfl.crm.dto.nhanvien;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Màn Nhân viên của frontend vfl-web — khớp {@code CRM-VFL/src/features/nhan-vien/types.ts}.
 *
 * <ul>
 *   <li><b>Chức vụ</b> = vaiTro: cấp bậc trong hệ thống (ctv, staff, coach, leader, accountant,
 *       manager, director, ceo) — lấy từ app_roles của tài khoản, vai trò cao nhất.</li>
 *   <li><b>Vị trí</b> = viTri: công việc tại CLB (Sale, PT, CSKH, Giáo viên… — job_roles), một
 *       người có thể giữ nhiều vị trí ở nhiều CLB (employee_job_roles còn hiệu lực).</li>
 * </ul>
 * Quy ước như các màn thế hệ 2: id là chuỗi, ngày dạng yyyy-MM-dd, field null không ghi ra.
 */
public final class NhanVienViews {

    private NhanVienViews() {}

    /** Một vị trí công việc đang giữ. id = employee_job_roles.id. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ViTri(String id, String viTriId, String ma, String ten,
                        String locationId, String locationName, String tuNgay) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NhanVien(
            String id,
            String maNhanVien,
            String hoTen,
            String soDienThoai,
            String email,
            /* chức vụ — mã vai trò FE, chữ thường */
            String vaiTro,
            String locationId,
            String locationName,
            boolean allLocations,
            /* dang-lam | nghi-phep | da-nghi */
            String trangThai,
            String ngayVaoLam,
            String ghiChu,
            /* nam | nu | khac */
            String gioiTinh,
            String ngaySinh,
            String diaChi,
            String nguoiLienHeKhanCap,
            String sdtLienHeKhanCap,
            String ngayNghiViec,
            /* users.id — để màn biết "đây là chính mình" (hồ sơ người dùng mang id tài khoản) */
            String taiKhoanId,
            List<ViTri> viTri,
            /* tên gọi / nick name hiện trên lịch (employees.display_name) */
            String bietDanh,
            String boPhanId,
            String boPhanTen,
            /* ngày OFF mặc định trong tuần: 0 = CN, 1..6 = T2..T7 */
            Integer ngayOffMacDinh,
            boolean coTaiKhoan,
            /* 4 số cuối CCCD — chỉ trả khi người xem được xem thông tin bảo mật */
            String cccdCuoi4,
            /* người xem được xem / sửa lương + CCCD của người này */
            boolean xemDuocBaoMat,
            /* V53 — phạm vi CLB: theo-vai-tro | moi-clb | clb-gan (ngoại lệ của riêng người này) */
            String phamViClb,
            /* V53 — vai trò hiện tại có bật "Làm việc ở mọi CLB" ở màn Vai trò & quyền không */
            boolean vaiTroMoiClb) {}

    public record Paged<T>(List<T> items, int page, int pageSize, long total, int totalPages) {}

    public record LuaChon(String id, String ma, String ten) {}

    /** Bộ phận. locationId null = toàn công ty. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BoPhan(String id, String ten, String locationId, String locationName, boolean dangDung,
                         long soNguoi) {}

    /** GET /nhan-vien/danh-muc */
    public record DanhMuc(List<LuaChon> viTri, List<BoPhan> boPhan) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BoPhanInput(String ten, String locationId, Boolean dangDung) {}

    /** Thao tác hàng loạt: chuyen-clb (cần locationId) | ngung | kich-hoat. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HangLoat(List<String> ids, String hanhDong, String locationId) {}

    public record BoQua(String id, String hoTen, String lyDo) {}

    public record KetQuaHangLoat(int thanhCong, List<BoQua> boQua) {}

    /** GET /nhan-vien/{id}/cccd — chỉ người được xem thông tin bảo mật. */
    public record Cccd(String cccd) {}

    /* ───────────── Lệnh ghi ───────────── */

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NhanVienInput(
            String hoTen,
            String soDienThoai,
            String email,
            String locationId,
            String ngayVaoLam,
            String ghiChu,
            String gioiTinh,
            String ngaySinh,
            String diaChi,
            String nguoiLienHeKhanCap,
            String sdtLienHeKhanCap,
            String bietDanh,
            String boPhanId,
            Integer ngayOffMacDinh,
            /* null = giữ nguyên, "" = xoá, còn lại = 12 số */
            String cccd) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiVaiTro(String vaiTro, Boolean allLocations,
                            /* V53: theo-vai-tro | moi-clb | clb-gan; null = dùng allLocations như cũ */
                            String phamViClb) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiTrangThai(String trangThai) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ViTriInput(String viTriId, String locationId) {}

    /** Thay toàn bộ vị trí đang giữ bằng danh sách này. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DoiViTri(List<ViTriInput> viTri) {}
}
