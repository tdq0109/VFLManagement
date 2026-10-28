package vn.vfl.crm.dto.sales;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.*;
import java.math.BigDecimal;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class OrderItemRequest {
    @NotNull private Long productVersionId;
    /** CHECK order_items.sale_type: new | renew | upgrade | extend | transfer (mặc định new). */
    @Pattern(regexp = "new|renew|upgrade|extend|transfer",
             message = "saleType must be one of new, renew, upgrade, extend, transfer")
    private String saleType;
    @Min(1) private Integer quantity; // default 1
    @DecimalMin("0") @DecimalMax("1") private BigDecimal discountRate; // 0-1, numeric(7,6)
    @DecimalMin("0") private BigDecimal discountAmount; // absolute discount
    private String discountReason;
    private Boolean isGift;
    private String giftDescription;
    @Min(0) private Integer bonusSessions;
    @Min(0) private Integer bonusDays;
    @Min(0) private Integer bonusMonths;

    /**
     * Ngày bắt đầu hiệu lực khách yêu cầu; {@code null} = từ thời điểm kích hoạt.
     *
     * <p>Được CHỤP xuống {@code order_items} lúc bán và đọc lại lúc kích hoạt, không truyền
     * trực tiếp vào lệnh kích hoạt: giữa hai thời điểm ấy có thể là nhiều ngày, và ngày đã hẹn
     * với khách là một phần của thứ đã bán.
     */
    private java.time.OffsetDateTime requestedStartAt;

    /** Người sử dụng gói Family. Rỗng giữ tương thích: người mua là người sử dụng. */
    @jakarta.validation.Valid
    private List<OrderItemParticipantRequest> participants;
}
