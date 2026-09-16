package vn.vfl.crm.dto.finance;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreatePaymentRequest {
    @NotNull private Long orderId;
    @NotBlank private String method; // cash, bank_transfer, card, e_wallet
    @NotNull private BigDecimal amount;
    private OffsetDateTime paidAt; // default now
    private String externalReference;
    @NotBlank private String idempotencyKey;
    private String notes;
}
