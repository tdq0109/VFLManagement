package vn.vfl.crm.dto.admin;

import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class BranchResponse {
    private Long id;
    private String code;
    private String name;
    private String address;
    private String phone;
    private String timezone;
    private Boolean isActive;
    private OffsetDateTime createdAt;
}
