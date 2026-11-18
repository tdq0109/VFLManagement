package vn.vfl.crm.controller.sales;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.sales.DonPhiDichVuDtos;
import vn.vfl.crm.service.sales.DonPhiDichVuService;

import java.util.List;

/**
 * ORD-06 — Đơn phí dịch vụ. Không qua hợp đồng, không sinh gói.
 *
 * <ul>
 *   <li>{@code POST /} tạo đơn (Đã chốt). 409 {@code REQUEST_NOT_APPROVED} / {@code FEE_ORDER_EXISTS}
 *       khi gắn yêu cầu thay đổi gói chưa duyệt / đã có đơn phí.</li>
 *   <li>{@code POST /{id}/thu-tien} một phiếu thu đã xác minh; cần {@code PAYMENT_CONFIRM} tại CLB.
 *       Gửi {@code Idempotency-Key} để bấm lại không thu hai lần.</li>
 *   <li>{@code POST /{id}/huy} chỉ khi chưa thu đồng nào.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/don-phi-dich-vu")
public class DonPhiDichVuController {

    private final DonPhiDichVuService service;

    public DonPhiDichVuController(DonPhiDichVuService service) {
        this.service = service;
    }

    @GetMapping
    public Paged<DonPhiDichVuDtos.DonPhi> list(@RequestParam(required = false) String khachHangId,
                                               @RequestParam(required = false) String locationId,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer pageSize) {
        return service.danhSach(khachHangId, locationId, page, pageSize);
    }

    @GetMapping("/{id}")
    public DonPhiDichVuDtos.DonPhi detail(@PathVariable String id) {
        return service.chiTiet(id);
    }

    @PostMapping
    public DonPhiDichVuDtos.DonPhi create(@RequestBody DonPhiDichVuDtos.TaoDon input) {
        return service.tao(input);
    }

    @PostMapping("/{id}/thu-tien")
    public DonPhiDichVuDtos.KetQuaThu thuTien(@PathVariable String id,
                                              @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                              @RequestBody(required = false) DonPhiDichVuDtos.ThuTien input) {
        return service.thuTien(id, input, key);
    }

    @PostMapping("/{id}/huy")
    public DonPhiDichVuDtos.DonPhi huy(@PathVariable String id, @RequestBody DonPhiDichVuDtos.Huy input) {
        return service.huy(id, input);
    }
}
