package vn.vfl.crm.dto.catalog;

import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ProductResponse {
    private Long id;
    private String code;
    private String name;
    private String productType;
    private String revenueCategory;
    private Boolean isActive;
    /** Suy ra từ isActive: active | discontinued */
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
