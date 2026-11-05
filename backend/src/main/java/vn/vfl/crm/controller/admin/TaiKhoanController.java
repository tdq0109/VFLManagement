package vn.vfl.crm.controller.admin;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.admin.TaiKhoanViews;
import vn.vfl.crm.service.admin.TaiKhoanService;

import java.util.List;

/**
 * Màn Tài khoản — {@code /api/v1/accounts}.
 *
 * <h2>Vì sao {@code accounts} chứ không phải {@code users}</h2>
 *
 * Màn này quản lý LỐI VÀO, không quản lý con người: một dòng {@code users} với tên đăng nhập,
 * mật khẩu và các vai trò gắn vào nó. Hồ sơ con người sống ở {@code /api/v1/employees}. Đặt tên
 * theo bảng sẽ mời gọi việc nhét dần các trường hồ sơ vào đây cho tiện, và hai màn sẽ chồng lên
 * nhau ở đúng chỗ nguy hiểm nhất.
 *
 * <h2>Không có {@code @PreAuthorize} trên controller</h2>
 *
 * Quyền kiểm trong service, theo TỪNG lệnh: đọc cần {@code ACCOUNT_VIEW}, mở/khoá/đặt lại mật
 * khẩu cần {@code ACCOUNT_MANAGE}, gán vai trò cần {@code ACCOUNT_ROLE_ASSIGN}. Một
 * {@code @PreAuthorize} ở lớp controller sẽ gộp ba mức đó thành một, và mức nào cũng phải là
 * mức cao nhất.
 *
 * <p>Không mã nào trong đường này suy quyền từ tên vai trò. {@code ADMIN} chỉ vào được màn khi
 * vai trò đó THỰC SỰ giữ các grant tương ứng trong {@code app_role_permissions} — xem javadoc
 * {@code TaiKhoanService} và phần "Khởi động" của migration V10.
 */
@RestController
@RequestMapping("/api/v1/accounts")
@RequiredArgsConstructor
public class TaiKhoanController {

    private final TaiKhoanService service;

    /** GET /api/v1/accounts — danh sách tài khoản của đơn vị đang đăng nhập. */
    @GetMapping
    public TaiKhoanViews.Paged<TaiKhoanViews.TaiKhoan> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean dangHoatDong) {
        return service.list(page, pageSize, search, dangHoatDong);
    }

    /**
     * GET /api/v1/accounts/vai-tro — vai trò của đơn vị, để màn đổ vào ô chọn.
     *
     * <p>Đặt dưới {@code /accounts} chứ không dùng {@code /v1/roles} sẵn có vì endpoint kia bọc
     * {@code ApiResponse<PageResponse<…>>} và vẫn chạy bằng {@code hasRole('ADMIN')} — một màn
     * chỉ có {@code ACCOUNT_VIEW} sẽ nhận 403 ở ô chọn trong khi danh sách vẫn tải được.
     */
    @GetMapping("/vai-tro")
    public List<TaiKhoanViews.VaiTro> vaiTro() {
        return service.vaiTroKhaDung();
    }

    /** GET /api/v1/accounts/{id} — chi tiết kèm vai trò cấp tenant và cấp CLB. */
    @GetMapping("/{id}")
    public TaiKhoanViews.TaiKhoan detail(@PathVariable Long id) {
        return service.detail(id);
    }

    /**
     * POST /api/v1/accounts — cấp một tài khoản mới.
     *
     * <p>Tenant lấy từ phiên đăng nhập, không nhận từ thân yêu cầu.
     *
     * <p>Lỗi: 403 thiếu quyền, 422 tên đăng nhập trùng / vai trò hay CLB không thuộc đơn vị,
     * 409 {@code ACCOUNT_EXISTS} khi nhân viên đã có tài khoản.
     */
    @PostMapping
    public TaiKhoanViews.TaiKhoan tao(@Valid @RequestBody TaiKhoanViews.TaoTaiKhoan body) {
        return service.tao(body);
    }

    /**
     * PATCH /api/v1/accounts/{id}/vai-tro — đặt lại toàn bộ vai trò.
     *
     * <p>Thay thế, không cộng thêm: danh sách gửi lên là trạng thái mong muốn sau lệnh, gửi
     * rỗng là gỡ hết. Một API "cộng thêm" sẽ không có đường gỡ quyền, và gỡ quyền là nửa quan
     * trọng hơn của việc quản lý quyền.
     *
     * <p>Lỗi: 403 thiếu {@code ACCOUNT_ROLE_ASSIGN}, 409 {@code SELF_ROLE_CHANGE}.
     */
    @PatchMapping("/{id}/vai-tro")
    public TaiKhoanViews.TaiKhoan doiVaiTro(
            @PathVariable Long id, @Valid @RequestBody TaiKhoanViews.DoiVaiTro body) {
        return service.doiVaiTro(id, body);
    }

    /** GET /api/v1/accounts/{id}/quyen-rieng — quyền riêng (V55) của tài khoản + danh mục mã quyền. */
    @GetMapping("/{id}/quyen-rieng")
    public TaiKhoanViews.QuyenRieng quyenRieng(@PathVariable Long id) {
        return service.quyenRieng(id);
    }

    /**
     * PUT /api/v1/accounts/{id}/quyen-rieng — đặt lại quyền cộng thêm cho riêng tài khoản này.
     *
     * <p>Lỗi: 403 thiếu {@code ACCOUNT_ROLE_ASSIGN}, 409 {@code SELF_ROLE_CHANGE}, 422 mã quyền không tồn tại.
     */
    @org.springframework.web.bind.annotation.PutMapping("/{id}/quyen-rieng")
    public TaiKhoanViews.QuyenRieng doiQuyenRieng(
            @PathVariable Long id, @RequestBody TaiKhoanViews.DoiQuyenRieng body) {
        return service.doiQuyenRieng(id, body);
    }

    /**
     * PATCH /api/v1/accounts/{id}/trang-thai — bật hoặc khoá lối vào.
     *
     * <p>Khoá chứ không xoá: {@code audit_logs.actor_user_id} trỏ vào {@code users}, nên xoá
     * một tài khoản là làm mồ côi lịch sử thao tác của chính người đó.
     *
     * <p>Lỗi: 409 {@code SELF_LOCKOUT} khi tự khoá mình.
     */
    @PatchMapping("/{id}/trang-thai")
    public TaiKhoanViews.TaiKhoan doiTrangThai(
            @PathVariable Long id, @Valid @RequestBody TaiKhoanViews.DoiTrangThai body) {
        return service.doiTrangThai(id, body);
    }

    /**
     * POST /api/v1/accounts/{id}/mat-khau — đặt lại mật khẩu.
     *
     * <p>Trả 204: không có gì để trả về, và trả lại hồ sơ tài khoản ở đây chỉ tạo cảm giác rằng
     * phản hồi có mang theo thứ gì đó liên quan tới mật khẩu.
     */
    @PostMapping("/{id}/mat-khau")
    public ResponseEntity<Void> datLaiMatKhau(
            @PathVariable Long id, @Valid @RequestBody TaiKhoanViews.DoiMatKhau body) {
        service.datLaiMatKhau(id, body);
        return ResponseEntity.noContent().build();
    }

    /**
     * DELETE /api/v1/accounts/{id} — khoá lối vào.
     *
     * <p>Cố ý KHÔNG xoá dòng: đây là bí danh của {@code PATCH /trang-thai} với
     * {@code dangHoatDong=false}, có mặt để một lần bấm "Xoá" nhầm trên giao diện nào đó cũng
     * chỉ khoá lại, không làm mất lịch sử kiểm toán.
     */
    @DeleteMapping("/{id}")
    public TaiKhoanViews.TaiKhoan khoa(@PathVariable Long id) {
        return service.doiTrangThai(id, new TaiKhoanViews.DoiTrangThai(false));
    }
}
