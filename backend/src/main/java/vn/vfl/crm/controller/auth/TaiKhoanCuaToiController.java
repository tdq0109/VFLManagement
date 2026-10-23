package vn.vfl.crm.controller.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.auth.TaiKhoanCuaToiViews;
import vn.vfl.crm.security.JwtAuthenticationFilter;
import vn.vfl.crm.service.auth.TaiKhoanCuaToiService;

/**
 * "Tài khoản của tôi" — mọi người đã đăng nhập, chỉ trên tài khoản của chính mình.
 * Nằm ngoài {@code /api/v1/auth/**} (permitAll) để mặc định đòi đăng nhập.
 */
@RestController
@RequestMapping("/api/v1/tai-khoan-cua-toi")
@PreAuthorize("isAuthenticated()")
public class TaiKhoanCuaToiController {

    private final TaiKhoanCuaToiService service;

    public TaiKhoanCuaToiController(TaiKhoanCuaToiService service) {
        this.service = service;
    }

    @GetMapping
    public TaiKhoanCuaToiViews.TaiKhoan xem() {
        return service.xem();
    }

    /** POST /api/v1/tai-khoan-cua-toi/doi-mat-khau — giữ phiên hiện tại, thu hồi mọi phiên khác. */
    @PostMapping("/doi-mat-khau")
    public ResponseEntity<Void> doiMatKhau(@Valid @RequestBody TaiKhoanCuaToiViews.DoiMatKhau body,
                                           HttpServletRequest request) {
        service.doiMatKhau(body, (String) request.getAttribute(JwtAuthenticationFilter.ATTR_SID));
        return ResponseEntity.noContent().build();
    }
}
