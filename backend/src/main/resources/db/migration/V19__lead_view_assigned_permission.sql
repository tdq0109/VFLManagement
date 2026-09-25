-- LEAD_VIEW_ASSIGNED — xem và làm việc với lead ĐƯỢC GIAO CHO MÌNH, không phải mọi lead của CLB.
--
-- Cùng mô hình với CUSTOMER_READ_ASSIGNED (V4): phạm vi của sale là "những gì mình phụ trách",
-- còn LEAD_VIEW là phạm vi của người điều phối (trưởng nhóm, giám đốc CLB).
--
-- Chỉ thêm MÃ vào danh mục. Như mọi migration quyền khác, không cấp cho vai trò nào — ai giữ
-- mã là dữ liệu của từng tenant (tools/demo_role_grants.sql cho bộ mẫu).
INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('LEAD_VIEW_ASSIGNED', 'Xem và làm việc với khách tiềm năng được giao cho mình', now(), now())
ON CONFLICT (code) DO NOTHING;
