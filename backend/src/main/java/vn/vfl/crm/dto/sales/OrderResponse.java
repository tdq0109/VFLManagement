package vn.vfl.crm.dto.sales;

import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class OrderResponse {
    private Long id;
    private String orderNo;
    private Long branchId;
    private String branchName;
    private Long customerId;
    private String customerName;
    private Long leadId;
    private String channel;
    private String status;
    private String notes;
    private BigDecimal totalGross;
    private BigDecimal totalDiscount;
    private BigDecimal totalTax;
    private BigDecimal totalNet;
    private OffsetDateTime soldAt;
    private OffsetDateTime createdAt;
    private List<OrderItemResponse> items;

    @Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class OrderItemResponse {
        private Long id;
        private Integer lineNo;
        private Long productVersionId;
        private String saleType;
        private String descriptionSnapshot;
        private Integer quantity;
        private BigDecimal unitPriceGross;
        private BigDecimal discountRate;
        private BigDecimal discountAmount;
        private String discountReason;
        private BigDecimal taxRate;
        private BigDecimal grossAmount;
        private BigDecimal taxAmount;
        private BigDecimal netAmount;
        private Boolean isGift;
        private String giftDescription;
        private Integer bonusSessions;
        private Integer bonusDays;
        private Integer bonusMonths;
    }
}
