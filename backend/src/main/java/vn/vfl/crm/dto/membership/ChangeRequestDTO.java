package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class ChangeRequestDTO {
    @NotBlank private String requestType; // extension, transfer, upgrade, cancel, free_activation
    @NotNull private Long membershipId;
    private String proposal; // JSON details
    private String reason;
}
