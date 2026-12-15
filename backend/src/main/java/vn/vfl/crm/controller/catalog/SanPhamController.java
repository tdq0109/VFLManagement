package vn.vfl.crm.controller.catalog;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.sanpham.SanPhamCommands;
import vn.vfl.crm.dto.sanpham.SanPhamViews;
import vn.vfl.crm.dto.product.FreeServiceUsesViews;
import vn.vfl.crm.service.catalog.product.FreeServiceUsesProductService;
import vn.vfl.crm.service.catalog.sanpham.SanPhamCommandService;
import vn.vfl.crm.service.catalog.sanpham.SanPhamQueryService;

/**
 * API màn Sản phẩm cho frontend vfl-web — hợp đồng ở
 * {@code CRM-VFL/src/features/san-pham/api.ts}.
 *
 * Trả JSON trần (không bọc ApiResponse), lỗi dạng ProblemDetails, id là chuỗi,
 * trang đếm từ 1 — cùng quy ước với màn Khách tiềm năng.
 *
 * Bộ lọc nhiều giá trị nhận dạng danh sách ngăn bởi dấu phẩy ({@code ?loai=mbs,pt}),
 * không lặp lại tham số.
 *
 * Hệ thống chỉ bán một mức giá niêm yết: không còn endpoint giá sàn
 * ({@code PATCH /{id}/gia-san}) hay bộ lọc cảnh báo ({@code canhBao}) — bỏ từ 26/09/2026.
 *
 * {@code GET /san-pham/thong-ke} (doanh số theo sản phẩm) thuộc màn Báo cáo &
 * thống kê, chưa làm — màn Sản phẩm không gọi tới nó.
 */
@RestController
@RequestMapping("/api/v1/san-pham")
public class SanPhamController {

    private final SanPhamQueryService queries;
    private final SanPhamCommandService commands;
    private final FreeServiceUsesProductService freeServiceUses;

    public SanPhamController(SanPhamQueryService queries, SanPhamCommandService commands,
                             FreeServiceUsesProductService freeServiceUses) {
        this.queries = queries;
        this.commands = commands;
        this.freeServiceUses = freeServiceUses;
    }

    /* ───────────── Đọc ───────────── */

    @GetMapping
    public SanPhamViews.Paged<SanPhamViews.SanPham> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String loai,
            @RequestParam(required = false) String trangThai,
            @RequestParam(required = false) String loaiHinh,
            @RequestParam(required = false) String nhomPt,
            @RequestParam(required = false) String locationId,
            @RequestParam(required = false) String locationIds,
            @RequestParam(required = false) String sort,
            /* Ô chọn gói khi lập hợp đồng: chỉ gói dùng được tại CLB locationId. */
            @RequestParam(defaultValue = "false") boolean chiBanDuoc) {
        return queries.list(new SanPhamQueryService.ListParams(
                page, pageSize, search, loai, trangThai, loaiHinh, nhomPt,
                locationId, locationIds, sort, chiBanDuoc));
    }

    /**
     * Đếm trên TOÀN danh mục, không phải trang đang xem.
     *
     * {@code soNgay} frontend vẫn gửi kèm (dùng chung tham số với màn Báo cáo)
     * nhưng tổng quan không trình bày doanh số nên bỏ qua.
     */
    @GetMapping("/tong-quan")
    public SanPhamViews.TongQuanSanPham tongQuan(
            @RequestParam(required = false) String locationId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer soNgay) {
        return queries.tongQuan(locationId, search);
    }

    @GetMapping("/{id}")
    public SanPhamViews.SanPham detail(@PathVariable String id) {
        return queries.detail(id);
    }

    /** PRD-02: lịch sử phiên bản giá (Nháp / Đang hiệu lực / Hết hiệu lực). */
    @GetMapping("/{id}/phien-ban")
    public java.util.List<SanPhamViews.PhienBan> phienBan(@PathVariable String id) {
        return queries.lichSuPhienBan(id);
    }

    /** Bỏ phiên bản Nháp đã lên lịch. 409 VERSION_NOT_DRAFT nếu không phải bản Nháp. */
    @DeleteMapping("/{id}/phien-ban/{versionId}")
    public SanPhamViews.SanPham xoaPhienBanNhap(@PathVariable String id, @PathVariable String versionId) {
        return commands.xoaPhienBanNhap(id, versionId);
    }

    /* ───────────── Ghi ───────────── */

    @PostMapping
    public SanPhamViews.SanPham create(@RequestBody SanPhamCommands.SanPhamInput input) {
        return commands.create(input);
    }

    @PutMapping("/{id}")
    public SanPhamViews.SanPham update(@PathVariable String id,
                                       @RequestBody SanPhamCommands.SanPhamInput input) {
        return commands.update(id, input);
    }

    /** Free transfer / upgrade / freeze uses of a membership or PT product; empty = company setting. */
    @GetMapping("/{id}/free-service-uses")
    public FreeServiceUsesViews.View freeServiceUses(@PathVariable String id) {
        return freeServiceUses.get(id);
    }

    @PutMapping("/{id}/free-service-uses")
    public FreeServiceUsesViews.View setFreeServiceUses(@PathVariable String id,
                                                        @RequestBody FreeServiceUsesViews.Input input) {
        return freeServiceUses.set(id, input);
    }

    /** S-15: set the activation threshold (minimum amount or percentage) of many products at once. */
    @PutMapping("/activation-threshold")
    public SanPhamViews.ActivationThresholdResult setActivationThreshold(
            @RequestBody SanPhamCommands.ActivationThresholdInput input) {
        return commands.setActivationThreshold(input);
    }

    /**
     * Bổ sung hạn dùng (tháng) cho phiên bản giá CHƯA khai thời hạn của một gói đang vướng DURATION_DEFINED
     * (thẻ "Gói chưa kích hoạt được" ở màn Hội viên). Xem SanPhamCommandService.boSungThoiHanChoGoi.
     */
    @PostMapping("/bo-sung-thoi-han")
    public SanPhamViews.KetQuaBoSungThoiHan boSungThoiHan(@RequestBody SanPhamCommands.BoSungThoiHan input) {
        return commands.boSungThoiHanChoGoi(input);
    }

    @PatchMapping("/{id}/trang-thai")
    public SanPhamViews.SanPham doiTrangThai(@PathVariable String id,
                                             @RequestBody SanPhamCommands.DoiTrangThai input) {
        return commands.doiTrangThai(id, input);
    }
}
