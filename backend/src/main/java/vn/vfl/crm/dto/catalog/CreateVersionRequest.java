package vn.vfl.crm.dto.catalog;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.math.BigDecimal;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateVersionRequest {
    @NotNull private String versionLabel;
    @NotNull private BigDecimal price;
    private BigDecimal taxRate;
    private Integer durationDays;
    private Integer maxParticipants;
    private String bearerPolicy; // named, bearer, family
    private String pricingPolicy;
}
