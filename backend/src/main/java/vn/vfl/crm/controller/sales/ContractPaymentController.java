package vn.vfl.crm.controller.sales;

import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.service.sales.contract.ContractPaymentConfirmationService;
import vn.vfl.crm.service.sales.contract.ContractPaymentConfirmationService.KetQua;

/**
 * Nút "Xác nhận đã thanh toán" của màn hợp đồng.
 *
 * <p>Một lệnh gói trọn phần còn lại của quy trình: xác nhận phiếu thu đang chờ, đặt mốc Won,
 * và — nếu đã thu đủ — cấp gói rồi đóng hợp đồng. Thu một phần thì tiền vào sổ nhưng gói chưa
 * cấp; xem {@link ContractPaymentConfirmationService}.
 *
 * <p>Quyền {@code PAYMENT_CONFIRM} kiểm tại CLB bán. Sale và PT được cấp mã này theo quyết
 * định của chủ dự án — là dữ liệu grant, không phải ngoại lệ trong code.
 */
@RestController
@RequestMapping("/api/v1/contracts")
@RequiredArgsConstructor
public class ContractPaymentController {

    private final ContractPaymentConfirmationService service;

    /**
     * Thân yêu cầu — TUỲ CHỌN.
     *
     * <p>{@code expectedVersion} là {@code updatedAt} mà client vừa đọc. Vắng mặt =
     * first-writer-wins, đúng quy ước của {@code VersionCheck} và của các lệnh hội viên. Giữ
     * nó tuỳ chọn để client cũ — vốn POST không thân — không hỏng.
     */
    public record Than(java.time.OffsetDateTime expectedVersion) {}

    /**
     * POST /api/v1/contracts/{id}/confirm-payment
     *
     * <p>{@code Idempotency-Key} do client sinh và giữ nguyên khi bấm lại. Bấm hai lần không
     * cấp gói hai lần: lệnh khoá ghi dòng hợp đồng nên lời gọi thứ hai xếp hàng, rồi đọc được
     * {@code completed} và trả lại kết quả cũ kèm {@code idempotentReplay = true} và
     * {@code outcome = REPLAY}.
     *
     * <p>{@code outcome} là thứ nên rẽ nhánh theo: {@code PARTIAL} (thu chưa đủ),
     * {@code ACTIVATED} (gói đang sống), {@code SCHEDULED} (gói sống nhưng hiệu lực từ ngày
     * sau), {@code AWAITING_ACTIVATION} (đã thu đủ, gói chưa kích hoạt được — lý do ở
     * {@code vuongMacKichHoat}), {@code REPLAY}.
     *
     * <p>Lỗi: 403 thiếu quyền tại CLB, 404 hợp đồng ngoài tenant, 409 hợp đồng đã huỷ hoặc
     * {@code expectedVersion} đã cũ, 400 chưa có phiếu thu nào để xác nhận.
     */
    @PostMapping("/{id}/confirm-payment")
    public ResponseEntity<ApiResponse<KetQua>> confirmPayment(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey,
            @RequestBody(required = false) Than than) {
        return ResponseEntity.ok(ApiResponse.ok(service.xacNhanDaThanhToan(
                id, idempotencyKey, than == null ? null : than.expectedVersion())));
    }
}
