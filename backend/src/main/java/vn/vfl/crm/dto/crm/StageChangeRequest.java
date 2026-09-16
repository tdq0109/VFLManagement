package vn.vfl.crm.dto.crm;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class StageChangeRequest {
    @NotBlank private String newStage;
    private String reason; // required for lost
}
