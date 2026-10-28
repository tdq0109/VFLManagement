package vn.vfl.crm.dto.hr;

import lombok.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class EmployeeResponse {
    private Long id;
    private String employeeCode;
    private String fullName;
    private String displayName;
    private LocalDate dateOfBirth;
    private String gender;
    private String phone;
    private String email;
    private String address;
    private Long homeBranchId;
    private String homeBranchName;
    private LocalDate hireDate;
    private LocalDate endDate;
    private String employmentStatus;
    private OffsetDateTime createdAt;
}
