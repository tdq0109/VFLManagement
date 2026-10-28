package vn.vfl.crm.controller.admin;

import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.service.admin.DoiSoatService;
import vn.vfl.crm.service.admin.DoiSoatService.BangDoiSoat;
import vn.vfl.crm.service.membership.MembershipScheduleService;

import java.util.List;
import java.util.Map;

/**
 * Bảng đối soát vận hành — §17.
 *
 * <p>Sáu tín hiệu, mỗi tín hiệu là một lỗi ĐÃ XẢY RA THẬT trong đợt này. Xem
 * {@link DoiSoatService}.
 *
 * <p>Quyền {@code RECONCILIATION_VIEW} ở cấp TENANT, không cấp CLB: dữ liệu ở đây gộp tiền, hợp
 * đồng và gói của toàn tenant, nên một trưởng CLB xem được là xem được số liệu CLB khác.
 */
@RestController
@RequestMapping("/api/v1/doi-soat")
@RequiredArgsConstructor
public class DoiSoatController {

    private final DoiSoatService doiSoatService;
    private final MembershipScheduleService scheduleService;

    /** GET /api/v1/doi-soat — sáu con số. {@code sach = true} nghĩa là không tín hiệu LỖI nào. */
    @GetMapping
    public ResponseEntity<ApiResponse<BangDoiSoat>> bang() {
        return ResponseEntity.ok(ApiResponse.ok(doiSoatService.bang()));
    }

    /**
     * GET /api/v1/doi-soat/{ma} — các bản ghi đang lệch của một tín hiệu.
     *
     * <p>Giới hạn tối đa 200 dòng: đây là màn chẩn đoán để biết lỗi trông như thế nào, không
     * phải màn duyệt dữ liệu. Lệch hơn 200 bản ghi thì vấn đề là hệ thống, không phải từng dòng.
     */
    @GetMapping("/{ma}")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> chiTiet(
            @PathVariable @Size(max = 60) String ma,
            @RequestParam(defaultValue = "50") int gioiHan) {
        return ResponseEntity.ok(ApiResponse.ok(doiSoatService.chiTiet(ma, gioiHan)));
    }

    /**
     * POST /api/v1/doi-soat/kich-hoat-den-han — chạy tay lượt kích hoạt gói đã hẹn.
     *
     * <p>Cùng lệnh mà job theo lịch gọi. Có nút chạy tay vì tín hiệu {@code GOI_HEN_QUA_HAN}
     * cho biết job đã không chạy, và lúc đó người vận hành cần một cách xử lý ngay thay vì chờ
     * lượt sau.
     */
    @PostMapping("/kich-hoat-den-han")
    public ResponseEntity<ApiResponse<MembershipScheduleService.KetQua>> kichHoatDenHan() {
        return ResponseEntity.ok(ApiResponse.ok(
                doiSoatService.chayKichHoatDenHan(scheduleService)));
    }
}
