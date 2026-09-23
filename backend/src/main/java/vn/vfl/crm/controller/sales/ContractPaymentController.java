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
     * POST /api/v1/contracts/{id}/confirm-payment
     *
     * <p>{@code Idempotency-Key} do client sinh và giữ nguyên khi bấm lại. Bấm hai lần không
     * cấp gói hai lần: hợp đồng đã {@code completed} trả lại kết quả cũ kèm
     * {@code idempotentReplay = true}.
     *
     * <p>Lỗi: 403 thiếu quyền tại CLB, 404 hợp đồng ngoài tenant, 409 hợp đồng đã huỷ,
     * 400 chưa có phiếu thu nào để xác nhận.
     */
    @PostMapping("/{id}/confirm-payment")
    public ResponseEntity<ApiResponse<KetQua>> confirmPayment(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey) {
        return ResponseEntity.ok(ApiResponse.ok(service.xacNhanDaThanhToan(id, idempotencyKey)));
    }
}
