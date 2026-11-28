package vn.vfl.crm.controller.hoivien;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.hoivien.TakeCareViews.GhiTakeCare;
import vn.vfl.crm.dto.hoivien.TakeCareViews.GiaoTakeCare;
import vn.vfl.crm.dto.hoivien.TakeCareViews.KetQuaGiao;
import vn.vfl.crm.dto.hoivien.TakeCareViews.SuaTakeCare;
import vn.vfl.crm.dto.hoivien.TakeCareViews.TakeCare;
import vn.vfl.crm.service.hoivien.HoiVienTakeCareService;

/**
 * Lịch sử take care hội viên (V63). {@code id} là id hồ sơ hội viên (member), như {@code /v1/memberships/{id}}.
 * Quyền: xem cần {@code MEMBER_VIEW}; ghi cần là sale / PT đang phụ trách gói của hội viên hoặc {@code MEMBER_MANAGE};
 * sửa, xoá, đổi người take care cần {@code MEMBER_MANAGE} (V64).
 */
@RestController
@RequestMapping("/api/v1/hoi-vien/{id}/take-care")
@RequiredArgsConstructor
public class HoiVienTakeCareController {

    private final HoiVienTakeCareService service;

    @GetMapping
    public Paged<TakeCare> lichSu(@PathVariable Long id,
                                  @RequestParam(required = false) String vaiTro,
                                  @RequestParam(defaultValue = "1") int page,
                                  @RequestParam(defaultValue = "20") int pageSize) {
        return service.lichSu(id, vaiTro, page, pageSize);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TakeCare ghi(@PathVariable Long id, @Valid @RequestBody GhiTakeCare req) {
        return service.ghi(id, req);
    }

    @PutMapping("/{takeCareId}")
    public TakeCare sua(@PathVariable Long id, @PathVariable Long takeCareId, @Valid @RequestBody SuaTakeCare req) {
        return service.sua(id, takeCareId, req);
    }

    @DeleteMapping("/{takeCareId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void xoa(@PathVariable Long id, @PathVariable Long takeCareId) {
        service.xoa(id, takeCareId);
    }

    /** Đổi Sale / PT take care trên mọi gói còn hạn của hội viên. */
    @PostMapping("/giao")
    public KetQuaGiao giao(@PathVariable Long id, @Valid @RequestBody GiaoTakeCare req) {
        return service.giao(id, req);
    }
}
