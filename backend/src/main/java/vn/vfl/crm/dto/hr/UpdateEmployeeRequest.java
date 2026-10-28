package vn.vfl.crm.dto.hr;

import jakarta.validation.constraints.Size;
import lombok.*;
import java.time.LocalDate;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class UpdateEmployeeRequest {
    @Size(max = 150) private String fullName;
    @Size(max = 100) private String displayName;
    private LocalDate dateOfBirth;
    @Size(max = 30) private String gender;
    @Size(max = 30) private String phone;
    @Size(max = 254) private String email;
    private String address;
    @Size(max = 20) private String employmentStatus;
    private LocalDate endDate;
}
