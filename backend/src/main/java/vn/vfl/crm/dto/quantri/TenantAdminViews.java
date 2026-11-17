package vn.vfl.crm.dto.quantri;

import java.util.List;
import java.util.Map;

/**
 * Hợp đồng API màn Quản trị doanh nghiệp (tenant) — khớp
 * {@code CRM-VFL/src/features/quan-tri-tenant/types.ts}. Id dạng chuỗi, thời gian
 * ISO-8601, field null không ghi ra.
 */
public final class TenantAdminViews {

    private TenantAdminViews() {}

    /** Số liệu nhanh để biết tenant đã được dùng tới đâu. */
    public record SoLieu(long clb, long taiKhoan, long nhanVien, long khach, long lead, long donHang,
                         long sanPham) {}

    /** Một dòng trong danh sách. trangThai: active | suspended; hetHan = dùng thử đã quá hạn. */
    /**
     * Một trang doanh nghiệp — dạng {@code Paged} cộng {@code dem}: số doanh nghiệp theo từng bộ lọc nhanh
     * (tat-ca, dung-thu, hoat-dong, dung) trên TOÀN BỘ danh sách, cho số trên các nút lọc.
     */
    public record DanhSachTenant(List<TenantTomTat> items, int page, int pageSize, long total, int totalPages,
                                 java.util.Map<String, Long> dem) {
    }

    public record TenantTomTat(String id, String ma, String ten, String trangThai, boolean nenTang,
                               boolean dungThu, String dungThuDen, boolean hetHan, String taoLuc,
                               String hoatDongGanNhat, SoLieu soLieu) {}

    public record Clb(String id, String ma, String ten, String diaChi, String dienThoai, boolean dangDung) {}

    /** Tài khoản giữ vai trò ADMIN của tenant — người đăng nhập đầu tiên. */
    public record TaiKhoanQuanTri(String id, String dangNhap, String hoTen, boolean dangDung,
                                  String dangNhapGanNhat) {}

    public record TenantChiTiet(String id, String ma, String ten, String trangThai, boolean nenTang,
                                boolean dungThu, String dungThuDen, boolean hetHan, String muiGio,
                                String tienTe, String ghiChu, String taoLuc, String hoatDongGanNhat,
                                SoLieu soLieu, List<Clb> clb, List<TaiKhoanQuanTri> quanTri) {}

    /* ───────── lệnh ───────── */

    public record ClbInput(String ma, String ten, String diaChi, String dienThoai) {}

    public record QuanTriInput(String hoTen, String email, String dienThoai, String matKhau) {}

    /** Dữ liệu khởi tạo sao chép từ doanh nghiệp đang đăng nhập (tenant nền tảng). */
    public record SaoChepInput(Boolean caiDat, Boolean sanPham) {}

    public record TaoTenant(String ma, String ten, String muiGio, String tienTe, Boolean dungThu,
                            Integer soNgayDungThu, String ghiChu, List<ClbInput> clb,
                            QuanTriInput quanTri, SaoChepInput saoChep) {}

    /** Sửa thông tin. dungThuDen: ngày YYYY-MM-DD (hết ngày đó), null = bỏ trống. */
    public record SuaTenant(String ten, String ghiChu, Boolean dungThu, String dungThuDen) {}

    public record DoiTrangThai(String trangThai) {}

    public record DatLaiMatKhau(String taiKhoanId, String matKhau) {}

    /** Gõ lại đúng mã doanh nghiệp để xác nhận thao tác xoá. */
    public record XacNhanXoa(String ma) {}

    /** Kết quả xoá: bảng → số dòng đã xoá. */
    public record KetQuaXoa(long tongDong, Map<String, Long> theoBang) {}
}
