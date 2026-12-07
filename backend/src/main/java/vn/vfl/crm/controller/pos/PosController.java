package vn.vfl.crm.controller.pos;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.pos.PosViews;
import vn.vfl.crm.service.pos.CaThuNganService;
import vn.vfl.crm.service.pos.HuyPhieuThuService;

import java.util.List;

/**
 * Bán vé ngày tại quầy + ca thu ngân + Giám sát ca (SRS PAY-15, PAY-13). JSON trần, lỗi
 * ProblemDetails, id dạng chuỗi — khớp {@code features/ban-hang-quay/api.ts} của frontend.
 *
 * <ul>
 *   <li>GET  /api/v1/pos/active-session?locationId — ca đang mở của két chính tại CLB (null nếu chưa mở)</li>
 *   <li>GET  /api/v1/pos/items?locationId — hàng bán tại quầy</li>
 *   <li>POST /api/v1/pos/sessions — mở ca</li>
 *   <li>POST /api/v1/pos/sessions/{id}/close — đóng ca (lệch két bắt buộc ghi chú)</li>
 *   <li>POST /api/v1/pos/sessions/{id}/handover — chuyển ca (đóng + mở ca mới cho người bấm)</li>
 *   <li>POST /api/v1/pos/sessions/{id}/transactions — bán tại quầy</li>
 *   <li>PATCH /api/v1/pos/sessions/{id}/transactions/{gdId}/void — GỬI YÊU CẦU huỷ (chờ duyệt)</li>
 *   <li>GET  /api/v1/pos/sessions — Giám sát ca (lọc ngày / CLB / thu ngân / trạng thái)</li>
 *   <li>GET  /api/v1/pos/sessions/{id} — một ca kèm giao dịch</li>
 *   <li>GET  /api/v1/pos/workday?date&locationId — một ngày làm việc + trạng thái chốt</li>
 *   <li>POST /api/v1/pos/close-day — chốt ngày</li>
 *   <li>GET  /api/v1/pos/void-requests?locationId&status — yêu cầu huỷ phiếu</li>
 *   <li>POST /api/v1/pos/void-requests/{id}/approve | reject | withdraw</li>
 *   <li>POST /api/v1/payments/{id}/void-request — yêu cầu huỷ một phiếu thu bất kỳ (màn Hợp đồng)</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1")
public class PosController {

    private final CaThuNganService ca;
    private final HuyPhieuThuService huy;

    public PosController(CaThuNganService ca, HuyPhieuThuService huy) {
        this.ca = ca;
        this.huy = huy;
    }

    /**
     * Trả JSON {@code null} (200) khi chưa có ca — frontend đọc null là "chưa mở ca". Viết chữ
     * {@code null} tường minh: {@code ResponseEntity.ok(null)} cho thân RỖNG, và client đọc thân
     * rỗng thành undefined.
     */
    @GetMapping("/pos/active-session")
    public ResponseEntity<?> caDangMo(@RequestParam(required = false) String locationId) {
        PosViews.CaThuNgan dangMo = ca.caDangMo(locationId);
        if (dangMo == null) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("null");
        }
        return ResponseEntity.ok(dangMo);
    }

    @GetMapping("/pos/items")
    public List<PosViews.HangQuay> hang(@RequestParam(required = false) String locationId) {
        return ca.hangQuay(locationId);
    }

    @PostMapping("/pos/sessions")
    public PosViews.CaThuNgan moCa(@RequestBody PosViews.MoCa body) {
        return ca.moCa(body);
    }

    @PostMapping("/pos/sessions/{id}/close")
    public PosViews.CaThuNgan dongCa(@PathVariable String id, @RequestBody PosViews.DongCa body) {
        return ca.dongCa(id, body);
    }

    /** PAY-15: người thứ hai đối soát ca đã chốt (khác người thu). */
    @PostMapping("/pos/sessions/{id}/reconcile")
    public PosViews.CaThuNgan doiSoatCa(@PathVariable String id,
                                        @RequestBody(required = false) PosViews.DoiSoatCa body) {
        return ca.doiSoatCa(id, body);
    }

    @PostMapping("/pos/sessions/{id}/handover")
    public PosViews.KetQuaChuyenCa chuyenCa(@PathVariable String id, @RequestBody PosViews.DongCa body) {
        return ca.chuyenCa(id, body);
    }

    @PostMapping("/pos/sessions/{id}/transactions")
    public PosViews.GiaoDich banHang(@PathVariable String id, @RequestBody PosViews.BanHang body) {
        return ca.banHang(id, body);
    }

    @PatchMapping("/pos/sessions/{id}/transactions/{gdId}/void")
    public PosViews.YeuCauHuy yeuCauHuyGiaoDich(@PathVariable String id, @PathVariable String gdId,
                                                @RequestBody PosViews.LyDo body) {
        return huy.yeuCau(gdId, id, body);
    }

    @GetMapping("/pos/sessions")
    public List<PosViews.CaThuNgan> danhSachCa(@RequestParam(required = false) String fromDate,
                                               @RequestParam(required = false) String toDate,
                                               @RequestParam(required = false) String locationId,
                                               @RequestParam(required = false) String cashierId,
                                               @RequestParam(required = false) String status) {
        return ca.danhSachCa(fromDate, toDate, locationId, cashierId, status);
    }

    @GetMapping("/pos/sessions/{id}")
    public PosViews.CaThuNgan chiTietCa(@PathVariable String id) {
        return ca.chiTietCa(id);
    }

    @GetMapping("/pos/workday")
    public PosViews.NgayLamViecQuay ngayLamViec(@RequestParam(required = false) String date,
                                                @RequestParam(required = false) String locationId) {
        return ca.ngayLamViec(date, locationId);
    }

    @PostMapping("/pos/close-day")
    public PosViews.ChotNgay chotNgay(@RequestBody PosViews.ChotNgayInput body) {
        return ca.chotNgay(body);
    }

    /** V73: confirm a day closing saved by the system. */
    @PostMapping("/pos/day-closings/{id}/review")
    public PosViews.ChotNgay reviewDayClosing(@PathVariable String id,
                                              @RequestBody(required = false) PosViews.ReviewDayClosing body) {
        return ca.reviewDayClosing(id, body);
    }

    /** V73: monthly cash summary saved by the system; JSON null until it is saved. */
    @GetMapping("/pos/month-summary")
    public ResponseEntity<?> monthSummary(@RequestParam(required = false) String locationId,
                                          @RequestParam(required = false) String month) {
        PosViews.MonthSummary summary = ca.monthSummary(locationId, month);
        if (summary == null) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body("null");
        }
        return ResponseEntity.ok(summary);
    }

    @GetMapping("/pos/void-requests")
    public List<PosViews.YeuCauHuy> yeuCauHuy(@RequestParam(required = false) String locationId,
                                             @RequestParam(required = false) String status) {
        return huy.danhSach(locationId, status);
    }

    @PostMapping("/pos/void-requests/{id}/approve")
    public PosViews.YeuCauHuy duyet(@PathVariable String id, @RequestBody(required = false) PosViews.GhiChu body) {
        return huy.duyet(id, body);
    }

    @PostMapping("/pos/void-requests/{id}/reject")
    public PosViews.YeuCauHuy tuChoi(@PathVariable String id, @RequestBody PosViews.GhiChu body) {
        return huy.tuChoi(id, body);
    }

    @PostMapping("/pos/void-requests/{id}/withdraw")
    public PosViews.YeuCauHuy rut(@PathVariable String id) {
        return huy.rut(id);
    }

    @PostMapping("/payments/{id}/void-request")
    public PosViews.YeuCauHuy yeuCauHuyPhieu(@PathVariable String id, @RequestBody PosViews.LyDo body) {
        return huy.yeuCau(id, null, body);
    }
}
