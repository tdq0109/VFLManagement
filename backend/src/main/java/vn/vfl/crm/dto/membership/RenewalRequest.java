package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.*;

/**
 * Start a renewal of an existing package (BE-10D).
 *
 * <p>A renewal is a new sale: it names the product version being sold for the next cycle. It
 * carries no price and no payment — the sales and finance flows own those.
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RenewalRequest {

    /** The plan for the next cycle. May differ from the source package's plan. */
    @NotNull(message = "productVersionId là bắt buộc")
    private Long productVersionId;

    @Min(value = 1, message = "quantity phải >= 1")
    private Integer quantity;
}
