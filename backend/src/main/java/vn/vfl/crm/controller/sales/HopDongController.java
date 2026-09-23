package vn.vfl.crm.controller.sales;

import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;
import vn.vfl.crm.service.sales.contract.HopDongCommandService.ChuyenTrangThai;
import vn.vfl.crm.service.sales.contract.HopDongCommandService.ThuTien;
import vn.vfl.crm.service.sales.contract.HopDongQueryService;

/**
 * Màn Hợp đồng: danh sách, chi tiết, chuyển bước và ghi phiếu thu.
 *
 * <h2>Vì sao là {@code /contracts} chứ không phải {@code /orders}</h2>
 *
 * Frontend gọi ba endpoint {@code PUT /orders/{id}}, {@code POST /orders/{id}/transition},
 * {@code POST /orders/{id}/thanh-toan} — cả ba <strong>chưa từng tồn tại</strong>, nên sửa
 * báo giá, chuyển bước và ghi phiếu thu đều nhận 404/405 từ ngày màn được dựng.
 *
 * <p>Chúng được viết ở đây, dưới {@code /api/v1/contracts}, vì đó là root mà TK03 của
 * {@code docs/hop-dong-hoi-vien} quy định và là nơi tiến trình hợp đồng thực sự sống.
 * {@code /api/v1/orders} vẫn là API đơn hàng cấp thấp — một hợp đồng CÓ một đơn hàng, nó
 * không LÀ một đơn hàng.
 *
 * <p>Phản hồi trả DTO đúng hình dạng frontend (cùng quy ước {@code SanPhamViews},
 * {@code LeadViews}), nên không có tầng map ở giữa để hai contract trôi khỏi nhau.
 */
@RestController
@RequestMapping("/api/v1/contracts")
@RequiredArgsConstructor
public class HopDongController {

    private final HopDongQueryService queryService;
    private final HopDongCommandService commandService;

    /** GET /api/v1/contracts — danh sách trong tầm với, lọc theo trạng thái và CLB. */
    @GetMapping
    public HopDongViews.Paged<HopDongViews.HopDong> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String trangThai,
            @RequestParam(required = false) String locationId) {
        return queryService.list(page, pageSize, search, trangThai, locationId);
    }

    /**
     * POST /api/v1/contracts — tạo hợp đồng.
     *
     * <p>Nhận hình dạng {@code CreateOrderRequest} (đơn + dòng + nguồn giảm) và trả về hợp
     * đồng đã dựng. Tạo cả {@code orders} lẫn {@code contracts} trong một transaction: một
     * đơn hàng không có chứng từ đi kèm là dữ liệu mồ côi, và hợp đồng đó sẽ không xuất hiện
     * ở danh sách.
     */
    @PostMapping
    public HopDongViews.HopDong create(
            @jakarta.validation.Valid @RequestBody vn.vfl.crm.dto.sales.CreateOrderRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey) {
        return commandService.tao(body, idempotencyKey);
    }

    /** GET /api/v1/contracts/{id} — chi tiết kèm {@code allowedActions}. */
    @GetMapping("/{id}")
    public HopDongViews.HopDong detail(@PathVariable Long id) {
        return queryService.detail(id);
    }

    /**
     * POST /api/v1/contracts/{id}/transition — một cửa cho mọi bước của tiến trình.
     *
     * <p>Quyền kiểm theo TỪNG lệnh tại CLB bán, không phải một quyền cho cả màn: chốt bán,
     * phát hành, ký và hoàn tất có bốn hậu quả khác nhau.
     *
     * <p>Lỗi: 403 thiếu quyền, 409 {@code INVALID_TRANSITION} / {@code PAYMENT_INSUFFICIENT} /
     * {@code BLOCK_WHILE_OPEN}, 422 thiếu lý do huỷ hoặc trạng thái đích không ánh xạ được.
     */
    @PostMapping("/{id}/transition")
    public HopDongViews.HopDong transition(
            @PathVariable Long id,
            @RequestBody ChuyenTrangThai body,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey) {
        return commandService.chuyenTrangThai(id, body, idempotencyKey);
    }

    /**
     * POST /api/v1/contracts/{id}/thanh-toan — ghi một phiếu thu.
     *
     * <p>Phiếu ra đời ở {@code pending}: người ghi phiếu không mặc nhiên khẳng định được tiền
     * đã về. Xác minh là {@code PAYMENT_CONFIRM}, qua {@code /confirm-payment}.
     */
    @PostMapping("/{id}/thanh-toan")
    public HopDongViews.HopDong thanhToan(
            @PathVariable Long id,
            @RequestBody ThuTien body,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey) {
        return commandService.thuTien(id, body, idempotencyKey);
    }
}
