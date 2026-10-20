package vn.vfl.crm.dto.customer;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;
import java.time.LocalDate;

/**
 * customer_code do DB tự sinh (sequence customer_code_seq), không nhận từ client.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateCustomerRequest {
    @NotBlank @Size(max = 150) private String fullName;
    @Size(max = 30) private String phone;
    @Email @Size(max = 254) private String email;
    private LocalDate dateOfBirth;
    @Size(max = 30) private String gender;
    private String address;
    @Size(max = 500) private String facebookUrl;
    @Size(max = 100) private String facebookPsid;
    private Long sourceId;
    private Long sourceDetailId;
    private Long referredByCustomerId;
    private String notes;
    private Long branchId; // auto-create customer_branch if provided
    /** SYS-01: SĐT trùng hồ sơ khác và người tạo xác nhận đây là NGƯỜI KHÁC. */
    private Boolean nguoiKhac;
    /** Bắt buộc khi nguoiKhac = true. */
    @Size(max = 500) private String lyDoNguoiKhac;
}
