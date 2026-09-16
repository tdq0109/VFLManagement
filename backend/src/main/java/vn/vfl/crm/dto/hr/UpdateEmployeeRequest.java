package vn.vfl.crm.dto.hr;

import lombok.*;
import java.time.LocalDate;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class UpdateEmployeeRequest {
    private String fullName;
    private String displayName;
    private LocalDate dateOfBirth;
    private String gender;
    private String phone;
    private String email;
    private String address;
    private String employmentStatus;
    private LocalDate endDate;
}
