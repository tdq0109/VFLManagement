package vn.vfl.crm.controller.crm;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.trial.VeTraiNghiemDtos;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.trial.TrialPassService;

import java.util.List;

/**
 * Vé trải nghiệm (CRM-08, CHK-05). Cấp vé đi từ màn Lead: {@code POST /api/v1/lead/{id}/ve-trai-nghiem}.
 *
 * <p>Mã lỗi 409: {@code TRIAL_NOT_ELIGIBLE} (khách đã nhận đủ số lần), {@code TRIAL_NOT_PAID},
 * {@code TRIAL_USED_UP}, {@code TRIAL_EXPIRED}, {@code TRIAL_CANCELLED}, {@code WRONG_CLUB},
 * {@code TRIAL_WRONG_SERVICE}, {@code DUPLICATE_CHECKIN} (quét lại trong 30 phút).
 */
@RestController
@RequestMapping("/api/v1/ve-trai-nghiem")
public class VeTraiNghiemController {

    private final TrialPassService service;

    public VeTraiNghiemController(TrialPassService service) {
        this.service = service;
    }

    /** Loại vé đang cấp / bán được; có {@code khachHangId} thì kèm số lần khách đã nhận. */
    @GetMapping("/loai")
    public List<VeTraiNghiemDtos.LoaiVe> loai(@RequestParam(required = false) String khachHangId,
                                              @RequestParam(required = false) String locationId) {
        return service.loaiVe(idOrNull(khachHangId), idOrNull(locationId));
    }

    @GetMapping
    public List<VeTraiNghiemDtos.Ve> list(@RequestParam String khachHangId) {
        return service.cuaKhachCoQuyen(id(khachHangId));
    }

    @GetMapping("/{id}")
    public VeTraiNghiemDtos.Ve detail(@PathVariable String id) {
        return service.chiTiet(id(id));
    }

    @PostMapping("/{id}/vao-cua")
    public VeTraiNghiemDtos.KetQuaVaoCua vaoCua(@PathVariable String id, @RequestBody VeTraiNghiemDtos.VaoCua input) {
        return service.vaoCua(id(id), input == null ? null : idOrNull(input.locationId()));
    }

    @PostMapping("/{id}/huy")
    public VeTraiNghiemDtos.Ve huy(@PathVariable String id, @RequestBody VeTraiNghiemDtos.Huy input) {
        return service.huy(id(id), input == null ? null : input.lyDo());
    }

    /** Vé có phí: thu đủ tiền một lần; cần {@code PAYMENT_CONFIRM} tại CLB của đơn. */
    @PostMapping("/{id}/thu-tien")
    public VeTraiNghiemDtos.Ve thuTien(@PathVariable String id,
                                       @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                       @RequestBody(required = false) VeTraiNghiemDtos.ThuTien input) {
        return service.thuTien(id(id), input == null ? null : input.phuongThuc(),
                input == null ? null : input.maThamChieu(), key);
    }

    private static Long id(String v) {
        Long id = idOrNull(v);
        if (id == null) throw ProblemException.notFound("Không tìm thấy vé trải nghiệm.");
        return id;
    }

    private static Long idOrNull(String v) {
        if (v == null || v.isBlank()) return null;
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            throw ProblemException.badRequest("Mã không hợp lệ.");
        }
    }
}
