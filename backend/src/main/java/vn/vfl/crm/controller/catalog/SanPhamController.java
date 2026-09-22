package vn.vfl.crm.controller.catalog;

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
 * {@code GET /san-pham/thong-ke} (doanh số theo sản phẩm) thuộc màn Báo cáo &
 * thống kê, chưa làm — màn Sản phẩm không gọi tới nó.
 */
@RestController
@RequestMapping("/api/v1/san-pham")
public class SanPhamController {

    private final SanPhamQueryService queries;
    private final SanPhamCommandService commands;

    public SanPhamController(SanPhamQueryService queries, SanPhamCommandService commands) {
        this.queries = queries;
        this.commands = commands;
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
            @RequestParam(required = false) String canhBao,
            @RequestParam(required = false) String sort) {
        return queries.list(new SanPhamQueryService.ListParams(
                page, pageSize, search, loai, trangThai, loaiHinh, nhomPt,
                locationId, locationIds, canhBao, sort));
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

    /** Chỉ Giám đốc trở lên — frontend đã ẩn ô nhập, nhưng luật nằm ở service. */
    @PatchMapping("/{id}/gia-san")
    public SanPhamViews.SanPham datGiaSan(@PathVariable String id,
                                          @RequestBody SanPhamCommands.DatGiaSan input) {
        return commands.datGiaSan(id, input);
    }

    @PatchMapping("/{id}/trang-thai")
    public SanPhamViews.SanPham doiTrangThai(@PathVariable String id,
                                             @RequestBody SanPhamCommands.DoiTrangThai input) {
        return commands.doiTrangThai(id, input);
    }
}
