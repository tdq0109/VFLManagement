package vn.vfl.crm.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Màn "Tài khoản của tôi" — người đăng nhập xem tài khoản của chính mình và đổi mật khẩu. */
public final class TaiKhoanCuaToiViews {

    private TaiKhoanCuaToiViews() {
    }

    public record VaiTro(String ma, String ten) {}

    public record VaiTroTaiClb(String locationId, String locationTen, List<VaiTro> vaiTro) {}

    public record TaiKhoan(
            String id,
            String dangNhap,
            String hoTen,
            String email,
            String soDienThoai,
            String maNhanVien,
            String doanhNghiep,
            String maDoanhNghiep,
            /* ISO-8601 */
            String dangNhapGanNhat,
            String taoLuc,
            List<VaiTro> vaiTroCongTy,
            List<VaiTroTaiClb> vaiTroTheoClb) {}

    /** Đổi mật khẩu của chính mình: bắt buộc mật khẩu hiện tại. Không bao giờ ghi log / nhật ký. */
    public record DoiMatKhau(
            @NotBlank(message = "Nhập mật khẩu hiện tại") @Size(max = 128) String matKhauCu,
            @NotBlank(message = "Nhập mật khẩu mới")
            @Size(min = 8, max = 128, message = "Mật khẩu dài 8–128 ký tự") String matKhauMoi) {

        /* Không để mật khẩu lọt ra log qua toString() của record. */
        @Override
        public String toString() {
            return "DoiMatKhau[***]";
        }
    }
}
