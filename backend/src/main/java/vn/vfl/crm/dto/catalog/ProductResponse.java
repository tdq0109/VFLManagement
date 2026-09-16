package vn.vfl.crm.dto.catalog;

import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ProductResponse {
    private Long id;
    private String code;
    private String name;
    private String description;
    private String productType;
    private Long serviceTypeId;
    private String serviceTypeName;
    private String status;
    private OffsetDateTime createdAt;
}
