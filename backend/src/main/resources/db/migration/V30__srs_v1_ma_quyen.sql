-- =============================================================================
-- V30 — Danh mục mã quyền theo SRS v1.0 mục 8.2 (13/10/2026)
--
-- CHỈ THÊM TỪ VỰNG, KHÔNG CẤP CHO AI. Giống V4/V5/V7/V10/V19: ai giữ mã là dữ liệu từng
-- tenant, chạy bằng tools/srs_vai_tro_quyen.sql. SchemaConformanceIT.migrationsGrantNothing
-- canh điều này.
--
-- SRS v1.0 có 89 mã. File này thêm 66 mã chưa có; 8 mã trùng tên đã có sẵn
-- (CUSTOMER_CREATE, PRODUCT_MANAGE, LEAD_CREATE, LEAD_ASSIGN, ORDER_CREATE, PROMOTION_MANAGE, PAYMENT_COLLECT, PAYMENT_CONFIRM).
--
-- KHÔNG thêm 15 mã:
--   DISCOUNT_MANUAL              không dùng — Quyết định 2: một giá, bỏ giảm tay. Thu hồi mã khỏi mọi vai trò, bỏ nhánh 'manual' ở tính giá.
--   DISCOUNT_APPROVE_L1          không dùng — Quyết định 2.
--   DISCOUNT_APPROVE_L2          không dùng — Quyết định 2.
--   PACKAGE_EXTEND_APPROVE_EXEC  không dùng — Gắn với cộng ngày vượt hạn mức — không làm (quyết định 11).
--   CLASS_MANAGE                 Sau GĐ 5 (SRS giai đoạn 1)
--   CLASS_BOOK                   Sau GĐ 5 (SRS giai đoạn 1)
--   CLASS_ATTENDANCE             Sau GĐ 5 (SRS giai đoạn 1)
--   FACILITY_MANAGE              Sau GĐ 5 (phân hệ chưa làm)
--   EQUIPMENT_MANAGE             Sau GĐ 5 (phân hệ chưa làm)
--   MAINTENANCE_MANAGE           Sau GĐ 5 (phân hệ chưa làm)
--   INVENTORY_MANAGE             Sau GĐ 5 (SRS giai đoạn 2)
--   INVENTORY_RECEIVE            Sau GĐ 5 (SRS giai đoạn 2)
--   INVENTORY_ISSUE              Sau GĐ 5 (SRS giai đoạn 2)
--   INVENTORY_ADJUST_REQUEST     Sau GĐ 5 (SRS giai đoạn 2)
--   INVENTORY_ADJUST_APPROVE     Sau GĐ 5 (SRS giai đoạn 2)
--
-- Mã cũ (CRM_WRITE, CONTRACT_CREATE, MEMBER_MANAGE...) GIỮ NGUYÊN: service còn kiểm chúng cho
-- tới khi chuyển xong sang mã SRS. Bảng ánh xạ: Anh_xa_vai_tro_ma_quyen_SRS_v1.0.xlsx (sheet 03).
-- Chạy lại được (ON CONFLICT DO NOTHING).
-- =============================================================================

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('PLATFORM_COMPANY_MANAGE',       'Quản trị nền tảng: tạo và quản lý công ty (TEN-01). Hệ thống dùng cờ users.is_platform_admin; mã này chỉ để tra cứu.', now(), now()),
  ('COMPANY_SUPPORT_GRANT',         'Cấp quyền hỗ trợ có thời hạn cho quản trị nền tảng vào dữ liệu công ty (TEN-02).', now(), now()),
  ('CUSTOMER_EDIT',                 'Sửa hồ sơ khách hàng tại CLB của mình (SYS-06, SYS-07).', now(), now()),
  ('CUSTOMER_NAME_EDIT_APPROVE',    'Duyệt sửa họ tên khách sau khi đã ký hợp đồng (SYS-06).', now(), now()),
  ('CUSTOMER_SEARCH',               'Tra cứu khách toàn công ty; kết quả ngoài CLB bị che SĐT (SYS-10).', now(), now()),
  ('CUSTOMER_VIEW_FULL',            'Xem đủ SĐT và thông tin khách có gói/đơn/Lead tại CLB mình (SYS-10).', now(), now()),
  ('CUSTOMER_DEACTIVATE',           'Vô hiệu hồ sơ khách trùng (SYS-11).', now(), now()),
  ('CLUB_MANAGE',                   'Quản lý CLB: thông tin, giờ hoạt động, khu vực (SYS-02).', now(), now()),
  ('USER_ROLE_MANAGE',              'Quản lý tài khoản và gán vai trò (SYS-03).', now(), now()),
  ('AUDIT_VIEW',                    'Tra cứu nhật ký thao tác (SYS-04).', now(), now()),
  ('SETTINGS_MANAGE',               'Sửa tham số vận hành cấp công ty (SYS-12, PAY-06).', now(), now()),
  ('DATA_IMPORT',                   'Nhập dữ liệu từ tệp (SYS-14).', now(), now()),
  ('PRICE_MANAGE',                  'Đặt và đổi giá niêm yết của phiên bản sản phẩm (PRD-03).', now(), now()),
  ('LEAD_WORK',                     'Chăm sóc Lead được giao: ghi hoạt động, chuyển giai đoạn (CRM-04, 09, 10, 14).', now(), now()),
  ('APPOINTMENT_MANAGE',            'Đặt, đổi, hủy lịch hẹn tư vấn (CRM-06).', now(), now()),
  ('VISIT_RECORD',                  'Ghi nhận khách đến CLB (CRM-07).', now(), now()),
  ('TRIAL_CREATE',                  'Tạo buổi tập thử (CRM-08).', now(), now()),
  ('ORDER_CONFIRM',                 'Chốt đơn / hợp đồng để chuyển sang thu tiền (ORD-02).', now(), now()),
  ('ORDER_CANCEL_DRAFT',            'Hủy báo giá chưa chốt (ORD-03).', now(), now()),
  ('ORDER_CANCEL_CONFIRMED',        'Hủy đơn đã chốt nhưng chưa thu tiền (ORD-03).', now(), now()),
  ('VOUCHER_MANAGE',                'Phát hành và quản lý voucher (PAY-10).', now(), now()),
  ('VOUCHER_APPLY',                 'Áp voucher vào đơn (PAY-10).', now(), now()),
  ('CONTRACT_MANAGE',               'Lập và quản lý hợp đồng, phụ lục (CRM-12, ORD-04).', now(), now()),
  ('SALES_SPLIT_PROPOSE',           'Đề xuất chia doanh số (ORD-05).', now(), now()),
  ('SALES_SPLIT_APPROVE',           'Duyệt chia doanh số (ORD-05).', now(), now()),
  ('PAYMENT_CONFIRM_CASH',          'Xác nhận thu tiền mặt / thẻ trong ca (PAY-07).', now(), now()),
  ('INSTALLMENT_CREATE',            'Lập kế hoạch trả góp (PAY-05).', now(), now()),
  ('RECEIPT_PRINT',                 'In phiếu thu (PAY-08).', now(), now()),
  ('PAYMENT_VOID_REQUEST',          'Đề nghị hủy phiếu thu (PAY-13).', now(), now()),
  ('PAYMENT_VOID_APPROVE',          'Duyệt hủy phiếu thu (PAY-13).', now(), now()),
  ('DEBT_ADJUST_REQUEST',           'Đề nghị giảm công nợ (PAY-14).', now(), now()),
  ('DEBT_ADJUST_APPROVE',           'Duyệt giảm công nợ (PAY-14).', now(), now()),
  ('REFUND_REQUEST',                'Đề nghị hoàn tiền (PAY-09).', now(), now()),
  ('REFUND_APPROVE',                'Duyệt hoàn tiền (PAY-09).', now(), now()),
  ('REFUND_APPROVE_EXEC',           'Duyệt hoàn tiền trên 2.000.000đ (PAY-09).', now(), now()),
  ('REFUND_PAY',                    'Chi tiền hoàn đã duyệt (PAY-09).', now(), now()),
  ('SHIFT_OPEN_CLOSE',              'Mở / đóng ca thu ngân (PAY-15).', now(), now()),
  ('SHIFT_RECONCILE',               'Đối soát ca thu ngân (PAY-15).', now(), now()),
  ('CREDIT_APPLY',                  'Dùng tiền dư của khách cho đơn mới (PAY-20).', now(), now()),
  ('PACKAGE_CHANGE_REQUEST',        'Tạo yêu cầu thay đổi gói: bảo lưu, chuyển nhượng, nâng cấp... (MEM-05..15).', now(), now()),
  ('PACKAGE_CHANGE_APPROVE',        'Duyệt yêu cầu thay đổi gói (MEM-05..15).', now(), now()),
  ('PACKAGE_CHANGE_APPLY',          'Áp dụng thay đổi gói đã duyệt (MEM-12).', now(), now()),
  ('PACKAGE_RESUME',                'Kích hoạt lại gói đang bảo lưu (MEM-06).', now(), now()),
  ('PACKAGE_EXTEND_APPROVE',        'Duyệt gia hạn gói (MEM-09).', now(), now()),
  ('CHECKIN_PERFORM',               'Check-in hội viên tại quầy (CHK-01, 05, 09).', now(), now()),
  ('CHECKIN_OVERRIDE',              'Cho vào ngoại lệ khi check-in bị chặn (CHK-07).', now(), now()),
  ('CHECKIN_BACKFILL',              'Bổ sung lượt check-in bị sót (CHK-11).', now(), now()),
  ('PT_ASSIGN',                     'Gán / đổi PT phụ trách gói (PTP-03).', now(), now()),
  ('PT_SESSION_ADJUST_REQUEST',     'Đề nghị điều chỉnh số buổi PT (PTP-06).', now(), now()),
  ('PT_SESSION_ADJUST_APPROVE',     'Duyệt điều chỉnh số buổi PT (PTP-06).', now(), now()),
  ('PT_PACKAGE_EXTEND',             'Gia hạn hạn dùng gói PT (PTP-11).', now(), now()),
  ('BOOKING_VIEW',                  'Xem lịch PT (PTB-01).', now(), now()),
  ('BOOKING_CREATE',                'Đặt buổi PT (PTB-02, PTB-13).', now(), now()),
  ('BOOKING_CONFIRM',               'Xác nhận buổi PT đã đặt (PTB-03).', now(), now()),
  ('BOOKING_RESCHEDULE',            'Đổi lịch buổi PT (PTB-04, PTB-15).', now(), now()),
  ('BOOKING_CANCEL',                'Hủy buổi PT (PTB-05).', now(), now()),
  ('BOOKING_CANCEL_BY_PT',          'Hủy buổi do PT bận (PTB-11).', now(), now()),
  ('PT_SESSION_CONFIRM',            'PT xác nhận đã dạy buổi (PTB-10).', now(), now()),
  ('PT_SESSION_OVERRIDE',           'Sửa kết quả buổi PT ngoài luật (PTB-09).', now(), now()),
  ('PT_SCHEDULE_MANAGE',            'Khai và xếp lịch làm việc của PT (STF-03).', now(), now()),
  ('STAFF_MANAGE',                  'Quản lý hồ sơ nhân viên (STF-01, STF-02).', now(), now()),
  ('STAFF_OFFBOARD',                'Cho nhân viên nghỉ việc, thu hồi tài khoản (STF-04).', now(), now()),
  ('REPORT_FINANCE',                'Báo cáo tài chính (RPT-01, RPT-02).', now(), now()),
  ('REPORT_OPERATION',              'Báo cáo vận hành (RPT-03, 05, 06).', now(), now()),
  ('REPORT_SALES',                  'Báo cáo bán hàng (RPT-04, RPT-07).', now(), now()),
  ('REPORT_CONTROL',                'Báo cáo kiểm soát (RPT-08).', now(), now())
ON CONFLICT (code) DO NOTHING;
