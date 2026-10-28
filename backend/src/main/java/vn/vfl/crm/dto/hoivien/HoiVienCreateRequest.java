package vn.vfl.crm.dto.hoivien;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class HoiVienCreateRequest {

    /**
     * Existing customer to turn into a member. When set, the identity fields below are ignored
     * and the customer's own details are used — that is the path that cannot create a
     * duplicate person, so it is the preferred one.
     */
    private String customerId;

    /**
     * Required only when {@link #customerId} is absent, so the service validates it rather
     * than the annotation: with a customer chosen, demanding a name again would reject a
     * perfectly valid request.
     */
    private String hoTen;

    /** Required only when {@link #customerId} is absent. See {@link #hoTen}. */
    private String soDienThoai;

    private String email;
    private String gioiTinh;
    private String ngaySinh;

    @NotNull
    private String locationId;

    private String ghiChu;
}
