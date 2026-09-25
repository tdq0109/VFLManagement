package vn.vfl.crm.controller.hr;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.nhanvien.NhanSuViews;
import vn.vfl.crm.dto.nhanvien.NhanVienViews;
import vn.vfl.crm.service.hr.BangLuongService;
import vn.vfl.crm.service.hr.NhanVienService;

/**
 * API màn Nhân viên cho frontend vfl-web — hợp đồng ở
 * {@code CRM-VFL/src/features/nhan-vien/api.ts}. JSON trần, trang đếm từ 1, lỗi ProblemDetails.
 *
 * <ul>
 *   <li>{@code GET   /nhan-vien}                 danh bạ (page, pageSize, search, vaiTro, trangThai, locationId)</li>
 *   <li>{@code GET   /nhan-vien/danh-muc}        danh sách vị trí công việc</li>
 *   <li>{@code GET   /nhan-vien/{id}}            hồ sơ</li>
 *   <li>{@code POST  /nhan-vien}                 thêm (Quản lý CLB trở lên)</li>
 *   <li>{@code PUT   /nhan-vien/{id}}            sửa hồ sơ</li>
 *   <li>{@code PATCH /nhan-vien/{id}/vai-tro}    đổi chức vụ + cờ toàn hệ thống</li>
 *   <li>{@code PATCH /nhan-vien/{id}/trang-thai} đang làm / nghỉ phép / đã nghỉ</li>
 *   <li>{@code PUT   /nhan-vien/{id}/vi-tri}     thay các vị trí công việc tại CLB</li>
 *   <li>{@code GET   /nhan-vien/{id}/cccd}       số CCCD đầy đủ (quyền bảo mật, có nhật ký)</li>
 *   <li>{@code GET|PUT /nhan-vien/{id}/luong}    lương tổng P1+P2 và lịch sử mốc lương</li>
 *   <li>{@code POST  /nhan-vien/hang-loat}       chuyển CLB / ngừng / kích hoạt nhiều người</li>
 *   <li>{@code POST  /nhan-vien/bo-phan}, {@code PUT /nhan-vien/bo-phan/{id}} — danh mục bộ phận</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/nhan-vien")
public class NhanVienController {

    private final NhanVienService service;
    private final BangLuongService luong;

    public NhanVienController(NhanVienService service, BangLuongService luong) {
        this.service = service;
        this.luong = luong;
    }

    @GetMapping
    public NhanVienViews.Paged<NhanVienViews.NhanVien> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String vaiTro,
            @RequestParam(required = false) String trangThai,
            @RequestParam(required = false) String locationId,
            /* id bộ phận, hoặc "none" = chưa gán bộ phận */
            @RequestParam(required = false) String boPhanId) {
        return service.list(page, pageSize, search, vaiTro, trangThai, locationId, boPhanId);
    }

    @PostMapping("/hang-loat")
    public NhanVienViews.KetQuaHangLoat hangLoat(@RequestBody NhanVienViews.HangLoat input) {
        return service.hangLoat(input);
    }

    @PostMapping("/bo-phan")
    public NhanVienViews.DanhMuc taoBoPhan(@RequestBody NhanVienViews.BoPhanInput input) {
        return service.taoBoPhan(input);
    }

    @PutMapping("/bo-phan/{id}")
    public NhanVienViews.DanhMuc suaBoPhan(@PathVariable String id, @RequestBody NhanVienViews.BoPhanInput input) {
        return service.suaBoPhan(id, input);
    }

    @GetMapping("/{id}/cccd")
    public NhanVienViews.Cccd cccd(@PathVariable String id) {
        return service.xemCccd(id);
    }

    @GetMapping("/{id}/luong")
    public NhanSuViews.LuongNhanVien luongCua(@PathVariable String id) {
        return luong.luongCua(id);
    }

    @PutMapping("/{id}/luong")
    public NhanSuViews.LuongNhanVien datLuong(@PathVariable String id, @RequestBody NhanSuViews.LuongInput input) {
        return luong.datLuong(id, input);
    }

    @GetMapping("/danh-muc")
    public NhanVienViews.DanhMuc danhMuc() {
        return service.danhMuc();
    }

    @GetMapping("/{id}")
    public NhanVienViews.NhanVien detail(@PathVariable String id) {
        return service.detail(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public NhanVienViews.NhanVien create(@RequestBody NhanVienViews.NhanVienInput input) {
        return service.create(input);
    }

    @PutMapping("/{id}")
    public NhanVienViews.NhanVien update(@PathVariable String id, @RequestBody NhanVienViews.NhanVienInput input) {
        return service.update(id, input);
    }

    @PatchMapping("/{id}/vai-tro")
    public NhanVienViews.NhanVien doiVaiTro(@PathVariable String id, @RequestBody NhanVienViews.DoiVaiTro input) {
        return service.doiVaiTro(id, input);
    }

    @PatchMapping("/{id}/trang-thai")
    public NhanVienViews.NhanVien doiTrangThai(@PathVariable String id,
                                               @RequestBody NhanVienViews.DoiTrangThai input) {
        return service.doiTrangThai(id, input);
    }

    @PutMapping("/{id}/vi-tri")
    public NhanVienViews.NhanVien doiViTri(@PathVariable String id, @RequestBody NhanVienViews.DoiViTri input) {
        return service.doiViTri(id, input);
    }
}
