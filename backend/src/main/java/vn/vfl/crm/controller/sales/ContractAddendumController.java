package vn.vfl.crm.controller.sales;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.service.sales.contract.phuluc.ContractAddendumService;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Phụ lục hợp đồng (gia hạn / chuyển nhượng). Phụ lục ra đời khi GỬI yêu cầu thay đổi gói và
 * đi theo quyết định trên yêu cầu; ở đây chỉ có đọc, ký và tải PDF.
 */
@RestController
@RequestMapping("/api/v1/contract-addenda")
@RequiredArgsConstructor
public class ContractAddendumController {

    private final ContractAddendumService service;

    public record KyPhuLuc(String chuKy) {
    }

    /** GET ?contractId= (màn hợp đồng) hoặc ?changeRequestId= (màn hội viên). */
    @GetMapping
    public List<ContractAddendumService.PhuLuc> list(@RequestParam(required = false) Long contractId,
                                                     @RequestParam(required = false) Long changeRequestId) {
        if (contractId != null) return service.cuaHopDong(contractId);
        if (changeRequestId != null) return service.cuaYeuCau(changeRequestId).map(List::of).orElse(List.of());
        throw new FieldValidationException("contractId", "Truyền contractId hoặc changeRequestId.");
    }

    /** POST /{id}/sign — ký phụ lục đã duyệt. {@code chuKy} = ảnh PNG base64; bỏ trống = ký giấy. */
    @PostMapping("/{id}/sign")
    public ContractAddendumService.PhuLuc sign(@PathVariable Long id, @RequestBody(required = false) KyPhuLuc body) {
        return service.ky(id, body == null ? null : body.chuKy());
    }

    /** GET /{id}/document — PDF: bản đã ký (tạo + lưu ở lần đầu) hoặc bản xem trước khi chưa ký. */
    @GetMapping("/{id}/document")
    public ResponseEntity<byte[]> document(@PathVariable Long id) {
        var tep = service.taiPdf(id);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(tep.tenTep(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-SHA256", tep.sha256())
                .cacheControl(CacheControl.noStore())
                .body(tep.noiDung());
    }
}
