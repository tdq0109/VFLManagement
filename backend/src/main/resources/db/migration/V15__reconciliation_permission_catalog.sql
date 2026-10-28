-- Mã quyền cho màn Đối soát vận hành.
--
-- ════════════════════════════════════════════════════════════════════
-- Vì sao có file này
-- ════════════════════════════════════════════════════════════════════
--
-- `DoiSoatService` (V13, đợt 25/09) đòi `SETTINGS_MANAGE`, và javadoc của nó khẳng định mã ấy
-- "đã là mã cấp tenant và đã được cấp cho ban giám đốc". Khẳng định đó SAI: `SETTINGS_MANAGE`
-- không có trong V0–V14. Kiểm thử UI 25/09 phát hiện — một tài khoản ADMIN giữ đủ 44/44 mã
-- trong catalog vẫn không thấy menu Đối soát và vào URL trực tiếp thì bị từ chối.
--
-- Hậu quả đúng bằng thứ mà `catalogCoversWhatTheCodeChecks` được viết ra để ngăn: mã nguồn đòi
-- một mã không tồn tại, nên hành động đó không phải "bị hạn chế" mà là KHÔNG THỂ mở cho ai.
--
-- ════════════════════════════════════════════════════════════════════
-- Đổi sang mã riêng, không lấy mã sẵn có
-- ════════════════════════════════════════════════════════════════════
--
-- Có thể chữa nhanh bằng cách đổi mã nguồn sang một mã đã có (`BRANCH_MANAGE`,
-- `CATALOG_MANAGE`, …). Không làm thế: không mã nào trong số ấy có nghĩa "được xem đối soát
-- vận hành", và mượn mã là đúng thứ Giai đoạn 7 vừa mất công dỡ ra ở nhóm hợp đồng.
--
-- `RECONCILIATION_VIEW` là quyền cấp TENANT: bảng đối soát gộp tiền, hợp đồng và gói của toàn
-- đơn vị, nên một trưởng CLB xem được là xem được doanh thu CLB khác.
--
-- KHÔNG cấp cho vai trò nào — chạy `tools/grant_reconciliation_view.sql`.
-- `SchemaConformanceIT.migrationsGrantNothing` canh ranh giới này.

INSERT INTO permissions (code, description)
SELECT 'RECONCILIATION_VIEW',
       'Xem bảng đối soát vận hành: hợp đồng hoàn tất mà gói chưa sống, phiếu thu chưa phân '
       || 'bổ, gói sống thiếu quyền lợi. Quyền cấp đơn vị vì số liệu gộp toàn bộ các CLB.'
 WHERE NOT EXISTS (SELECT 1 FROM permissions WHERE code = 'RECONCILIATION_VIEW');
