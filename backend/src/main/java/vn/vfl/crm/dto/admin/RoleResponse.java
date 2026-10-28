package vn.vfl.crm.dto.admin;

import lombok.*;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RoleResponse {
    private Long id;
    private String code;
    private String name;
    private List<String> permissions;
}
