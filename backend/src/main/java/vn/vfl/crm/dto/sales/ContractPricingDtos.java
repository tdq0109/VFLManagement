package vn.vfl.crm.dto.sales;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Hợp đồng dây (wire contract) của {@code POST /api/v1/contracts/preview}.
 *
 * <h2>Quy ước đã khóa, áp dụng cho mọi trường ở đây</h2>
 *
 * <ul>
 *   <li><strong>ID bigint là chuỗi thập phân</strong>, không phải số JSON. {@code "12345"} chứ
 *       không phải {@code 12345}. Theo {@code docs/contracts/membership-decisions.md} §3: một
 *       id lớn hơn 2^53 mất chính xác khi đi qua {@code Number} của JavaScript, và mất im
 *       lặng.</li>
 *   <li><strong>Tiền là chuỗi thập phân + mã tiền tệ</strong>: {@code "amount": "150000.00"},
 *       {@code "currency": "VND"}. Theo §4 cùng tài liệu. Không dùng {@code double} ở bất kỳ
 *       đầu nào của đường truyền.</li>
 * </ul>
 */
public final class ContractPricingDtos {

    private ContractPricingDtos() {
    }

    /** Một dòng gói trong yêu cầu preview. */
    public record LineRequest(
            /** ID phiên bản sản phẩm, chuỗi thập phân. */
            @NotNull(message = "productVersionId là bắt buộc")
            String productVersionId,

            @Min(value = 1, message = "Số lượng phải từ 1")
            int quantity,

            /**
             * Đơn giá thực bán, chuỗi thập phân. Bỏ trống = bán đúng giá niêm yết.
             *
             * <p>Gửi giá thấp hơn niêm yết KHÔNG phải cách lách trần: phần chênh được cộng vào
             * tổng khoản giảm và chịu chung trần 30%.
             */
            String unitPriceGross) {
    }

    /**
     * Yêu cầu tính giá.
     *
     * <p>Không có {@code tenantId}: tenant lấy từ principal đã xác thực. Một payload nói mình
     * thuộc tenant nào là một payload tự khai quyền.
     */
    public record PreviewRequest(
            @NotNull(message = "branchId là bắt buộc")
            String branchId,

            /** {@code new} | {@code renew} | {@code extension}. Bỏ trống = {@code new}. */
            String contractType,

            @NotEmpty(message = "Hợp đồng phải có ít nhất một dòng gói")
            @Valid
            List<LineRequest> lines,

            /**
             * {@code none} | {@code program} | {@code manual}.
             *
             * <p>D09: Phase 1 chọn ĐÚNG MỘT nguồn, không cộng dồn. Gửi kèm dữ liệu của nguồn
             * còn lại bị từ chối, không phải bị bỏ qua.
             */
            String discountSource,

            /** Bắt buộc khi {@code discountSource = "program"}. */
            String promotionId,

            /** Bắt buộc khi {@code discountSource = "manual"}. Chuỗi thập phân. */
            String manualAmount,

            /** Bắt buộc khi {@code discountSource = "manual"}. */
            @Size(max = 500, message = "Lý do tối đa 500 ký tự")
            String manualReason) {
    }

    /** Kết quả phân bổ cho một dòng. Tổng các dòng khớp chính xác tổng hợp đồng. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LineBreakdownResponse(
            int lineNo,
            String productVersionId,
            String productName,
            int quantity,
            String listPriceGross,
            String unitPriceGross,
            String lineBase,
            String lineDiscount,
            String allocatedDiscount,
            String grossAmount,
            String taxRate,
            String taxAmount,
            String netAmount) {
    }

    /**
     * Kết quả tính giá — <strong>nguồn chính thức</strong>.
     *
     * <p>FE hiển thị các con số này, không tự tính lại. Nếu FE tính ra số khác thì số của FE
     * sai; lệnh xác nhận sẽ tính lại từ đầu ở BE và không đọc bất cứ tổng tiền nào FE gửi lên.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PreviewResponse(
            String currency,

            /** Σ(số lượng × giá niêm yết), trước mọi khoản giảm. */
            String baseAmount,
            /** Phần base thuộc phạm vi chương trình đang chọn. */
            String eligibleBase,

            String discountSource,
            String promotionId,
            String promotionCode,
            String promotionName,
            String promotionKind,
            String promotionValue,
            String manualReason,

            String lineDiscount,
            String sourceDiscount,
            /** lineDiscount + sourceDiscount — con số chịu trần. */
            String discountAmount,
            /** round(baseAmount × 0,30). Không quyền nào vượt được. */
            String capAmount,
            /** Phần dư còn có thể giảm thêm: capAmount − discountAmount. */
            String remainingDiscountRoom,
            String effectiveRate,
            String capRate,

            String totalGross,
            String totalTax,
            String totalNet,

            List<LineBreakdownResponse> lines,

            /**
             * Dấu vân tay của bộ input đã sinh ra kết quả này.
             *
             * <p>Tên {@code quoteDigest} lấy theo TK04 của
             * {@code docs/hop-dong-hoi-vien/04-thiet-ke-ky-thuat.md}, nơi lệnh
             * {@code confirm-sale} so digest và trả {@code QUOTE_CHANGED} khi khác. Đặt tên
             * khác sẽ buộc FE mang hai khái niệm cho cùng một thứ.
             *
             * <p>Gửi lại nguyên văn khi xác nhận hợp đồng. Khác giá trị BE tính lại = có gì đó
             * đã đổi giữa hai lần (bỏ dòng, sửa số lượng, chương trình bị sửa) → 409, tính lại.
             */
            String quoteDigest,

            /** Lý do một chương trình không áp được, hoặc ghi chú tính toán. */
            List<String> notes) {
    }
}
