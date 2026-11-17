package vn.vfl.crm.controller.khuonmat;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import vn.vfl.crm.service.khuonmat.HoSoKhuonMatService;
import vn.vfl.crm.service.khuonmat.ThietBiKhuonMatNhan;
import vn.vfl.crm.service.khuonmat.ThietBiKhuonMatService;

import java.util.List;
import java.util.Map;

/**
 * Màn "Máy chấm công khuôn mặt" (V60).
 * <ul>
 *   <li>{@code GET/POST/PATCH /} — khai báo máy (FACE_DEVICE_MANAGE).</li>
 *   <li>{@code GET /su-kien} — nhật ký chấm công / vào cửa từ máy, lọc ngày, trạng thái, loại người.</li>
 *   <li>{@code GET /nguoi} — người trên máy (đã / chưa ghép); {@code POST /{id}/nguoi} ghép tay rồi xử lý lại
 *       sự kiện chưa ghép của người đó; {@code DELETE /{id}/nguoi/{ma}} gỡ ghép (FACE_PERSON_MAP).</li>
 *   <li>{@code GET/POST /ho-so}, {@code DELETE /ho-so/{id}}, {@code GET /ho-so/{id}/anh}, {@code POST /{id}/day-ho-so}
 *       — V62: hồ sơ khuôn mặt (ảnh + đồng ý), đẩy xuống máy qua hàng đợi lệnh; {@code GET /dang-ky-mat},
 *       {@code DELETE /dang-ky-mat/{lenhId}} — nhật ký / huỷ lệnh gửi máy (V61).</li>
 *   <li>{@code POST /su-kien/{id}/xu-ly-lai} — xử lý lại một sự kiện; {@code boQuaCu=true} cho sự kiện vào cửa
 *       cũ mà Quản lý đã xác minh (FACE_DEVICE_MANAGE).</li>
 * </ul>
 * Xử lý lại chạy SAU khi giao dịch ghép commit, mỗi sự kiện một giao dịch dưới tài khoản máy.
 */
@RestController
@RequestMapping("/api/v1/thiet-bi-khuon-mat")
public class ThietBiKhuonMatController {

    private final ThietBiKhuonMatService service;
    private final ThietBiKhuonMatNhan nhan;
    private final HoSoKhuonMatService hoSo;

    public ThietBiKhuonMatController(ThietBiKhuonMatService service, ThietBiKhuonMatNhan nhan,
                                     HoSoKhuonMatService hoSo) {
        this.service = service;
        this.nhan = nhan;
        this.hoSo = hoSo;
    }

    @GetMapping
    public List<KhuonMatViews.ThietBi> ds(@RequestParam(required = false) Long locationId,
                                         /* "hoi-vien": chỉ máy cho hội viên vào cửa — lễ tân xem được (màn Check-in). */
                                         @RequestParam(required = false) String doiTuong) {
        return service.dsThietBi(locationId, "hoi-vien".equals(doiTuong));
    }

    @PostMapping
    public KhuonMatViews.ThietBi tao(@RequestBody KhuonMatViews.LuuThietBi in) {
        return service.taoThietBi(in);
    }

    @PatchMapping("/{id}")
    public KhuonMatViews.ThietBi sua(@PathVariable Long id, @RequestBody KhuonMatViews.LuuThietBi in) {
        return service.suaThietBi(id, in);
    }

    @GetMapping("/su-kien")
    public KhuonMatViews.TrangSuKien suKien(@RequestParam(required = false) Long locationId,
                                            @RequestParam(required = false) Long thietBiId,
                                            @RequestParam(required = false) String trangThai,
                                            @RequestParam(required = false) String loaiNguoi,
                                            @RequestParam(required = false) String tuNgay,
                                            @RequestParam(required = false) String denNgay,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(defaultValue = "0") int trang,
                                            @RequestParam(defaultValue = "50") int kichThuoc) {
        return service.suKien(locationId, thietBiId, trangThai, loaiNguoi, tuNgay, denNgay, q, trang, kichThuoc);
    }

    @GetMapping("/nguoi")
    public List<KhuonMatViews.NguoiTrenMay> nguoi(@RequestParam(required = false) Long locationId,
                                                  @RequestParam(required = false) Long thietBiId,
                                                  @RequestParam(defaultValue = "false") boolean chiChuaGhep) {
        return service.nguoiTrenMay(locationId, thietBiId, chiChuaGhep);
    }

    @GetMapping("/ung-vien")
    public List<KhuonMatViews.UngVienGhep> ungVien(@RequestParam(required = false) String q,
                                                   @RequestParam(required = false) Long locationId,
                                                   @RequestParam(required = false) String doiTuong) {
        return service.ungVien(q, locationId, doiTuong);
    }

    @PostMapping("/{id}/nguoi")
    public KhuonMatViews.KetQuaGhep ghep(@PathVariable Long id, @RequestBody KhuonMatViews.GhepNguoi in) {
        List<Long> canXuLy = service.ghep(id, in);
        Map<String, Long> kq = canXuLy.isEmpty() ? Map.of()
                : nhan.xuLyLai(service.tenantHienTai(), canXuLy, false, service.nguoiHienTai());
        return new KhuonMatViews.KetQuaGhep(service.motNguoi(id, in.maNguoiTrenMay().trim()), canXuLy.size(), kq);
    }

    @DeleteMapping("/{id}/nguoi/{ma}")
    public void boGhep(@PathVariable Long id, @PathVariable String ma) {
        service.boGhep(id, ma);
    }

    /* ── V62: hồ sơ khuôn mặt — đăng ký một lần, đẩy ra máy cửa (và frontend gửi cùng bộ ảnh cho webcam quầy) ── */

    @GetMapping("/ho-so")
    public List<KhuonMatViews.HoSoKhuonMat> dsHoSo(@RequestParam(required = false) Long locationId,
                                                   @RequestParam(required = false) String q,
                                                   @RequestParam(required = false) Long khachId,
                                                   @RequestParam(required = false) Long nhanVienId,
                                                   @RequestParam(required = false) String doiTuong) {
        return hoSo.ds(locationId, q, khachId, nhanVienId, doiTuong);
    }

    @PostMapping("/ho-so")
    public KhuonMatViews.HoSoKhuonMat luuHoSo(@RequestBody KhuonMatViews.DangKyHoSo in) {
        return hoSo.luu(in);
    }

    /** Rút đồng ý: xoá ảnh trong CRM, gửi DelPerson xuống các máy đã có người này. */
    @DeleteMapping("/ho-so/{id}")
    public KhuonMatViews.HoSoKhuonMat rutDongY(@PathVariable Long id) {
        return hoSo.rutDongY(id);
    }

    @GetMapping(value = "/ho-so/{id}/anh", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> anhHoSo(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(hoSo.anhChinh(id));
    }

    /** Máy mới / máy vừa reset: đẩy lại mọi hồ sơ đang có trên các máy khác cùng CLB (FACE_DEVICE_MANAGE). */
    @PostMapping("/{id}/day-ho-so")
    public Map<String, Integer> dayHoSo(@PathVariable Long id) {
        return Map.of("soLenh", hoSo.dayLenMay(id));
    }

    @GetMapping("/dang-ky-mat")
    public List<KhuonMatViews.LenhDangKy> dsDangKy(@RequestParam(required = false) Long locationId,
                                                   @RequestParam(required = false) Long thietBiId) {
        return service.dsDangKy(locationId, thietBiId, null);
    }

    @DeleteMapping("/dang-ky-mat/{lenhId}")
    public void huyDangKy(@PathVariable Long lenhId) {
        service.huyDangKy(lenhId);
    }

    @PostMapping("/su-kien/{id}/xu-ly-lai")
    public Map<String, Long> xuLyLai(@PathVariable Long id, @RequestParam(defaultValue = "false") boolean boQuaCu) {
        long tenantId = service.kiemXuLyLai(id);
        return nhan.xuLyLai(tenantId, List.of(id), boQuaCu, service.nguoiHienTai());
    }
}
