package vn.vfl.crm.dto.catalog;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Ánh xạ bảng product_versions. version_no do server tự tăng. */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateVersionRequest {
    /** list_price_gross (nhận cả key cũ "price"). */
    @NotNull @DecimalMin("0") @JsonAlias("price")
    private BigDecimal listPriceGross;
    @DecimalMin("0") @DecimalMax("1") private BigDecimal taxRate;           // default 0
    private OffsetDateTime validFrom;                                        // default now
    private OffsetDateTime validTo;
    @Min(0) private Integer durationMonths;                                  // default 0
    @Min(0) private Integer durationDays;                                    // default 0
    @Min(1) private Integer maxParticipants;                                 // default 1
    @DecimalMin("0") @DecimalMax("1") private BigDecimal activationPaymentRatio; // default 1
    @Min(0) private Integer maxFreezeCount;
    @Min(0) private Integer maxFreezeDays;
    @Min(0) private Integer cancelCutoffMinutes;                             // default 0
    private Boolean deductLateCancel;                                        // default false
    private Boolean deductNoShow;                                            // default false
    private String terms;
    /** CHECK 0..1, numeric(5,4) */
    @DecimalMin("0") @DecimalMax("1") private BigDecimal maxDiscountRate;
    /** CHECK > 0 */
    @Positive private Integer sessionMinutes;
    /** CHECK > 0 */
    @Positive private Integer purchaseLimitPerCustomer;
    private String eligibilityNote;
}
