package vn.vfl.crm.dto.membership;

import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MembershipResponse {
    private Long id;
    private String membershipNo;
    private Long orderItemId;
    private String productName;
    private String status;
    private OffsetDateTime activatedAt;
    private OffsetDateTime validFrom;
    private OffsetDateTime validUntil;
    private Integer maxParticipants;
    private BigDecimal activationPaymentRatio;
    private Integer instanceNo;
    private String notes;
    private OffsetDateTime createdAt;
}
