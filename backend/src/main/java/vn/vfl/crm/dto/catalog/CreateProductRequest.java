package vn.vfl.crm.dto.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

/**
 * Bảng products không có service_type_id/description: dịch vụ gắn theo từng
 * product_version qua plan_benefits.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateProductRequest {
    @NotBlank @Size(max = 40) private String code;
    @NotBlank @Size(max = 150) private String name;
    /** membership_plan | day_pass | pt_package | retail ... */
    @NotBlank @Size(max = 30) private String productType;
    /** membership | day_pass | pt ... (mặc định suy từ productType nếu bỏ trống) */
    @Size(max = 20) private String revenueCategory;
    private Boolean isActive;
}
