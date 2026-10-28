package vn.vfl.crm.dto.admin;

import lombok.*;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class AssignPermissionsRequest {
    private List<Long> permissionIds;
}
