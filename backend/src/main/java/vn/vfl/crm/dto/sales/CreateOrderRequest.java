package vn.vfl.crm.dto.sales;

import jakarta.validation.constraints.NotNull;
import lombok.*;
import java.util.List;

@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class CreateOrderRequest {
    @NotNull private Long branchId;
    @NotNull private Long customerId;
    private Long leadId;
    private String channel; // in_store, online
    private String notes;
    @NotNull private List<OrderItemRequest> items;

    /* ───────────────── Nguồn giảm CẤP HỢP ĐỒNG ─────────────────
     *
     * Khác với discountRate/discountAmount của từng dòng: đây là khoản giảm áp lên cả hợp
     * đồng, và là chỗ trần 30% được kiểm. D09 — Phase 1 chọn ĐÚNG MỘT nguồn.
     *
     * Bỏ trống = không có khoản giảm cấp hợp đồng (từng dòng vẫn có thể hạ đơn giá).
     */

    /** {@code none} | {@code program} | {@code manual}. */
    private String discountSource;

    /** Bắt buộc khi {@code discountSource = "program"}. Chuỗi thập phân. */
    private String promotionId;

    /** Bắt buộc khi {@code discountSource = "manual"}. Chuỗi thập phân. */
    private String manualAmount;

    /** Bắt buộc khi {@code discountSource = "manual"}. */
    private String manualReason;

    /**
     * Dấu vân tay nhận từ {@code POST /contracts/preview}.
     *
     * <p>Server tính lại từ đầu rồi so; khác nghĩa là preview đã cũ → {@code QUOTE_CHANGED}.
     * Bỏ trống thì vẫn tạo được (client chưa preview), nhưng khi đó không có gì bảo đảm con
     * số người dùng nhìn thấy là con số được ghi.
     */
    private String quoteDigest;
}
