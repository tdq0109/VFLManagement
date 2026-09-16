package vn.vfl.crm.dto.catalog;

import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ProductVersionResponse {
    private Long id;
    private Long productId;
    private String productName;
    private String versionLabel;
    private BigDecimal price;
    private BigDecimal taxRate;
    private Integer durationDays;
    private Integer maxParticipants;
    private String bearerPolicy;
    private String status;
    private OffsetDateTime effectiveFrom;
    private OffsetDateTime createdAt;
}
