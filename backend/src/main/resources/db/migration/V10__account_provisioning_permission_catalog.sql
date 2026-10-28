-- V10: từ vựng quyền cho việc CẤP và QUẢN LÝ TÀI KHOẢN đăng nhập.
--
-- ════════════════════════════════════════════════════════════════════
-- Chỉ catalog — migration này KHÔNG cấp quyền cho ai
-- ════════════════════════════════════════════════════════════════════
--
-- Cùng nguyên tắc V5/V7, và `SchemaConformanceIT.migrationsGrantNothing` kiểm điều đó bằng
-- cách đọc chính các file trong thư mục này: không file migration nào được `INSERT INTO
-- app_role_permissions / tenant_user_roles / user_branch_roles`. Một migration vừa khai từ
-- vựng vừa cấp quyền là quyết định chính sách cho mọi tenant cùng lúc, âm thầm, như tác dụng
-- phụ của một lần deploy.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao cần ba mã, không phải một
-- ════════════════════════════════════════════════════════════════════
--
-- Trước V10, đường duy nhất tạo tài khoản là `POST /api/v1/auth/register` với
-- `@PreAuthorize("hasRole('ADMIN')")` — đúng cái kiểu suy quyền từ TÊN VAI TRÒ mà phần còn lại
-- của hệ thống đã bỏ (xem PermissionEvaluator: "ADMIN role has no bypass"). Hệ quả thực tế:
-- không tenant nào cấu hình được "Giám đốc CLB được tạo tài khoản lễ tân, nhưng không được
-- nâng ai lên ADMIN" — vì cả hai việc đều nằm sau cùng một chữ ADMIN.
--
-- ACCOUNT_VIEW         xem danh sách/chi tiết tài khoản. Tách khỏi ACCOUNT_MANAGE vì kiểm toán
--                      và trực hệ thống cần nhìn xem ai đang có lối vào mà không được sửa.
--
-- ACCOUNT_MANAGE       tạo tài khoản, bật/tắt, đặt lại mật khẩu. KHÔNG bao gồm gán vai trò.
--
-- ACCOUNT_ROLE_ASSIGN  gán vai trò cho tài khoản. Đây là mã nguy hiểm nhất trong toàn bộ
--                      catalog: ai gán được vai trò thì tự nâng được chính mình lên bất cứ
--                      quyền nào đang tồn tại. Nó phải là một grant RIÊNG để một tenant có thể
--                      cho phép mở tài khoản mà không cho phép leo thang.
--
-- ════════════════════════════════════════════════════════════════════
-- Khởi động: ai cấp ba mã này lần đầu
-- ════════════════════════════════════════════════════════════════════
--
-- Migration không cấp, nên ngay sau khi chạy V10 chưa ai gọi được /api/v1/accounts. Đường mồi
-- là `POST /api/v1/roles/{id}/permissions` (RoleService) — vẫn đang chạy bằng
-- `hasRole('ADMIN')`, nên một ADMIN sẵn có tự cấp được ba mã này cho vai trò của mình rồi
-- dùng màn Tài khoản từ đó trở đi. Câu lệnh mẫu nằm ở `tools/demo_role_grants.sql`.
--
-- Cố ý KHÔNG xoá `hasRole('ADMIN')` khỏi RoleService trong lần thay đổi này: nó là chiếc thang
-- duy nhất còn lại để leo vào hệ thống phân quyền. Rút thang trước khi có grant nào thay thế
-- sẽ khoá cứng mọi tenant ra khỏi chính bảng quyền của họ.

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('ACCOUNT_VIEW',        'Xem danh sách và chi tiết tài khoản đăng nhập của tenant', now(), now()),
  ('ACCOUNT_MANAGE',      'Tạo tài khoản, bật/tắt truy cập, đặt lại mật khẩu', now(), now()),
  ('ACCOUNT_ROLE_ASSIGN', 'Gán vai trò cấp tenant và cấp CLB cho tài khoản', now(), now())
ON CONFLICT (code) DO NOTHING;
