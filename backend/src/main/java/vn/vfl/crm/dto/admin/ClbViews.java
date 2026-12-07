package vn.vfl.crm.dto.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import vn.vfl.crm.dto.nhanvien.XepCaViews;

import java.util.List;

/**
 * Quản lý CLB (SRS SYS-02, màn hình số 2) — khớp {@code CRM-VFL/src/features/clb/clb.ts}.
 *
 * <p>Quy ước thế hệ 2: id chuỗi, field null không ghi ra. Giờ hoạt động dùng chung kiểu với Xếp ca
 * ({@link XepCaViews.GioMoCua}) và lưu qua {@code PUT /api/v1/nhan-su/xep-ca/gio-mo-cua}.
 */
public final class ClbViews {

    private ClbViews() {}

    /** Một dòng danh sách CLB. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Dong(String id, String ma, String ten, String diaChi, String dienThoai, String muiGio,
                       boolean hoatDong,
                       /* nhân viên có CLB chính hoặc vị trí còn hiệu lực ở CLB */
                       int soNhanVien,
                       /* tài khoản có vai trò ở CLB (phạm vi truy cập) */
                       int soTaiKhoan,
                       /* số ngày đã khai giờ hoạt động (7 = đủ) */
                       int soNgayKhaiGio,
                       /* số phiên bản gói đang bán được ở CLB (plan_branch_access) */
                       int soGoiKhaDung,
                       boolean coTaiKhoanNhan,
                       /* club position for phone punches (V78); null = not set */
                       Double latitude, Double longitude,
                       /* phone punches are accepted within this distance, metres */
                       int punchRadiusMeters) {}

    /** Tài khoản nhận chuyển khoản của CLB (VietQR). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NganHang(String bin, String soTaiKhoan, String tenTaiKhoan) {}

    /** Gói / dịch vụ đang bán được ở CLB. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GoiKhaDung(String productVersionId, String maSanPham, String tenSanPham, String loai,
                             int phienBan, boolean dangBan) {}

    /** Một tài khoản có vai trò ở CLB. */
    public record TaiKhoan(String userId, String login, String vaiTro, boolean hoatDong) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChiTiet(Dong clb, NganHang nganHang, List<XepCaViews.GioMoCua> gioMoCua,
                          List<GoiKhaDung> goi, List<TaiKhoan> taiKhoan) {}

    /** Tạo CLB: mã (không đổi về sau), tên, địa chỉ, điện thoại, múi giờ. */
    public record TaoClb(String ma, String ten, String diaChi, String dienThoai, String muiGio) {}

    /**
     * Sửa CLB. Ngân hàng: gửi đủ cả ba trường để đặt, gửi cả ba rỗng để xoá; {@code null} cả ba =
     * giữ nguyên.
     */
    public record SuaClb(String ten, String diaChi, String dienThoai, String muiGio, Boolean hoatDong,
                         String nganHangBin, String soTaiKhoan, String tenTaiKhoan,
                         /* position: send both to set it (from the phone / laptop GPS); null = keep */
                         Double latitude, Double longitude,
                         /* null = keep; 20–5000 m */
                         Integer punchRadiusMeters) {}
}
