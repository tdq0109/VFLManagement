package vn.vfl.crm.dto.sales;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class OrderItemParticipantRequest {
    /**
     * Khách đã có. Bỏ trống khi người này CHƯA có hồ sơ và gửi {@link #newCustomer} — gia đình
     * mua gói Family thường có người tập lần đầu. Kiểm "có một trong hai" nằm ở service.
     */
    private Long customerId;

    /**
     * Người MỚI trong gói Family: hồ sơ khách được tạo cùng transaction với hợp đồng
     * ({@code HopDongCommandService.tao}), rồi điền {@link #customerId}.
     */
    @jakarta.validation.Valid
    private NguoiMoi newCustomer;

    @Size(max = 50, message = "relationshipLabel tối đa 50 ký tự")
    private String relationshipLabel;

    public OrderItemParticipantRequest(Long customerId, String relationshipLabel) {
        this.customerId = customerId;
        this.relationshipLabel = relationshipLabel;
    }

    /** Người đi kèm chưa có hồ sơ. SĐT không bắt buộc: trẻ em thường không có số riêng. */
    @Getter @Setter @NoArgsConstructor @AllArgsConstructor
    public static class NguoiMoi {
        @jakarta.validation.constraints.NotBlank(message = "Nhập họ tên người sử dụng gói.")
        @Size(max = 150)
        private String fullName;
        @Size(max = 30)
        private String phone;
        private java.time.LocalDate dateOfBirth;
        @Size(max = 30)
        private String gender;
    }
}

