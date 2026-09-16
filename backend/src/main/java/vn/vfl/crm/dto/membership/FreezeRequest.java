package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class FreezeRequest {
    @NotNull private OffsetDateTime freezeFrom;
    @NotNull private OffsetDateTime freezeTo;
    private String reason;
}
