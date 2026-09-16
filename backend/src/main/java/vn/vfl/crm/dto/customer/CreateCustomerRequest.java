package vn.vfl.crm.dto.customer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;
import java.time.LocalDate;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateCustomerRequest {
    @NotBlank @Size(max = 150) private String fullName;
    @Size(max = 30) private String phone;
    @Size(max = 254) private String email;
    private LocalDate dateOfBirth;
    private String gender;
    private String address;
    private Long sourceId;
    private Long sourceDetailId;
    private Long referredByCustomerId;
    private String notes;
    private Long branchId; // auto-create customer_branch if provided
}
