package vn.vfl.crm.controller.sales;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.sales.ContractPricingDtos.PreviewRequest;
import vn.vfl.crm.dto.sales.ContractPricingDtos.PreviewResponse;
import vn.vfl.crm.service.sales.pricing.ContractPricingService;

/**
 * Xem trước giá một hợp đồng trước khi lập.
 *
 * <h2>Đường dẫn theo thiết kế của dự án</h2>

 * {@code POST /api/v1/contracts/preview} — đúng tên trong
 * {@code docs/hop-dong-hoi-vien/04-thiet-ke-ky-thuat.md} TK03. Dùng tên đó thay vì đặt tên
 * riêng để sau này không có hai endpoint preview cùng làm một việc.
 *
 * <h2>Vì sao tách khỏi {@code /api/v1/orders}</h2>
 *
 * Preview không tạo gì cả: không đơn hàng, không bản nháp, không giữ chỗ. Đặt nó dưới
 * {@code /orders} sẽ gợi ý rằng phải có một đơn hàng trước mới xem được giá — trong khi màn
 * lập hợp đồng cần thấy tiền ngay khi người dùng vừa chọn gói đầu tiên.
 *
 * <h2>Đây là nguồn tiền chính thức</h2>
 *
 * Con số trả về là con số hợp đồng sẽ mang. FE hiển thị chúng, không tự tính. Lệnh xác nhận
 * sau đó <strong>tính lại từ đầu</strong> và không đọc bất kỳ tổng tiền nào FE gửi lên; nó chỉ
 * so {@code quoteDigest} để biết preview có còn khớp input không.
 *
 * <p>Controller mỏng theo đúng cấu trúc repo: kiểm quyền, kiểm tenant, tính tiền đều ở
 * {@link ContractPricingService}. Ở đây chỉ có định tuyến và envelope.
 */
@RestController
@RequestMapping("/api/v1/contracts")
@RequiredArgsConstructor
public class ContractPricingController {

    private final ContractPricingService pricingService;

    /**
     * POST /api/v1/contracts/preview
     *
     * <p>Lỗi theo error contract đã khóa:
     * <ul>
     *   <li>403 — không có quyền lập hợp đồng tại CLB được yêu cầu;</li>
     *   <li>404 — CLB hoặc chương trình không thuộc tenant của người gọi;</li>
     *   <li>409 — vượt trần 30%, hoặc chương trình hết hiệu lực / sai phạm vi;</li>
     *   <li>422 — thiếu lý do giảm tay, nguồn giảm không hợp lệ, số tiền sai định dạng.</li>
     * </ul>
     */
    @PostMapping("/preview")
    public ResponseEntity<ApiResponse<Object>> preview(
            @Valid @RequestBody PreviewRequest req) {
        PreviewResponse goc = pricingService.preview(req);
        /* Đợt C: cùng object JSON có thêm phần cộng dồn KM/voucher/giảm tay và hạn mức giảm tay của
           người lập (ORD-01). Hình dạng gốc giữ nguyên (PreviewDayDu bọc nó bằng @JsonUnwrapped). */
        Object data = pricingService.kemHanMuc(req, goc);
        return ResponseEntity.ok(ApiResponse.ok(data != null ? data : goc));
    }
}
