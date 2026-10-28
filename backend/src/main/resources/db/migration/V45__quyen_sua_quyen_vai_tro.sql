-- =============================================================================
-- V45 — Quyền sửa quyền của vai trò (SYS-03), 24/10/2026
--
-- Trước đây ai giữ vai trò nào được quyền gì chỉ sửa được bằng script SQL (tools/srs_vai_tro_quyen.sql).
-- Màn "Vai trò & quyền" cho quản trị tự bật / tắt quyền của từng vai trò. Thao tác này tách thành
-- mã riêng ROLE_PERMISSION_MANAGE — không dùng chung ACCOUNT_ROLE_ASSIGN (gán vai trò cho TÀI KHOẢN):
-- sửa quyền của một vai trò là đổi quyền của MỌI tài khoản giữ vai trò đó, rộng hơn hẳn.
--
-- Migration CHỈ thêm mã vào danh mục — không cấp cho vai trò nào (luật dự án: cấp quyền là dữ liệu,
-- chạy có chủ ý bằng tools/srs_vai_tro_quyen.sql). Trong lúc chưa chạy script, vai trò ADMIN cấp công
-- ty vẫn vào được màn (QuyenVaiTroService), để không ai bị khoá ngoài. Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('ROLE_PERMISSION_MANAGE', 'Sửa quyền của vai trò: bật / tắt từng mã quyền cho một vai trò (SYS-03).', now(), now())
ON CONFLICT (code) DO NOTHING;
