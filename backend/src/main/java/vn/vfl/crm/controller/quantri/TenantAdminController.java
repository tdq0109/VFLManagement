package vn.vfl.crm.controller.quantri;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.quantri.TenantAdminViews.*;
import vn.vfl.crm.service.quantri.TenantAdminService;

import java.util.List;

/**
 * API màn Quản trị doanh nghiệp — hợp đồng ở
 * {@code CRM-VFL/src/features/quan-tri-tenant/api.ts}. Chỉ quản trị nền tảng
 * (kiểm trong service). JSON trần, lỗi ProblemDetails.
 */
@RestController
@RequestMapping("/api/v1/quan-tri/tenant")
public class TenantAdminController {

    private final TenantAdminService service;

    public TenantAdminController(TenantAdminService service) {
        this.service = service;
    }

    @GetMapping
    public DanhSachTenant danhSach(@RequestParam(required = false) String q,
                                   @RequestParam(required = false) String loc,
                                   @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer pageSize) {
        return service.danhSach(q, loc, page, pageSize);
    }

    @GetMapping("/{id}")
    public TenantChiTiet chiTiet(@PathVariable String id) {
        return service.chiTiet(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TenantChiTiet tao(@RequestBody TaoTenant in) {
        return service.tao(in);
    }

    @PutMapping("/{id}")
    public TenantChiTiet sua(@PathVariable String id, @RequestBody SuaTenant in) {
        return service.sua(id, in);
    }

    @PostMapping("/{id}/trang-thai")
    public TenantChiTiet doiTrangThai(@PathVariable String id, @RequestBody DoiTrangThai in) {
        return service.doiTrangThai(id, in);
    }

    @PostMapping("/{id}/dat-lai-mat-khau")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void datLaiMatKhau(@PathVariable String id, @RequestBody DatLaiMatKhau in) {
        service.datLaiMatKhau(id, in);
    }

    @PostMapping("/{id}/xoa-du-lieu")
    public KetQuaXoa xoaDuLieu(@PathVariable String id, @RequestBody XacNhanXoa in) {
        return service.xoaDuLieu(id, in);
    }

    @PostMapping("/{id}/xoa")
    public KetQuaXoa xoa(@PathVariable String id, @RequestBody XacNhanXoa in) {
        return service.xoaTenant(id, in);
    }
}
