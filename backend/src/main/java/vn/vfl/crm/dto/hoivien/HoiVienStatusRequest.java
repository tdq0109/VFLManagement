package vn.vfl.crm.dto.hoivien;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Status command for {@code PATCH /api/v1/memberships/{id}/status}.
 *
 * <p>{@code status} carries an FE slug from {@code FeMemberStatus}
 * ({@code dang-hoat-dong} / {@code bi-khoa} / {@code luu-tru}).
 *
 * <p>{@code reason} is required when moving to {@code bi-khoa} or {@code luu-tru}
 * (membership-permissions.md § 2.1: "Requires reason"); it is stored in the audit entry.
 *
 * <p>{@code expectedUpdatedAt} is the {@code updatedAt} the client last read. When present
 * it is compared against the stored value and a mismatch is a 409 {@code STALE_VERSION}.
 * It is the record's own value — never {@code now()}.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class HoiVienStatusRequest {

    @NotBlank(message = "Trạng thái không được để trống")
    private String status;

    @Size(max = 500, message = "Lý do tối đa 500 ký tự")
    private String reason;

    private OffsetDateTime expectedUpdatedAt;
}
