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
    private Boolean hasPhone;
    private String email;
    private String facebookUrl;
    private String facebookPsid;
    private LocalDate dateOfBirth;
    private String gender;
    private String address;
    private String emergencyContactName;
    private String emergencyContactPhone;
    /** Last 4 digits of the ID number (CCCD); the full number is never returned. */
    private String cccdCuoi4;
    /** ID card issue date. */
    private LocalDate ngayCapCccd;
    private String notes;
    private Long sourceId;
    private String sourceName;
    private Long sourceDetailId;
    private String sourceDetailName;
    private Long referredByCustomerId;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private List<DuplicateWarning> duplicateWarnings;
    /** SYS-11: hồ sơ đã ngừng dùng. */
    private Boolean ngungDung;
    /** SYS-06: lần sửa này tạo yêu cầu đổi họ tên chờ duyệt (NAME_LOCKED_NEEDS_APPROVAL), họ tên chưa đổi. */
    private String ketQuaDoiTen;

    @Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
    public static class DuplicateWarning {
        private Long customerId;
        private String customerCode;
        private String fullName;
        private String phone;
        private String matchField;
    }
}
