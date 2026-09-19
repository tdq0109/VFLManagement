package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * A staff assignment on a package — contract schema {@code StaffAssignmentResponse} (BE-12).
 *
 * <p>Closed assignments are kept, not deleted: who looked after a member last quarter is
 * history worth having.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class StaffAssignmentResponse {
    private String id;
    private String membershipId;
    private String employeeId;
    private String employeeName;
    private String assignmentRole;
    private OffsetDateTime validFrom;
    private OffsetDateTime validUntil;
    /** True while this assignment is the one in force. */
    private Boolean current;
}
