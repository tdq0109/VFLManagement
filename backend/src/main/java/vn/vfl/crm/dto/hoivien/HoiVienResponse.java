package vn.vfl.crm.dto.hoivien;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Member profile response — flat JSON, FE field names (contract schema
 * {@code HoiVienResponse}). Envelope stays flat, not {@code ApiResponse}.
 *
 * <p>{@code soDienThoai} and {@code email} are masked unless the caller holds contact-read
 * permission at the member's branch; see {@code MemberContactMasker}.
 *
 * <p>{@code trangThai} is one of {@code dang-hoat-dong} / {@code bi-khoa} / {@code luu-tru}.
 * It is {@code null} only for a row whose stored status is outside the domain — such a row is
 * a reconciliation item, and BE-03 refuses to report it as active.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class HoiVienResponse {
    /** ID HỒ SƠ HỘI VIÊN (member). KHÔNG phải customerId — xem {@link #customerId}. */
    private String id;

    /**
     * ID KHÁCH HÀNG đứng sau hồ sơ hội viên này.
     *
     * <p>Hai ID khác nhau và không thay thế nhau được. Màn hợp đồng chọn một HỘI VIÊN nhưng
     * đơn hàng ({@code orders.customer_id}) cần KHÁCH HÀNG — thiếu trường này thì frontend
     * hoặc phải gửi nhầm memberId vào chỗ customerId, hoặc phải gọi thêm một lượt để tra.
     * Cái thứ nhất là lỗi dữ liệu im lặng; cái thứ hai là một lượt gọi thừa cho mỗi lần mở
     * form.
     */
    private String customerId;

    private String maHoiVien;
    private String hoTen;
    private String soDienThoai;
    private String email;
    private String gioiTinh;
    private String ngaySinh;
    private String locationId;
    private String locationName;
    private String trangThai;
    private String ngayThamGia;
    private String ghiChu;

    /**
     * [BE-03, additive] The record's own version, to be echoed back as
     * {@code expectedUpdatedAt} on the status command. Without it the client has no
     * legitimate value to send and would be tempted to use {@code now()}.
     */
    private OffsetDateTime updatedAt;

    /** True when the caller is seeing masked contact values rather than the real ones. */
    private Boolean contactMasked;

    /**
     * True when the member holds no package at all.
     *
     * <p>Derived, never stored: {@code ck_members_1} restricts {@code members.status} to
     * active/blocked/archived, so "chưa có gói" cannot be a status without breaking the
     * constraint. A member created by hand starts here until a package is granted.
     */
    private Boolean chuaCoGoi;
}
