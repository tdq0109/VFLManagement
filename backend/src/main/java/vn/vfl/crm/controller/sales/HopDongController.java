package vn.vfl.crm.controller.sales;

import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.service.sales.contract.HopDongCommandService;
import vn.vfl.crm.service.sales.contract.HopDongCommandService.ChuyenTrangThai;
import vn.vfl.crm.service.sales.contract.HopDongCommandService.ThuTien;
import vn.vfl.crm.service.sales.contract.HopDongQueryService;
import vn.vfl.crm.service.sales.contract.pdf.HopDongPdfService;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;

/**
 * Màn Hợp đồng: danh sách, chi tiết, chuyển bước và ghi phiếu thu.
 *
 * <h2>Vì sao là {@code /contracts} chứ không phải {@code /orders}</h2>
 *
 * Frontend gọi ba endpoint {@code PUT /orders/{id}}, {@code POST /orders/{id}/transition},
 * {@code POST /orders/{id}/thanh-toan} — cả ba <strong>chưa từng tồn tại</strong>, nên sửa
 * báo giá, chuyển bước và ghi phiếu thu đều nhận 404/405 từ ngày màn được dựng.
 *
 * <p>Chúng được viết ở đây, dưới {@code /api/v1/contracts}, vì đó là root mà TK03 của
 * {@code docs/hop-dong-hoi-vien} quy định và là nơi tiến trình hợp đồng thực sự sống.
 * {@code /api/v1/orders} vẫn là API đơn hàng cấp thấp — một hợp đồng CÓ một đơn hàng, nó
 * không LÀ một đơn hàng.
 *
 * <p>Phản hồi trả DTO đúng hình dạng frontend (cùng quy ước {@code SanPhamViews},
 * {@code LeadViews}), nên không có tầng map ở giữa để hai contract trôi khỏi nhau.
 */
@RestController
@RequestMapping("/api/v1/contracts")
@RequiredArgsConstructor
public class HopDongController {

    private final HopDongQueryService queryService;
    private final HopDongCommandService commandService;
    private final HopDongPdfService pdfService;

    /** GET /api/v1/contracts — danh sách trong tầm với, lọc theo trạng thái và CLB. */
    @GetMapping
    public HopDongViews.Paged<HopDongViews.HopDong> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String trangThai,
            @RequestParam(required = false) String locationId,
            /* `status` là tên tham số mà hợp đồng giao diện đợt C công bố (cho-kich-hoat |
               da-kich-hoat | dang-hieu-luc | da-cham-dut…); `trangThai` là tên FE đang gửi. Nhận
               cả hai, `trangThai` thắng khi có cả hai. */
            @RequestParam(required = false) String status,
            /* Bộ lọc 04/11/2026 — xem HopDongQueryService.BoLoc. */
            @RequestParam(required = false) String theo,
            @RequestParam(required = false) String tuNgay,
            @RequestParam(required = false) String denNgay,
            @RequestParam(required = false) String tuGio,
            @RequestParam(required = false) String denGio,
            @RequestParam(required = false) String loaiGoi,
            @RequestParam(required = false) String saleId,
            @RequestParam(required = false) String thanhToan) {
        String loc = trangThai != null && !trangThai.isBlank() ? trangThai : status;
        return queryService.list(page, pageSize, search, loc, locationId,
                new HopDongQueryService.BoLoc(theo, tuNgay, denNgay, tuGio, denGio, loaiGoi, saleId, thanhToan));
    }

    /**
     * POST /api/v1/contracts — tạo hợp đồng.
     *
     * <p>Nhận hình dạng {@code CreateOrderRequest} (đơn + dòng + nguồn giảm) và trả về hợp
     * đồng đã dựng. Tạo cả {@code orders} lẫn {@code contracts} trong một transaction: một
     * đơn hàng không có chứng từ đi kèm là dữ liệu mồ côi, và hợp đồng đó sẽ không xuất hiện
     * ở danh sách.
     */
    @PostMapping
    public HopDongViews.HopDong create(
            @jakarta.validation.Valid @RequestBody vn.vfl.crm.dto.sales.CreateOrderRequest body,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey) {
        return commandService.tao(body, idempotencyKey);
    }

    /**
     * GET /api/v1/contracts/lead-dang-mo — lead chưa đóng của khách để màn Hợp đồng cảnh báo trước khi
     * lưu. 204 khi khách không có lead nào đang mở.
     */
    @GetMapping("/lead-dang-mo")
    public ResponseEntity<HopDongViews.LeadDangMo> leadDangMo(@RequestParam Long customerId,
                                                              @RequestParam(required = false) Long locationId) {
        var lead = queryService.leadDangMo(customerId, locationId);
        return lead == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(lead);
    }

    /** GET /api/v1/contracts/suggested-seller — seller pre-filled for a customer's new contract (15/12/2026). */
    @GetMapping("/suggested-seller")
    public vn.vfl.crm.service.sales.contract.SaleBanHopDong.SuggestedSeller suggestedSeller(
            @RequestParam Long customerId, @RequestParam(required = false) Long locationId) {
        return queryService.suggestedSeller(customerId, locationId);
    }

    /** GET /api/v1/contracts/{id} — chi tiết kèm {@code allowedActions}. */
    @GetMapping("/{id}")
    public HopDongViews.HopDong detail(@PathVariable Long id) {
        return queryService.detail(id);
    }

    /**
     * PUT /api/v1/contracts/{id} — sửa báo giá (hợp đồng {@code draft}).
     *
     * <p>Cùng hình dạng {@code CreateOrderRequest} với lệnh tạo; thay toàn bộ dòng và tính lại
     * tiền. Lỗi: 403 thiếu quyền lập hợp đồng tại CLB bán, 409 {@code INVALID_TRANSITION} khi đã
     * chốt bán / {@code BLOCK_WHILE_OPEN} khi đã có phiếu thu / {@code QUOTE_CHANGED}.
     */
    @PutMapping("/{id}")
    public HopDongViews.HopDong update(
            @PathVariable Long id,
            @jakarta.validation.Valid @RequestBody vn.vfl.crm.dto.sales.CreateOrderRequest body) {
        return commandService.capNhat(id, body);
    }

    /**
     * PUT /api/v1/contracts/{id}/nguoi-ban — gán / đổi người bán (nhân viên tư vấn, tối đa 2) ở mọi bước
     * còn hiệu lực. 31/10: người lập (admin, lễ tân) không phải người bán; doanh số tính theo người gán ở đây.
     */
    @PutMapping("/{id}/nguoi-ban")
    public HopDongViews.HopDong ganNguoiBan(@PathVariable Long id,
                                            @RequestBody HopDongCommandService.GanNguoiBan body) {
        return commandService.ganNguoiBan(id, body);
    }

    /**
     * POST /api/v1/contracts/{id}/transition — một cửa cho mọi bước của tiến trình.
     *
     * <p>Quyền kiểm theo TỪNG lệnh tại CLB bán, không phải một quyền cho cả màn: chốt bán,
     * phát hành, ký và hoàn tất có bốn hậu quả khác nhau.
     *
     * <p>Lỗi: 403 thiếu quyền, 409 {@code INVALID_TRANSITION} / {@code PAYMENT_INSUFFICIENT} /
     * {@code BLOCK_WHILE_OPEN}, 422 thiếu lý do huỷ hoặc trạng thái đích không ánh xạ được.
     */
    @PostMapping("/{id}/transition")
    public HopDongViews.HopDong transition(
            @PathVariable Long id,
            @RequestBody ChuyenTrangThai body,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey) {
        return commandService.chuyenTrangThai(id, body, idempotencyKey);
    }

    /**
     * POST /api/v1/contracts/{id}/thanh-toan — ghi một phiếu thu.
     *
     * <p>Phiếu ra đời ở {@code pending}: người ghi phiếu không mặc nhiên khẳng định được tiền
     * đã về. Xác minh là {@code PAYMENT_CONFIRM}, qua {@code /confirm-payment}.
     */
    @PostMapping("/{id}/thanh-toan")
    public HopDongViews.HopDong thanhToan(
            @PathVariable Long id,
            @RequestBody ThuTien body,
            @RequestHeader(value = "Idempotency-Key", required = false)
            @Size(max = 150) String idempotencyKey) {
        return commandService.thuTien(id, body, idempotencyKey);
    }

    /**
     * PUT /api/v1/contracts/{id}/lich-tra-gop — 03/11: lưu lịch kỳ góp (thay toàn bộ; rỗng = bỏ lịch). Tổng
     * các kỳ = tổng hợp đồng, hạn trả tăng dần. Quyền chốt bán tại CLB bán.
     */
    @PutMapping("/{id}/lich-tra-gop")
    public HopDongViews.HopDong luuLichTraGop(@PathVariable Long id,
                                              @RequestBody HopDongViews.LuuLichTraGop body) {
        return commandService.luuLichTraGop(id, body);
    }

    /**
     * GET /api/v1/contracts/{id}/document — bản PDF đã lưu.
     *
     * <p>{@code loai}: {@code phat-hanh} (in lúc phát hành) | {@code da-ky} (in lúc ký); bỏ
     * trống = bản mới nhất. 404 khi chưa có bản đó hoặc ngoài phạm vi xem. Header
     * {@code X-Content-SHA256} là mã băm của đúng tệp trả về — người nhận đối chiếu được với
     * {@code content_hash} mà không phải tin vào máy chủ.
     */
    @GetMapping("/{id}/document")
    public ResponseEntity<byte[]> document(@PathVariable Long id,
                                           @RequestParam(required = false) String loai) {
        return pdf(pdfService.taiVe(id, loai));
    }

    /**
     * GET /api/v1/contracts/{id}/document/preview — in thử từ dữ liệu hiện tại, chữ chìm
     * "BẢN XEM TRƯỚC". Không lưu, không đổi hợp đồng.
     */
    @GetMapping("/{id}/document/preview")
    public ResponseEntity<byte[]> preview(@PathVariable Long id) {
        return pdf(pdfService.xemTruoc(id));
    }

    /**
     * POST /api/v1/contracts/{id}/document — tạo và LƯU các bản PDF còn thiếu, gọi khi người
     * dùng bấm "Xem hợp đồng" mà chưa có tệp (hợp đồng ký một bước không qua issue/sign). Bản đã
     * có giữ nguyên; gọi lại không sinh thêm. Trả về hợp đồng với {@code taiLieu} mới — màn mở
     * tệp bằng {@code GET .../document}.
     */
    @PostMapping("/{id}/document")
    public HopDongViews.HopDong taoTaiLieu(@PathVariable Long id) {
        return commandService.taoTaiLieu(id);
    }

    /**
     * POST /api/v1/contracts/{id}/document/phat-hanh-lai — company admin only: re-print the stored
     * PDFs with the customer's current details and overwrite them (contracts issued with an
     * incomplete customer profile).
     */
    @PostMapping("/{id}/document/phat-hanh-lai")
    public HopDongViews.HopDong phatHanhLai(@PathVariable Long id) {
        return commandService.phatHanhLai(id);
    }

    /** Thân của {@code POST /{id}/kiem-cham-dut}. */
    public record KiemChamDut(String lyDo) {
    }

    /**
     * POST /api/v1/contracts/{id}/kiem-cham-dut — đối soát: nếu MỌI gói của hợp đồng đã huỷ thì
     * chuyển hợp đồng sang "Đã chấm dứt" (CRM-12). Idempotent: đã chấm dứt / còn gói chưa huỷ thì
     * không đổi gì.
     *
     * <p>Đường chính là luồng áp dụng huỷ gói (c_goi gọi {@code HopDongChamDutService} trong cùng
     * transaction). Endpoint này để gỡ hợp đồng kẹt khi gói bị huỷ bằng đường khác (dữ liệu cũ,
     * sửa tay) — và là đường kiểm thử của móc chấm dứt. Quyền: {@code PACKAGE_CHANGE_APPLY} tại
     * CLB bán (người áp dụng huỷ gói).
     */
    @PostMapping("/{id}/kiem-cham-dut")
    public HopDongViews.HopDong kiemChamDut(@PathVariable Long id,
                                            @RequestBody(required = false) KiemChamDut body) {
        return commandService.kiemChamDut(id, body == null ? null : body.lyDo());
    }

    private static ResponseEntity<byte[]> pdf(HopDongPdfService.TepTaiVe tep) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(tep.tenTep(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-SHA256", tep.sha256())
                // Hợp đồng mang dữ liệu cá nhân: không để proxy hay trình duyệt giữ bản sao.
                .cacheControl(CacheControl.noStore())
                .body(tep.noiDung());
    }
}
