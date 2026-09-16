package vn.vfl.crm.dto.customer;

import lombok.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CustomerResponse {
    private Long id;
    private String customerCode;
    private String fullName;
    private String phone;
    private String email;
    private LocalDate dateOfBirth;
    private String gender;
    private String address;
    private String notes;
    private String sourceName;
    private String sourceDetailName;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private List<DuplicateWarning> duplicateWarnings;

    @Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class DuplicateWarning {
        private Long customerId;
        private String customerCode;
        private String fullName;
        private String phone;
        private String matchField;
    }
}
