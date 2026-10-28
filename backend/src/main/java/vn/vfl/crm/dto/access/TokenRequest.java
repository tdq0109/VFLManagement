package vn.vfl.crm.dto.access;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class TokenRequest {
    @NotNull private Long participantId;
    @NotBlank @Size(max = 20) private String tokenType; // qr, barcode, rfid
    @NotBlank private String tokenValue;
}
