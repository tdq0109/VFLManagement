package vn.vfl.crm.dto.membership;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Membership package response — contract schema {@code MembershipResponse}
 * (membership.openapi.yaml).
 * <p>
 * BE-02 wire rules:
 * <ul>
 *   <li>{@code id} / {@code orderItemId} are decimal strings (BigInt safety, decisions § 3).</li>
 *   <li>{@code activationPaymentRatio} is a decimal string, never a JSON float (decisions § 4).</li>
 *   <li>Timestamps are ISO-8601 with offset (decisions § 5).</li>
 *   <li>No {@code @JsonInclude(NON_NULL)}: nullable keys stay present so FE key access is
 *       stable, matching the locked fixture {@code examples/membership-package-detail.json}.</li>
 * </ul>
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MembershipResponse {
    private String id;
    private String membershipNo;
    private String orderItemId;
    private String productName;
    private String status;
    private OffsetDateTime activatedAt;
    private OffsetDateTime validFrom;
    private OffsetDateTime validUntil;
    private Integer maxParticipants;

    @JsonFormat(shape = JsonFormat.Shape.STRING)
    private BigDecimal activationPaymentRatio;

    private Integer instanceNo;
    private String notes;
    private OffsetDateTime createdAt;
}
