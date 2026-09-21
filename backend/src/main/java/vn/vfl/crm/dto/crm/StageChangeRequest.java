package vn.vfl.crm.dto.crm;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class StageChangeRequest {
    /** CHECK leads.stage: new | caring | booked | visited | trial_club | trial_pt | lost | won */
    @NotBlank
    @Pattern(regexp = "new|caring|booked|visited|trial_club|trial_pt|lost|won",
             message = "newStage must be one of new, caring, booked, visited, trial_club, trial_pt, lost, won")
    private String newStage;
    private String reason; // required for lost
}
