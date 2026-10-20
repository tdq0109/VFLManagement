-- QĐ12 (13/10, SRS v2.1 mục 9): luật thời gian Lịch PT là tham số theo CLB, MẶC ĐỊNH theo SRS:
--   PT / lễ tân đặt là xác nhận ngay (RV-T38 = Không)       -> require_confirmation = false
--   check-in từ 30 phút trước giờ tập (RV-T31)              -> checkin_open_minutes = 30
--   ân hạn 15 phút sau giờ bắt đầu (RV-T08)                 -> grace_minutes = 15
--   đổi lịch trong vòng 6 giờ tính là huỷ muộn (RV-T05)     -> reschedule_cutoff_minutes = 360
-- V29 tạo bảng pt_booking_policies nhưng KHÔNG có dòng nào; khi trống backend dùng mặc định cũ
-- (cần xác nhận, mở check-in 60 phút). File này thêm DÒNG CHUNG của tenant với giá trị SRS.
-- Dòng riêng của từng CLB (nếu có) vẫn đè dòng chung; sửa được trên màn Lịch PT.
-- Chạy lại được: đã có dòng chung thì giữ nguyên, không ghi đè.
\set ON_ERROR_STOP on
INSERT INTO pt_booking_policies (tenant_id, branch_id, require_confirmation, checkin_open_minutes,
                                 grace_minutes, reschedule_cutoff_minutes)
SELECT :tenant, NULL, false, 30, 15, 360
 WHERE NOT EXISTS (SELECT 1 FROM pt_booking_policies WHERE tenant_id = :tenant AND branch_id IS NULL);

SELECT coalesce(b.code, '(chung)') AS clb, p.require_confirmation AS can_xac_nhan,
       p.checkin_open_minutes AS mo_checkin_phut, p.grace_minutes AS an_han_phut,
       p.reschedule_cutoff_minutes AS han_doi_lich_phut
  FROM pt_booking_policies p LEFT JOIN branches b ON b.id = p.branch_id
 WHERE p.tenant_id = :tenant ORDER BY b.code NULLS FIRST;
