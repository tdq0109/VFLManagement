package vn.vfl.crm.dto.admin;

import java.util.List;

/** Màn "Vai trò & quyền" (SYS-03). */
public final class QuyenVaiTroViews {

    private QuyenVaiTroViews() {
    }

    /**
     * @param soTaiKhoan số tài khoản đang giữ vai trò (cấp công ty hoặc CLB) — sửa quyền ảnh hưởng chừng ấy người
     * @param quanTri    vai trò ADMIN: luôn giữ ROLE_PERMISSION_MANAGE
     */
    public record VaiTro(String id, String ma, String ten, int soTaiKhoan, List<String> quyen, boolean quanTri,
                         /* V53 — Làm việc ở mọi CLB */
                         boolean moiClb) {
    }

    public record Quyen(String ma, String moTa, String nhom) {
    }

    /** @param nhom thứ tự nhóm để màn vẽ */
    public record BangQuyen(List<VaiTro> vaiTro, List<Quyen> quyen, List<String> nhom) {
    }

    /** Tập quyền MỚI của vai trò (thay toàn bộ). */
    /** V53 — bật / tắt "Làm việc ở mọi CLB" của vai trò. */
    public record DoiMoiClb(Boolean moiClb) {
    }

    public record SuaQuyen(List<String> quyen) {
    }
}
