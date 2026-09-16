package vn.vfl.crm.dto.sales;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateOrderRequest {
    @NotNull private Long branchId;
    @NotNull private Long customerId;
    private Long leadId;
    private String channel; // in_store, online
    private String notes;
    @NotNull private List<OrderItemRequest> items;
}
