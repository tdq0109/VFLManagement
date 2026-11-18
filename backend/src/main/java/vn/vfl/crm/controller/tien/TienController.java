package vn.vfl.crm.controller.tien;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.dto.tien.TienViews;
import vn.vfl.crm.service.tien.BienNhanService;
import vn.vfl.crm.service.tien.CongNoService;
import vn.vfl.crm.service.tien.HoanTienService;
import vn.vfl.crm.service.tien.pdf.BienNhanPdfService;

import java.util.List;

/**
 * Nhóm Tiền đợt C — biên nhận (PAY-08), công nợ (PAY-12), yêu cầu hoàn tiền (PAY-09, PAY-19). JSON trần,
 * lỗi ProblemDetails, id dạng chuỗi — khớp {@code features/tien/api.ts} của frontend.
 *
 * <ul>
 *   <li>GET  /api/v1/payments/{id}/bien-nhan — biên nhận của khoản thu (sinh bù nếu thiếu)</li>
 *   <li>POST /api/v1/payments/{id}/bien-nhan/in — in / in lại (RECEIPT_PRINT; lần 2 trở đi là bản sao)</li>
 *   <li>GET  /api/v1/payments/{id}/bien-nhan/pdf — bản PDF A5 (không tăng số lần in)</li>
 *   <li>GET  /api/v1/cong-no/hop-dong/{contractId} — công nợ một hợp đồng</li>
 *   <li>GET  /api/v1/cong-no/khach-hang/{customerId} — các đơn còn nợ của khách</li>
 *   <li>GET  /api/v1/refund-requests?locationId&amp;trangThai&amp;orderId&amp;changeRequestId — hàng chờ hoàn</li>
 *   <li>GET  /api/v1/refund-requests/phieu-thu-goc?orderId — phiếu thu gốc + số còn hoàn được</li>
 *   <li>GET  /api/v1/refund-requests/{id}</li>
 *   <li>POST /api/v1/refund-requests — lập (REFUND_REQUEST)</li>
 *   <li>POST /api/v1/refund-requests/{id}/duyet | tu-choi | rut | chi</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1")
public class TienController {

    private final BienNhanService bienNhan;
    private final BienNhanPdfService bienNhanPdf;
    private final CongNoService congNo;
    private final HoanTienService hoan;

    public TienController(BienNhanService bienNhan, BienNhanPdfService bienNhanPdf, CongNoService congNo,
                          HoanTienService hoan) {
        this.bienNhan = bienNhan;
        this.bienNhanPdf = bienNhanPdf;
        this.congNo = congNo;
        this.hoan = hoan;
    }

    /* ── Biên nhận ── */

    @GetMapping("/payments/{id}/bien-nhan")
    public TienViews.BienNhan bienNhan(@PathVariable String id) {
        return bienNhan.xem(id);
    }

    @PostMapping("/payments/{id}/bien-nhan/in")
    public TienViews.BienNhan inBienNhan(@PathVariable String id) {
        return bienNhan.in(id);
    }

    @GetMapping("/payments/{id}/bien-nhan/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable String id) {
        TienViews.BienNhan bn = bienNhan.choPdf(id);
        byte[] tep = bienNhanPdf.in(bn);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + bn.soBienNhan() + ".pdf\"")
                .body(tep);
    }

    /* ── Công nợ ── */

    @GetMapping("/cong-no/hop-dong/{contractId}")
    public TienViews.CongNoDon congNoHopDong(@PathVariable String contractId) {
        return congNo.theoHopDong(contractId);
    }

    @GetMapping("/cong-no/khach-hang/{customerId}")
    public TienViews.CongNoKhach congNoKhach(@PathVariable String customerId) {
        return congNo.theoKhachHang(customerId);
    }

    /* ── Hoàn tiền ── */

    @GetMapping("/refund-requests")
    public Paged<TienViews.YeuCauHoan> danhSach(@RequestParam(required = false) String locationId,
                                                @RequestParam(required = false) String trangThai,
                                                @RequestParam(required = false) String orderId,
                                                @RequestParam(required = false) String changeRequestId,
                                                @RequestParam(required = false) Integer page,
                                                @RequestParam(required = false) Integer pageSize) {
        return hoan.danhSach(locationId, trangThai, orderId, changeRequestId, page, pageSize);
    }

    @GetMapping("/refund-requests/phieu-thu-goc")
    public List<TienViews.PhieuThuHoanDuoc> phieuThuGoc(@RequestParam(required = false) String orderId) {
        return hoan.phieuThuGoc(orderId);
    }

    @GetMapping("/refund-requests/{id}")
    public TienViews.YeuCauHoan xem(@PathVariable String id) {
        return hoan.xem(id);
    }

    @PostMapping("/refund-requests")
    public TienViews.YeuCauHoan lap(@RequestBody TienViews.LapYeuCauHoan body) {
        return hoan.lap(body);
    }

    @PostMapping("/refund-requests/{id}/duyet")
    public TienViews.YeuCauHoan duyet(@PathVariable String id,
                                      @RequestBody(required = false) TienViews.GhiChu body) {
        return hoan.duyet(id, body);
    }

    @PostMapping("/refund-requests/{id}/tu-choi")
    public TienViews.YeuCauHoan tuChoi(@PathVariable String id,
                                       @RequestBody(required = false) TienViews.GhiChu body) {
        return hoan.tuChoi(id, body);
    }

    @PostMapping("/refund-requests/{id}/rut")
    public TienViews.YeuCauHoan rut(@PathVariable String id) {
        return hoan.rut(id);
    }

    @PostMapping("/refund-requests/{id}/chi")
    public TienViews.YeuCauHoan chi(@PathVariable String id, @RequestBody(required = false) TienViews.ChiHoan body) {
        return hoan.chi(id, body);
    }
}
