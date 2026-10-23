package vn.vfl.crm.controller.access;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.checkin.CheckInQuayViews;
import vn.vfl.crm.service.access.CheckInQuayService;

import java.util.List;

/**
 * Check-in tại quầy (đợt D — SRS v2.1 CHK-01…07, CHK-10, PTB-06).
 * <ul>
 *   <li>{@code GET /tim} — CHK-01: tìm khách theo QR / mã / SĐT; {@code quet=true} khi chuỗi đến từ camera.</li>
 *   <li>{@code GET /khach/{id}} — hồ sơ vào cửa: gói, hạn, CLB, còn lại; quyền theo thứ tự CHK-02.</li>
 *   <li>{@code POST /vao-cua} — CHK-05 / CHK-06: đạt thì ghi lượt vào, không đạt thì ghi lượt bị từ chối.</li>
 *   <li>{@code POST /ngoai-le} — CHK-07: Quản lý CLB cho vào ngoại lệ, bắt buộc lý do.</li>
 *   <li>{@code GET /luot} — lượt vào / bị từ chối / ngoại lệ trong ngày tại CLB.</li>
 * </ul>
 * Bị từ chối là kết quả nghiệp vụ, không phải lỗi HTTP: {@code /vao-cua} trả 200 với
 * {@code ketQua = tu-choi} và mã lý do. Quyền {@code CHECKIN_PERFORM} kiểm theo {@code locationId}.
 */
@RestController
@RequestMapping("/api/v1/check-in")
public class CheckInQuayController {

    private final CheckInQuayService service;

    public CheckInQuayController(CheckInQuayService service) {
        this.service = service;
    }

    @GetMapping("/tim")
    public CheckInQuayViews.KetQuaTim tim(@RequestParam(required = false) String q,
                                          @RequestParam Long locationId,
                                          @RequestParam(defaultValue = "false") boolean quet) {
        return service.tim(q, locationId, quet);
    }

    @GetMapping("/khach/{khachId}")
    public CheckInQuayViews.HoSo hoSo(@PathVariable Long khachId, @RequestParam Long locationId) {
        return service.hoSo(khachId, locationId);
    }

    @PostMapping("/vao-cua")
    public CheckInQuayViews.KetQua vaoCua(@RequestBody CheckInQuayViews.VaoCua in) {
        return service.vaoCua(in);
    }

    @PostMapping("/ngoai-le")
    public CheckInQuayViews.KetQua ngoaiLe(@RequestBody CheckInQuayViews.NgoaiLe in) {
        return service.ngoaiLe(in);
    }

    @GetMapping("/luot")
    public List<CheckInQuayViews.Luot> luot(@RequestParam Long locationId,
                                            @RequestParam(required = false) String ngay,
                                            @RequestParam(required = false) String chi) {
        return service.luotTrongNgay(locationId, ngay, chi);
    }
}
