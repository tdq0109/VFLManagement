package vn.vfl.crm.controller.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.admin.QuyenVaiTroViews;
import vn.vfl.crm.service.admin.QuyenVaiTroService;

/**
 * Vai trò & quyền (SYS-03): xem ma trận vai trò × mã quyền, sửa tập quyền của một vai trò.
 * Quyền {@code ROLE_PERMISSION_MANAGE} cấp công ty — kiểm ở {@link QuyenVaiTroService}.
 */
@RestController
@RequestMapping("/api/v1/vai-tro-quyen")
public class QuyenVaiTroController {

    private final QuyenVaiTroService service;

    public QuyenVaiTroController(QuyenVaiTroService service) {
        this.service = service;
    }

    @GetMapping
    public QuyenVaiTroViews.BangQuyen xem() {
        return service.xem();
    }

    /** V54 — bật / tắt màn hình (mục menu) và màn mở đầu của vai trò. Quyền ROLE_PERMISSION_MANAGE. */
    @PutMapping("/{vaiTroId}/man-hinh")
    public QuyenVaiTroViews.BangQuyen doiManHinh(@PathVariable Long vaiTroId,
                                                 @RequestBody QuyenVaiTroViews.DoiManHinh in) {
        return service.doiManHinh(vaiTroId, in);
    }

    /** V53 — bật / tắt "Làm việc ở mọi CLB" của vai trò. Cùng quyền với sửa quyền (ROLE_PERMISSION_MANAGE). */
    @PutMapping("/{vaiTroId}/moi-clb")
    public QuyenVaiTroViews.BangQuyen doiMoiClb(@PathVariable Long vaiTroId,
                                                @RequestBody QuyenVaiTroViews.DoiMoiClb in) {
        return service.doiMoiClb(vaiTroId, in);
    }

    @PutMapping("/{vaiTroId}")
    public QuyenVaiTroViews.BangQuyen sua(@PathVariable Long vaiTroId, @RequestBody QuyenVaiTroViews.SuaQuyen in) {
        return service.sua(vaiTroId, in);
    }
}
