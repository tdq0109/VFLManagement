package vn.vfl.crm.dto.hoivien;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/** Lịch sử take care hội viên (V63). */
public final class TakeCareViews {

    private TakeCareViews() {
    }

    /** Một lần take care. {@code vaiTro}: {@code sale} | {@code pt}. {@code suaLuc} null = chưa ai sửa. */
    public record TakeCare(String id, String vaiTro, String nhanVienId, String nhanVienTen,
                           OffsetDateTime thoiDiem, String ghiChu, OffsetDateTime taoLuc,
                           OffsetDateTime suaLuc) {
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

    /** Quản lý sửa một lần take care: thời điểm (không ở tương lai) và ghi chú. Vai trò, người chăm sóc giữ nguyên. */
    public record SuaTakeCare(
            @NotNull(message = "Nhập thời điểm take care") OffsetDateTime thoiDiem,
            @NotBlank(message = "Nhập ghi chú take care")
            @Size(max = 500, message = "Ghi chú tối đa 500 ký tự") String ghiChu) {
    }

    /**
     * Quản lý đổi người take care: giao nhân viên cho vai trò trên mọi gói còn hạn của hội viên, từ bây giờ.
     * Đi qua luồng phân công gói ({@code MembershipStaffAssignmentService}): người cũ được đóng, có lý do.
     */
    public record GiaoTakeCare(
            @NotBlank(message = "Chọn vai trò Sale hoặc PT") String vaiTro,
            @NotNull(message = "Chọn nhân viên") Long nhanVienId,
            @NotBlank(message = "Nhập lý do đổi người take care")
            @Size(max = 500, message = "Lý do tối đa 500 ký tự") String lyDo) {
    }

    /** Kết quả đổi người take care: số gói đã bàn giao. */
    public record KetQuaGiao(int soGoi) {
    }
}
