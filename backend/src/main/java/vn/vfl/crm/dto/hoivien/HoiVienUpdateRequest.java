package vn.vfl.crm.dto.hoivien;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;

/**
 * Whitelisted edit payload for {@code PUT /api/v1/memberships/{id}}.
 *
 * <p>Separate from {@link HoiVienCreateRequest} on purpose: an update must not be able to
 * reach fields that are not editable through this screen. Status is <strong>not</strong>
 * here — it has its own command with a reason and an audit entry
 * ({@code PATCH /{id}/status}), because {@code MEMBER_UPDATE} does not include
 * status change (membership-permissions.md § 2.1).
 *
 * <p>{@code ngaySinh} is validated as a pattern here and parsed strictly in the service:
 * an unparseable date is a field error, never a silent null.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class HoiVienUpdateRequest {

    @NotBlank(message = "Họ tên không được để trống")
    @Size(max = 150, message = "Họ tên tối đa 150 ký tự")
    private String hoTen;

    @NotBlank(message = "Số điện thoại không được để trống")
    @Size(max = 30, message = "Số điện thoại tối đa 30 ký tự")
    private String soDienThoai;

    @Size(max = 254, message = "Email tối đa 254 ký tự")
    @Pattern(regexp = "^$|^[^@ ]+@[^@ ]+[.][^@ ]+$", message = "Email không hợp lệ")
    private String email;

    @Pattern(regexp = "^$|^(nam|nu|khac)$", message = "Giới tính phải là nam, nu hoặc khac")
    private String gioiTinh;

    /**
     * {@code YYYY-MM-DD}. Not pattern-matched here: the service parses it strictly and raises
     * a {@code ngaySinh} field error, so the rule has one home rather than two that can drift.
     */
    private String ngaySinh;

    /** Home branch. Must exist in the tenant and be inside the caller's write scope. */
    @NotBlank(message = "Chi nhánh không được để trống")
    private String locationId;

    private String ghiChu;

    /** SYS-06 / SYS-15: lý do khi đổi SĐT, email, ngày sinh đang có, hoặc họ tên đã khoá. */
    private String lyDo;
}
