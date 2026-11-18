package vn.vfl.crm.controller.tien;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.tien.PhieuThuViews;
import vn.vfl.crm.service.tien.AnhBillPhieuThu;
import vn.vfl.crm.service.tien.DoiSoatThangService;
import vn.vfl.crm.service.tien.PhieuThuService;
import vn.vfl.crm.service.tien.pdf.PhieuThuPdfService;

import java.util.List;

/**
 * Phiếu thu (PAY-22) và đối soát tháng (PAY-23) — SRS v2.2, sau demo 24/10/2026. JSON trần, lỗi
 * ProblemDetails, id dạng chuỗi — khớp {@code features/phieu-thu/api.ts} của frontend.
 *
 * <ul>
 *   <li>GET   /api/v1/phieu-thu?locationId&amp;tuNgay&amp;denNgay&amp;phuongThuc&amp;trangThai&amp;q — danh sách</li>
 *   <li>GET   /api/v1/phieu-thu/hop-dong-con-no?locationId&amp;q — hợp đồng còn phải thu (lập phiếu nhiều HĐ)</li>
 *   <li>GET   /api/v1/phieu-thu/{id}</li>
 *   <li>POST  /api/v1/phieu-thu — lập phiếu cho một / nhiều hợp đồng (Idempotency-Key)</li>
 *   <li>PATCH /api/v1/phieu-thu/{id} — sửa người nộp / mã giao dịch / ghi chú</li>
 *   <li>POST  /api/v1/phieu-thu/{id}/huy — yêu cầu huỷ (có duyệt, PAY-13)</li>
 *   <li>POST  /api/v1/phieu-thu/{id}/in — in / in lại (lần 2 trở đi là bản sao, báo Quản lý CLB)</li>
 *   <li>GET   /api/v1/phieu-thu/{id}/pdf — bản PDF A5 theo mẫu Biên nhận</li>
 *   <li>GET   /api/v1/phieu-thu/so-bien-nhan?locationId&amp;so — số kế tiếp / kiểm mẫu + trùng số biên nhận</li>
 *   <li>GET   /api/v1/phieu-thu/{id}/anh-bill — ảnh bill đính kèm (404 khi chưa có)</li>
 *   <li>PUT   /api/v1/phieu-thu/{id}/anh-bill — đính kèm / thay ảnh bill (data URL)</li>
 *   <li>GET   /api/v1/doi-soat-thang?locationId&amp;ky — bảng đối soát tháng</li>
 *   <li>POST  /api/v1/doi-soat-thang/danh-dau?locationId — đánh dấu Khớp / Lệch / bỏ</li>
 *   <li>POST  /api/v1/doi-soat-thang/chot — chốt tháng</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1")
public class PhieuThuController {

    private final PhieuThuService service;
    private final PhieuThuPdfService pdf;
    private final DoiSoatThangService doiSoat;

    public PhieuThuController(PhieuThuService service, PhieuThuPdfService pdf, DoiSoatThangService doiSoat) {
        this.service = service;
        this.pdf = pdf;
        this.doiSoat = doiSoat;
    }

    @GetMapping("/phieu-thu")
    public PhieuThuViews.DanhSach danhSach(@RequestParam(required = false) String locationId,
                                                 @RequestParam(required = false) String tuNgay,
                                                 @RequestParam(required = false) String denNgay,
                                                 @RequestParam(required = false) String phuongThuc,
                                                 @RequestParam(required = false) String trangThai,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(required = false) String tuGio,
                                                 @RequestParam(required = false) String denGio,
                                                 @RequestParam(required = false) String loaiThanhToan,
                                                 @RequestParam(required = false) String nguoiThuId,
                                                 @RequestParam(required = false) Long soTienTu,
                                                 @RequestParam(required = false) Long soTienDen,
                                                 @RequestParam(required = false) Integer page,
                                                 @RequestParam(required = false) Integer pageSize) {
        return service.danhSach(locationId, tuNgay, denNgay, phuongThuc, trangThai, q,
                new PhieuThuService.BoLocThem(tuGio, denGio, loaiThanhToan, nguoiThuId, soTienTu, soTienDen), page, pageSize);
    }

    @GetMapping("/phieu-thu/hop-dong-con-no")
    public List<PhieuThuViews.HopDongConNo> hopDongConNo(@RequestParam String locationId,
                                                         @RequestParam(required = false) String q) {
        return service.hopDongConNo(locationId, q);
    }

    @GetMapping("/phieu-thu/so-bien-nhan")
    public PhieuThuViews.SoBienNhan soBienNhan(@RequestParam String locationId,
                                               @RequestParam(required = false) String so) {
        return service.soBienNhan(locationId, so);
    }

    @GetMapping("/phieu-thu/{id}/anh-bill")
    public ResponseEntity<byte[]> anhBill(@PathVariable String id) {
        AnhBillPhieuThu.Anh a = service.anhBill(id);
        if (a == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(a.loai()))
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .body(a.duLieu());
    }

    @PutMapping("/phieu-thu/{id}/anh-bill")
    public PhieuThuViews.PhieuThu dinhKemAnh(@PathVariable String id, @RequestBody PhieuThuViews.DinhKemAnh body) {
        return service.dinhKemAnh(id, body);
    }

    @GetMapping("/phieu-thu/{id}")
    public PhieuThuViews.PhieuThu xem(@PathVariable String id) {
        return service.xem(id);
    }

    @PostMapping("/phieu-thu")
    public PhieuThuViews.PhieuThu lap(@RequestBody PhieuThuViews.LapPhieu body,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String khoa) {
        return service.lap(body, khoa);
    }

    @PatchMapping("/phieu-thu/{id}")
    public PhieuThuViews.PhieuThu sua(@PathVariable String id, @RequestBody PhieuThuViews.SuaPhieu body) {
        return service.sua(id, body);
    }

    @PostMapping("/phieu-thu/{id}/huy")
    public PhieuThuViews.PhieuThu huy(@PathVariable String id, @RequestBody PhieuThuViews.LyDo body) {
        return service.yeuCauHuy(id, body);
    }

    @PostMapping("/phieu-thu/{id}/in")
    public PhieuThuViews.PhieuThu in(@PathVariable String id) {
        return service.in(id);
    }

    @GetMapping("/phieu-thu/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String id) {
        PhieuThuViews.PhieuThu ph = service.choPdf(id);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + ph.soPhieu() + ".pdf\"")
                .body(pdf.in(ph));
    }

    @GetMapping("/doi-soat-thang")
    public PhieuThuViews.BangThang bang(@RequestParam String locationId, @RequestParam(required = false) String ky) {
        return doiSoat.bang(locationId, ky);
    }

    @PostMapping("/doi-soat-thang/danh-dau")
    public PhieuThuViews.BangThang danhDau(@RequestParam String locationId, @RequestBody PhieuThuViews.DanhDau body) {
        return doiSoat.danhDau(locationId, body);
    }

    @PostMapping("/doi-soat-thang/chot")
    public PhieuThuViews.BangThang chot(@RequestBody PhieuThuViews.ChotThang body) {
        return doiSoat.chot(body);
    }
}
