package vn.vfl.crm.dto.finance;

import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PaymentResponse {
    private Long id;
    private String receiptNo;
    private Long orderId;
    private String orderNo;
    private String direction;
    private String method;
    private String status;
    private BigDecimal amount;
    private BigDecimal posFee;
    private OffsetDateTime paidAt;
    private OffsetDateTime confirmedAt;
    private String externalReference;
    private String notes;
    private OffsetDateTime createdAt;
}
