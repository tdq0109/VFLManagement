package vn.vfl.crm.controller.sales;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.sales.GiamTayViews;
import vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService;

import java.util.List;

/**
 * Duyệt giảm tay vượt hạn mức (ORD-01, RV-T25) — đợt C.
 *
 * <p>Controller mỏng: quyền (cấp L1/L2 tại CLB của đơn, bốn mắt), trạng thái và nhật ký đều ở
 * {@link DuyetGiamTayService}. Không bọc {@code ApiResponse} — cùng quy ước với màn Hợp đồng
 * ({@code HopDongController}) mà màn này đi kèm.
 *
 * <ul>
 *   <li>{@code GET  /api/v1/duyet-giam?locationId=&trangThai=} — hàng chờ / lịch sử</li>
 *   <li>{@code GET  /api/v1/contracts/{id}/duyet-giam} — tình trạng + yêu cầu mới nhất của hợp đồng</li>
 *   <li>{@code POST /api/v1/duyet-giam/{id}/duyet {ghiChu?}}</li>
 *   <li>{@code POST /api/v1/duyet-giam/{id}/tu-choi {ghiChu}} — 400 {@code REASON_REQUIRED} khi trống</li>
 *   <li>{@code POST /api/v1/duyet-giam/{id}/rut} — chỉ người lập</li>
 * </ul>
 * Lỗi: 403 {@code SELF_APPROVAL_NOT_ALLOWED} / thiếu cấp; 409 yêu cầu đã xử lý hoặc báo giá đã sửa.
 */
@RestController
@RequestMapping("/api/v1")
public class DuyetGiamTayController {

    private final DuyetGiamTayService service;

    public DuyetGiamTayController(DuyetGiamTayService service) {
        this.service = service;
    }

    @GetMapping("/duyet-giam")
    public List<GiamTayViews.YeuCau> danhSach(@RequestParam(required = false) String locationId,
                                              @RequestParam(required = false) String trangThai) {
        return service.danhSach(locationId, trangThai);
    }

    @GetMapping("/contracts/{id}/duyet-giam")
    public GiamTayViews.CuaHopDong cuaHopDong(@PathVariable Long id) {
        return service.cuaHopDong(id);
    }

    @PostMapping("/duyet-giam/{id}/duyet")
    public GiamTayViews.YeuCau duyet(@PathVariable String id,
                                     @RequestBody(required = false) GiamTayViews.GhiChu in) {
        return service.duyet(id, in);
    }

    @PostMapping("/duyet-giam/{id}/tu-choi")
    public GiamTayViews.YeuCau tuChoi(@PathVariable String id,
                                      @RequestBody(required = false) GiamTayViews.GhiChu in) {
        return service.tuChoi(id, in);
    }

    @PostMapping("/duyet-giam/{id}/rut")
    public GiamTayViews.YeuCau rut(@PathVariable String id) {
        return service.rut(id);
    }
}
