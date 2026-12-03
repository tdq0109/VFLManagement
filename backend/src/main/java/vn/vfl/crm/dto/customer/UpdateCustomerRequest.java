package vn.vfl.crm.dto.customer;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;
import lombok.*;
import java.time.LocalDate;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class UpdateCustomerRequest {
    @Size(max = 150) private String fullName;
    @Size(max = 30) private String phone;
    @Email @Size(max = 254) private String email;
    private LocalDate dateOfBirth;
    @Size(max = 30) private String gender;
    private String address;
    @Size(max = 500) private String facebookUrl;
    @Size(max = 100) private String facebookPsid;
    /** Contract party B prints these; null = keep, blank = clear. */
    @Size(max = 150) private String emergencyContactName;
    @Size(max = 30) private String emergencyContactPhone;
    /** ID number (CCCD), 12 digits; null / blank = keep. Stored encrypted. */
    @Size(max = 20) private String cccd;
    /** ID card issue date, yyyy-MM-dd; null = keep, blank = clear. */
    @Size(max = 10) private String ngayCapCccd;
    private String notes;
    /** SYS-06: bắt buộc khi đổi SĐT / ngày sinh / email / địa chỉ đang có, hoặc họ tên đã khoá. */
    @Size(max = 500) private String lyDo;
}
