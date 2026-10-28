package vn.vfl.crm.dto.crm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class StageChangeRequest {
    /** CHECK leads.stage (V31, SRS v1.0): new | assigned | contacted | appointment | visited | trial | consulting | won | lost */
    @NotBlank
    @Pattern(regexp = "new|assigned|contacted|appointment|visited|trial|consulting|lost|won",
             message = "newStage must be one of new, assigned, contacted, appointment, visited, trial, consulting, lost, won")
    private String newStage;
    private String reason; // required for lost
}
