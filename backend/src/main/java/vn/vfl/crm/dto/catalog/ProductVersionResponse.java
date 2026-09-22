package vn.vfl.crm.dto.catalog;

import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ProductVersionResponse {
    private Long id;
    private Long productId;
    private String productCode;
    private String productName;
    private Integer versionNo;
    private BigDecimal listPriceGross;
    private BigDecimal taxRate;
    private OffsetDateTime validFrom;
    private OffsetDateTime validTo;
    private Integer durationMonths;
    private Integer durationDays;
    private Integer maxParticipants;
    private BigDecimal activationPaymentRatio;
    private Integer maxFreezeCount;
    private Integer maxFreezeDays;
    private Integer cancelCutoffMinutes;
    private Boolean deductLateCancel;
    private Boolean deductNoShow;
    private String terms;
    private BigDecimal maxDiscountRate;
    private Integer sessionMinutes;
    private Integer purchaseLimitPerCustomer;
    private String eligibilityNote;
    /** Suy ra từ validTo: active | superseded */
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
