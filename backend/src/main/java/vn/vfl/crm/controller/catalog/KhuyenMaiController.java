package vn.vfl.crm.controller.catalog;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.sanpham.SanPhamCommands;
import vn.vfl.crm.dto.sanpham.SanPhamViews;
import vn.vfl.crm.service.catalog.sanpham.SanPhamCommandService;
import vn.vfl.crm.service.catalog.sanpham.SanPhamQueryService;

import java.util.List;

/**
 * Khuyến mãi — tab thứ hai của màn Sản phẩm. Đường dẫn riêng {@code /khuyen-mai}
 * theo đúng {@code CRM-VFL/src/features/san-pham/api.ts}.
 *
 * Danh sách trả mảng trần (không phân trang): số chương trình đang chạy của một
 * chuỗi CLB đếm bằng chục, và màn cần đủ để hiện khuyến mãi áp cho từng dòng
 * bảng giá.
 */
@RestController
@RequestMapping("/api/v1/khuyen-mai")
public class KhuyenMaiController {

    private final SanPhamQueryService queries;
    private final SanPhamCommandService commands;

    public KhuyenMaiController(SanPhamQueryService queries, SanPhamCommandService commands) {
        this.queries = queries;
        this.commands = commands;
    }

    @GetMapping
    public List<SanPhamViews.KhuyenMai> list() {
        return queries.khuyenMai();
    }

    @PostMapping
    public SanPhamViews.KhuyenMai create(@RequestBody SanPhamCommands.KhuyenMaiInput input) {
        return commands.taoKhuyenMai(input);
    }

    @PutMapping("/{id}")
    public SanPhamViews.KhuyenMai update(@PathVariable String id,
                                         @RequestBody SanPhamCommands.KhuyenMaiInput input) {
        return commands.suaKhuyenMai(id, input);
    }

    @PatchMapping("/{id}/kich-hoat")
    public SanPhamViews.KhuyenMai doiKichHoat(@PathVariable String id,
                                              @RequestBody SanPhamCommands.DoiKichHoat input) {
        return commands.doiKichHoat(id, input);
    }
}
