-- V7: bổ sung TỪ VỰNG quyền cho Lead, sản phẩm, khuyến mãi, hợp đồng và thu tiền.
--
-- ════════════════════════════════════════════════════════════════════
-- Chỉ catalog — migration này KHÔNG cấp quyền cho ai
-- ════════════════════════════════════════════════════════════════════
--
-- Cùng nguyên tắc V5: bảng `permissions` là từ vựng toàn hệ thống. Một mã có mặt ở đây nghĩa
-- là hệ thống biết từ đó, KHÔNG phải ai đó được làm việc đó. Tầm với đến từ
-- `app_role_permissions` (theo tenant) cộng với nơi vai trò được gán (`tenant_user_roles` =
-- phạm vi tenant, `user_branch_roles` = các CLB đó).
--
-- Một migration vừa khai từ vựng vừa cấp quyền là một thay đổi schema âm thầm quyết định chính
-- sách cho mọi tenant cùng lúc. `SchemaConformanceIT` kiểm rằng file này không có lệnh cấp.
-- Cấp quyền demo nằm ở `tools/demo_role_grants.sql`, chạy tay, không phải migration.
--
-- ════════════════════════════════════════════════════════════════════
-- Nhóm 1 — LỖ HỔNG CÓ SẴN: mã production đang kiểm mà catalog không có
-- ════════════════════════════════════════════════════════════════════
--
-- `MEMBER_VIEW` và `MEMBER_MANAGE` được kiểm ở 8 service thật
-- (MemberScopeResolver.PERM_VIEW/PERM_MANAGE, MembershipGrantService, MembershipFreezeService,
-- ChangeRequestService, MembershipActivationService, MembershipPackageService,
-- MembershipStaffAssignmentService, MembershipManagementQueryService) nhưng KHÔNG nằm trong
-- V0, V4 hay V5. Chúng chỉ tồn tại ở `db/seed/V999__mock_seed_data.sql` — một file seed dev
-- mà Flyway không chạy (locations = classpath:db/migration) — và trong fixture của test
-- `CustomerScopeFixtures.seedMemberPermissions()`.
--
-- Hệ quả trước V7: trên một DB thật, hai mã này không có trong bảng `permissions`, nên không
-- vai trò nào giữ được chúng và toàn bộ module hội viên chỉ có thể từ chối. Và
-- `SchemaConformanceIT.catalogCoversWhatTheCodeChecks` chỉ xanh khi `CustomerScopeIT` tình cờ
-- chạy trước và chèn hộ — một bài test phụ thuộc thứ tự, không phải một bài test đạt.
--
-- Các mã `LEAD_*`, `PRODUCT_*`, `POS_OPERATE` cùng tình trạng, do nhánh tdq0109 thêm.

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  -- Hội viên: mã production đã kiểm từ BE-03, thiếu trong mọi migration cho tới V7.
  ('MEMBER_VIEW',               'Xem hồ sơ và gói hội viên', now(), now()),
  ('MEMBER_MANAGE',             'Tạo/sửa hồ sơ hội viên, cấp gói, duyệt thay đổi', now(), now()),

  -- Khách tiềm năng (màn Lead, nhánh tdq0109).
  ('LEAD_VIEW',                 'Xem khách tiềm năng trong phạm vi được cấp', now(), now()),
  ('LEAD_CREATE',               'Tạo và cập nhật khách tiềm năng', now(), now()),
  ('LEAD_ASSIGN',               'Giao khách tiềm năng cho Sale', now(), now()),

  -- Danh mục sản phẩm (màn Sản phẩm, nhánh tdq0109).
  ('PRODUCT_VIEW',              'Xem danh mục sản phẩm và bảng giá', now(), now()),
  ('PRODUCT_MANAGE',            'Tạo/sửa sản phẩm, phiên bản giá, trạng thái', now(), now()),
  ('PRODUCT_SET_FLOOR',         'Đặt giá sàn của sản phẩm', now(), now()),

  -- Bán hàng tại quầy.
  ('POS_OPERATE',               'Thao tác bán hàng tại quầy', now(), now())
ON CONFLICT (code) DO NOTHING;

-- ════════════════════════════════════════════════════════════════════
-- Nhóm 2 — mã MỚI cho hợp đồng, khuyến mãi và thu tiền
-- ════════════════════════════════════════════════════════════════════
--
-- Vì sao thêm mã mới thay vì tái dùng mã có sẵn, cho từng mã:
--
-- PROMOTION_READ / PROMOTION_APPLY / PROMOTION_MANAGE
--   Yêu cầu nghiệp vụ tách rõ "được chọn chương trình khi lập hợp đồng" khỏi "được sửa chương
--   trình". `CATALOG_MANAGE` và `PRODUCT_MANAGE` không phân biệt được hai việc đó: một Sale
--   cần APPLY nhưng không được MANAGE. Ba mã, ba việc.
--
-- CONTRACT_DISCOUNT_MANUAL
--   Nhập thẳng số tiền giảm là đường đi vòng qua mọi cấu hình chương trình, nên phải là một
--   grant riêng chứ không nằm trong quyền lập hợp đồng. Trần 30% vẫn áp cho mã này — không có
--   quyền nào vượt trần.
--
-- PAYMENT_COLLECT / PAYMENT_CONFIRM
--   `FINANCE_WRITE` hiện gộp cả ghi nhận thu lẫn xác minh thu. `LeadHopDongService.thuTien`
--   của nhánh tdq0109 tạo thẳng payment `status = confirmed`, `confirmedBy = actor` chỉ với
--   quyền ghi Lead — người bán tự xác nhận mình đã thu tiền. Tách đôi để người tạo phiếu và
--   người xác minh là hai grant khác nhau; `FINANCE_WRITE` giữ nguyên cho các đường cũ.
--
-- CONTRACT_READ / CONTRACT_WRITE / CONTRACT_COMPLETE
--   CỐ Ý KHÔNG thêm ở V7. Hợp đồng hiện là `contracts` gắn vào `orders`, và các đường đọc/ghi
--   đang chạy bằng `ORDER_CREATE` / `SALES_WRITE`. Thêm ba mã nữa mà chưa có endpoint nào kiểm
--   chúng chỉ tạo từ vựng chết và ảo giác rằng quyền hợp đồng đã được mô hình hoá. Khi
--   BE-CT-04 có command riêng cho hợp đồng thì thêm, kèm evaluator và test.

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('PROMOTION_READ',            'Xem chương trình khuyến mãi', now(), now()),
  ('PROMOTION_APPLY',           'Chọn chương trình khuyến mãi khi lập hợp đồng', now(), now()),
  ('PROMOTION_MANAGE',          'Tạo/sửa/ngừng áp dụng chương trình khuyến mãi', now(), now()),
  ('CONTRACT_DISCOUNT_MANUAL',  'Nhập trực tiếp số tiền giảm trên hợp đồng (vẫn chịu trần 30%)', now(), now()),
  ('PAYMENT_COLLECT',           'Lập phiếu thu (trạng thái chờ xác minh)', now(), now()),
  ('PAYMENT_CONFIRM',           'Xác minh phiếu thu đã nhận được tiền', now(), now())
ON CONFLICT (code) DO NOTHING;
