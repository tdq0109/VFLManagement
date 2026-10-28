package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class ChangeRequestDTO {
    @NotBlank @Size(max = 30) private String requestType; // extension, transfer, upgrade, cancel, free_activation
    @NotNull private Long membershipId;
    private String proposal; // JSON (jsonb NOT NULL, mặc định "{}")
    private String reason;
}
