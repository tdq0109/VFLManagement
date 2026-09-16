package vn.vfl.crm.dto.sales;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.math.BigDecimal;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class OrderItemRequest {
    @NotNull private Long productVersionId;
    private Integer quantity; // default 1
    private BigDecimal discountRate; // 0-1
    private BigDecimal discountAmount; // absolute discount
    private String discountReason;
    private Boolean isGift;
    private Integer bonusSessions;
    private Integer bonusDays;
    private Integer bonusMonths;
}
