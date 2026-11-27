package vn.vfl.crm.dto.hoivien;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/** Lịch sử take care hội viên (V63). */
public final class TakeCareViews {

    private TakeCareViews() {
    }

    /** Một lần take care. {@code vaiTro}: {@code sale} | {@code pt}. */
    public record TakeCare(String id, String vaiTro, String nhanVienId, String nhanVienTen,
                           OffsetDateTime thoiDiem, String ghiChu, OffsetDateTime taoLuc) {
    }

    /**
     * Ghi một lần take care. Người chăm sóc là nhân viên của tài khoản đang đăng nhập.
     * {@code thoiDiem} bỏ trống = bây giờ; không được ở tương lai.
     */
    public record GhiTakeCare(
            @NotBlank(message = "Chọn vai trò Sale hoặc PT") String vaiTro,
            OffsetDateTime thoiDiem,
            @NotBlank(message = "Nhập ghi chú take care")
            @Size(max = 500, message = "Ghi chú tối đa 500 ký tự") String ghiChu) {
    }
}
