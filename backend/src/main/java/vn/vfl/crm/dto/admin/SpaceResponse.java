package vn.vfl.crm.dto.admin;

import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SpaceResponse {
    private Long id;
    private Long branchId;
    private String branchName;
    private String code;
    private String name;
    private Integer capacity;
    private Boolean exclusiveBooking;
    private Boolean isActive;
    private OffsetDateTime createdAt;
}
