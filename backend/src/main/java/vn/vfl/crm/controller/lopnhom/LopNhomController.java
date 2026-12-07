package vn.vfl.crm.controller.lopnhom;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.lopnhom.LopNhomViews;
import vn.vfl.crm.service.lopnhom.LopNhomService;

import java.util.List;

/**
 * Lớp nhóm (CLS-01…03, SRS v2.2). JSON trần, lỗi ProblemDetails, id dạng chuỗi — khớp
 * {@code features/lop-nhom/api.ts} của frontend.
 *
 * <ul>
 *   <li>GET/POST /api/v1/lop-nhom/danh-muc, PATCH /danh-muc/{id} — category lớp</li>
 *   <li>GET /api/v1/lop-nhom/studio?locationId&amp;tatCa, POST /studio, PATCH /studio/{id} — studio của CLB (sửa, ngừng, dùng lại)</li>
 *   <li>GET /api/v1/lop-nhom/hlv?locationId — người đứng lớp được</li>
 *   <li>GET /api/v1/lop-nhom/lop?locationId&amp;danhMucId&amp;trangThai&amp;q, GET /lop/{id}, POST /lop, PUT /lop/{id},
 *       POST /lop/{id}/ngung</li>
 *   <li>GET /api/v1/lop-nhom/buoi?locationId&amp;tuNgay&amp;denNgay&amp;lopId, PATCH /buoi/{id}, POST /buoi/{id}/huy</li>
 *   <li>GET /api/v1/lop-nhom/hoi-vien?locationId&amp;q — hội viên đủ điều kiện</li>
 *   <li>GET/POST /api/v1/lop-nhom/lop/{id}/dang-ky, POST /dang-ky/{id}/huy</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/lop-nhom")
public class LopNhomController {

    private final LopNhomService service;

    public LopNhomController(LopNhomService service) {
        this.service = service;
    }

    @GetMapping("/danh-muc")
    public List<LopNhomViews.DanhMuc> danhMuc() {
        return service.danhMuc();
    }

    @PostMapping("/danh-muc")
    public LopNhomViews.DanhMuc taoDanhMuc(@RequestBody LopNhomViews.LuuDanhMuc body) {
        return service.luuDanhMuc(null, body);
    }

    @PatchMapping("/danh-muc/{id}")
    public LopNhomViews.DanhMuc suaDanhMuc(@PathVariable String id, @RequestBody LopNhomViews.LuuDanhMuc body) {
        return service.luuDanhMuc(id, body);
    }

    @GetMapping("/studio")
    public List<LopNhomViews.Studio> studio(@RequestParam(required = false) String locationId,
                                            @RequestParam(defaultValue = "false") boolean tatCa) {
        return service.studio(locationId, tatCa);
    }

    @PatchMapping("/studio/{id}")
    public LopNhomViews.Studio updateStudio(@PathVariable String id, @RequestBody LopNhomViews.UpdateStudio body) {
        return service.updateStudio(id, body);
    }

    @PostMapping("/studio")
    public LopNhomViews.Studio taoStudio(@RequestBody LopNhomViews.LuuStudio body) {
        return service.taoStudio(body);
    }

    @GetMapping("/hlv")
    public List<LopNhomViews.Hlv> hlv(@RequestParam(required = false) String locationId) {
        return service.hlv(locationId);
    }

    @GetMapping("/lop")
    public Paged<LopNhomViews.Lop> lop(@RequestParam(required = false) String locationId,
                                       @RequestParam(required = false) String danhMucId,
                                       @RequestParam(required = false) String trangThai,
                                       @RequestParam(required = false) String q,
                                       @RequestParam(required = false) Integer page,
                                       @RequestParam(required = false) Integer pageSize) {
        return service.danhSachLop(locationId, danhMucId, trangThai, q, page, pageSize);
    }

    @GetMapping("/lop/{id}")
    public LopNhomViews.Lop xemLop(@PathVariable String id) {
        return service.xemLop(id);
    }

    @PostMapping("/lop")
    public LopNhomViews.Lop taoLop(@RequestBody LopNhomViews.LuuLop body) {
        return service.taoLop(body);
    }

    @PutMapping("/lop/{id}")
    public LopNhomViews.Lop suaLop(@PathVariable String id, @RequestBody LopNhomViews.LuuLop body) {
        return service.suaLop(id, body);
    }

    @PostMapping("/lop/{id}/ngung")
    public LopNhomViews.Lop ngungLop(@PathVariable String id, @RequestBody LopNhomViews.LyDo body) {
        return service.ngungLop(id, body);
    }

    @GetMapping("/buoi")
    public List<LopNhomViews.BuoiLop> buoi(@RequestParam(required = false) String locationId,
                                           @RequestParam(required = false) String tuNgay,
                                           @RequestParam(required = false) String denNgay,
                                           @RequestParam(required = false) String lopId) {
        return service.buoi(locationId, tuNgay, denNgay, lopId);
    }

    @PatchMapping("/buoi/{id}")
    public LopNhomViews.BuoiLop suaBuoi(@PathVariable String id, @RequestBody LopNhomViews.SuaBuoi body) {
        return service.suaBuoi(id, body);
    }

    @PostMapping("/buoi/{id}/huy")
    public LopNhomViews.BuoiLop huyBuoi(@PathVariable String id, @RequestBody LopNhomViews.LyDo body) {
        return service.huyBuoi(id, body);
    }

    @GetMapping("/hoi-vien")
    public List<LopNhomViews.HoiVienChon> hoiVien(@RequestParam String locationId, @RequestParam(required = false) String q) {
        return service.hoiVienHopLe(locationId, q);
    }

    @GetMapping("/buoi/{id}/dang-ky")
    public List<LopNhomViews.DangKy> dangKyBuoi(@PathVariable String id) {
        return service.dangKyBuoi(id);
    }

    @PostMapping("/buoi/{id}/dang-ky")
    public LopNhomViews.DangKy taoDangKyBuoi(@PathVariable String id, @RequestBody LopNhomViews.TaoDangKy body) {
        return service.taoDangKyBuoi(id, body);
    }

    @GetMapping("/lop/{id}/dang-ky")
    public List<LopNhomViews.DangKy> dangKy(@PathVariable String id) {
        return service.dangKy(id);
    }

    @PostMapping("/lop/{id}/dang-ky")
    public LopNhomViews.DangKy taoDangKy(@PathVariable String id, @RequestBody LopNhomViews.TaoDangKy body) {
        return service.taoDangKy(id, body);
    }

    @PostMapping("/dang-ky/{id}/huy")
    public LopNhomViews.DangKy huyDangKy(@PathVariable String id, @RequestBody(required = false) LopNhomViews.LyDo body) {
        return service.huyDangKy(id, body);
    }
}
