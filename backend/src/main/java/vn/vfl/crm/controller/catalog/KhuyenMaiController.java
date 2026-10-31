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
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sanpham.SanPhamCommands;
import vn.vfl.crm.dto.sanpham.SanPhamViews;
import vn.vfl.crm.service.catalog.sanpham.SanPhamCommandService;
import vn.vfl.crm.service.catalog.sanpham.SanPhamQueryService;
import vn.vfl.crm.service.sales.pricing.ContractPricing;
import vn.vfl.crm.service.sales.pricing.PromotionEligibilityService;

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

    /* Field injection để không đổi constructor đang dùng. */
    @org.springframework.beans.factory.annotation.Autowired
    private PromotionEligibilityService eligibility;

    public KhuyenMaiController(SanPhamQueryService queries, SanPhamCommandService commands) {
        this.queries = queries;
        this.commands = commands;
    }

    @GetMapping
    public List<SanPhamViews.KhuyenMai> list() {
        return queries.khuyenMai();
    }

    /**
     * 31/10 — id các chương trình áp được cho hợp đồng đang soạn: CLB bán, loại hợp đồng
     * ({@code new | renew | extension}), sản phẩm đã chọn. Màn lập hợp đồng chỉ hiện các chương trình này.
     */
    @GetMapping("/ap-dung")
    // Cùng quyền đọc với danh sách khuyến mãi mà màn lập hợp đồng đang tải (SanPhamQueryService.READ).
    @org.springframework.security.access.prepost.PreAuthorize(
            "hasAnyRole('ADMIN','DIRECTOR','MANAGER') or hasAuthority('PRODUCT_VIEW')")
    public List<String> apDung(@RequestParam(required = false) String locationId,
                               @RequestParam(required = false) String loaiHopDong,
                               @RequestParam(required = false) List<String> sanPhamIds) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long branchId = soHoacNull(locationId);
        java.util.Set<Long> sp = new java.util.LinkedHashSet<>();
        if (sanPhamIds != null) {
            for (String id : sanPhamIds) {
                Long v = soHoacNull(id);
                if (v != null) sp.add(v);
            }
        }
        return eligibility.dsApDung(tenantId, branchId, ContractPricing.ContractType.from(loaiHopDong), sp,
                        java.time.OffsetDateTime.now())
                .stream().map(String::valueOf).toList();
    }

    private static Long soHoacNull(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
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
