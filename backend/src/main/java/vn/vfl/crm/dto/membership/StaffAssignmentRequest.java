package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * Assign a care sale or trainer to a package — contract schema
 * {@code StaffAssignmentRequest} (BE-12).
 *
 * <p>Assigning changes <strong>who looks after this package</strong> and nothing else. It does
 * not move the customer's owner, the lead's owner, the sales attribution for the sale, or the
 * teacher recorded on sessions already taught.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class StaffAssignmentRequest {

    @NotNull(message = "employeeId là bắt buộc")
    private Long employeeId;

    /** {@code care_sale} or {@code trainer} ({@code ck_membership_staff_assignments_1}). */
    @NotBlank(message = "assignmentRole là bắt buộc")
    private String assignmentRole;

    /** When this person takes over. Any current holder of the role is closed at this instant. */
    @NotNull(message = "validFrom là bắt buộc")
    private OffsetDateTime validFrom;

    private OffsetDateTime validUntil;

    /** Why the handover is happening. Required — a silent reassignment is not auditable. */
    @NotBlank(message = "Lý do bàn giao là bắt buộc")
    @Size(max = 500, message = "Lý do tối đa 500 ký tự")
    private String reason;
}
