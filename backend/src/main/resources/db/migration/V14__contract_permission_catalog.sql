-- Ba mã quyền riêng cho hợp đồng — §4 của thiết kế.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao không mượn ORDER_CREATE nữa
-- ════════════════════════════════════════════════════════════════════
--
-- Tài liệu gọi đích danh: *"Thay cho việc mượn ORDER_CREATE để đọc."* Hiện trạng:
--
--   xem hợp đồng      ← ORDER_CREATE hoặc SALES_WRITE
--   tạo / sửa hợp đồng ← ORDER_CREATE
--   ký hợp đồng        ← SALES_WRITE
--
-- Hậu quả không phải lý thuyết: không tenant nào tách được "được XEM hợp đồng" khỏi "được TẠO
-- đơn hàng". Một kế toán cần đọc hợp đồng để đối chiếu công nợ buộc phải nhận luôn quyền lập
-- đơn; một lễ tân được lập đơn thì đọc được mọi điều khoản của mọi hợp đồng.
--
-- ════════════════════════════════════════════════════════════════════
-- Ba mã, và vì sao là ba chứ không một
-- ════════════════════════════════════════════════════════════════════
--
--   CONTRACT_VIEW     Xem hợp đồng và điều khoản. Không kèm quyền xem TIỀN — phần tiền vẫn do
--                     FINANCE_*/PAYMENT_* quyết định, và HopDongQueryService đã tách sẵn.
--   CONTRACT_CREATE   Lập và sửa hợp đồng ở trạng thái nháp.
--   CONTRACT_CONFIRM  Chốt bán, phát hành, ký. Đây là các bước không lùi lại được.
--
-- ════════════════════════════════════════════════════════════════════
-- Chuyển đổi: CHẤP NHẬN CẢ HAI, không cắt ngay
-- ════════════════════════════════════════════════════════════════════
--
-- Migration này KHÔNG cấp mã cho vai trò nào (SchemaConformanceIT.migrationsGrantNothing).
-- Nếu mã nguồn đổi sang đòi mã mới ngay, thì ở thời điểm deploy không một người dùng nào có
-- chúng, và toàn bộ màn Hợp đồng tắt.
--
-- Nên phía Java kiểm "mã MỚI hoặc mã CŨ": xem `QuyenHopDong`. Sau khi chạy
-- tools/grant_contract_permissions.sql và xác nhận người dùng đã có mã mới, phần mã cũ được
-- gỡ trong một thay đổi riêng — lúc đó việc gỡ là một dòng xoá, không phải một cuộc di trú.

INSERT INTO permissions (code, description)
SELECT v.code, v.mo_ta
  FROM (VALUES
        ('CONTRACT_VIEW',
         'Xem hợp đồng và điều khoản. Không bao gồm quyền xem số tiền trên hợp đồng.'),
        ('CONTRACT_CREATE',
         'Lập hợp đồng mới và sửa hợp đồng còn ở trạng thái nháp.'),
        ('CONTRACT_CONFIRM',
         'Chốt bán, phát hành và ký hợp đồng — các bước không lùi lại được.')
       ) AS v(code, mo_ta)
 WHERE NOT EXISTS (SELECT 1 FROM permissions p WHERE p.code = v.code);
