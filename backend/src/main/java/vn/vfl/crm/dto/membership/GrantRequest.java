package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class GrantRequest {
    @NotNull private Long orderItemId;
}
