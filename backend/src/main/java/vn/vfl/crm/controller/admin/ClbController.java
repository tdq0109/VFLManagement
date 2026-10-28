package vn.vfl.crm.controller.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.admin.ClbViews;
import vn.vfl.crm.service.admin.ClbService;

import java.util.List;

/**
 * Quản lý CLB (SRS SYS-02, màn hình số 2) — thế hệ 2 (lỗi ProblemDetails, id chuỗi). Bản cũ
 * {@link BranchController} ({@code /api/v1/branches}) giữ nguyên cho các màn đang dùng.
 *
 * <ul>
 *   <li>GET  /api/v1/clb — danh sách CLB kèm số nhân viên, tài khoản, giờ đã khai, gói khả dụng</li>
 *   <li>GET  /api/v1/clb/{id} — chi tiết: thông tin, tài khoản nhận, giờ hoạt động, gói, tài khoản</li>
 *   <li>POST /api/v1/clb — tạo CLB</li>
 *   <li>PUT  /api/v1/clb/{id} — sửa thông tin, bật / tắt, tài khoản nhận chuyển khoản</li>
 * </ul>
 * Giờ hoạt động lưu qua {@code PUT /api/v1/nhan-su/xep-ca/gio-mo-cua}. Quyền: ADMIN hoặc
 * {@code BRANCH_MANAGE} (kiểm ở {@link ClbService}).
 */
@RestController
@RequestMapping("/api/v1/clb")
public class ClbController {

    private final ClbService clb;

    public ClbController(ClbService clb) {
        this.clb = clb;
    }

    @GetMapping
    public List<ClbViews.Dong> danhSach() {
        return clb.danhSach();
    }

    @GetMapping("/{id}")
    public ClbViews.ChiTiet chiTiet(@PathVariable String id) {
        return clb.chiTiet(id);
    }

    @PostMapping
    public ClbViews.ChiTiet tao(@RequestBody ClbViews.TaoClb body) {
        return clb.tao(body);
    }

    @PutMapping("/{id}")
    public ClbViews.ChiTiet sua(@PathVariable String id, @RequestBody ClbViews.SuaClb body) {
        return clb.sua(id, body);
    }
}
