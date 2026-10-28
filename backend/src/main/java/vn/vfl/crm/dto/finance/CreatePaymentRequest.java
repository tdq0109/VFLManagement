package vn.vfl.crm.dto.finance;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreatePaymentRequest {
    @NotNull private Long orderId;
    /** CHECK payments.method: cash | bank_transfer | card */
    @NotBlank
    @Pattern(regexp = "cash|bank_transfer|card", message = "method must be cash, bank_transfer or card")
    private String method;
    @NotNull private BigDecimal amount;
    private OffsetDateTime paidAt; // default now
    @Size(max = 150) private String externalReference;
    @NotBlank @Size(max = 150) private String idempotencyKey;
    private String notes;
}
