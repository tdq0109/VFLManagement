package vn.vfl.crm.controller.customer;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.customer.HoSoKhachViews;
import vn.vfl.crm.service.customer.HoSoKhachService;

import java.util.List;

/**
 * Hồ sơ khách theo SRS v1.0 (SYS-01/06/07/08/10/11). Trả JSON thẳng (không bọc ApiResponse),
 * lỗi theo ProblemDetails kèm {@code code}. Phạm vi đọc / ghi theo {@code CustomerScopeResolver}.
 */
@RestController
@RequestMapping("/api/v1/customers")
public class HoSoKhachController {

    private final HoSoKhachService hoSo;

    public HoSoKhachController(HoSoKhachService hoSo) {
        this.hoSo = hoSo;
    }

    /** SYS-01: hồ sơ đang dùng cùng SĐT (khách ngoài phạm vi bị che). */
    @GetMapping("/trung-sdt")
    public List<HoSoKhachViews.KhachTimThay> trungSdt(@RequestParam String sdt,
                                                      @RequestParam(required = false) Long boQuaId) {
        return hoSo.xemTrung(sdt, boQuaId);
    }

    /** SYS-10: tra cứu toàn công ty. */
    @GetMapping("/tra-cuu")
    public List<HoSoKhachViews.KhachTimThay> traCuu(@RequestParam String q) {
        return hoSo.traCuu(q);
    }

    /** SYS-06: yêu cầu đổi họ tên đang chờ người xem duyệt. */
    @GetMapping("/yeu-cau-doi-ten")
    public List<HoSoKhachViews.YeuCauDoiTen> yeuCauDoiTen() {
        return hoSo.yeuCauChoDuyet();
    }

    @PostMapping("/yeu-cau-doi-ten/{yeuCauId}/duyet")
    public HoSoKhachViews.YeuCauDoiTen duyetDoiTen(@PathVariable Long yeuCauId,
                                                   @RequestBody HoSoKhachViews.DuyetDoiTen in) {
        return hoSo.duyetDoiTen(yeuCauId, in);
    }

    @GetMapping("/{id}/ho-so-srs")
    public HoSoKhachViews.HoSoSrs hoSoSrs(@PathVariable Long id) {
        return hoSo.hoSoSrs(id);
    }

    /** SYS-07 */
    @PostMapping("/{id}/dong-y")
    public HoSoKhachViews.HoSoSrs ghiDongY(@PathVariable Long id, @RequestBody HoSoKhachViews.GhiDongY in) {
        return hoSo.ghiDongY(id, in);
    }

    /** SYS-08 */
    @PutMapping("/{id}/giam-ho")
    public HoSoKhachViews.HoSoSrs ganGiamHo(@PathVariable Long id, @RequestBody HoSoKhachViews.GanGiamHo in) {
        return hoSo.ganGiamHo(id, in);
    }

    /** SYS-11 */
    @PostMapping("/{id}/ngung-dung")
    public HoSoKhachViews.HoSoSrs ngungDung(@PathVariable Long id, @RequestBody HoSoKhachViews.LenhNgungDung in) {
        return hoSo.ngungDung(id, in);
    }
}
