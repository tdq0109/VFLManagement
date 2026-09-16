package vn.vfl.crm.dto.access;

import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CheckInResponse {
    private boolean allowed;
    private String reason;
    private Long visitId;
    private Long participantId;
    private String membershipNo;
    private String memberName;
    private OffsetDateTime checkedInAt;
}
