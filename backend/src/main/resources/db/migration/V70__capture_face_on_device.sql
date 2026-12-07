-- V70 — Chụp khuôn mặt bằng chính máy (Hikvision DS-K1T670 qua ISUP 5.0).
-- Lệnh capture_face: CRM chưa có ảnh (photo NULL); máy chụp, bridge gửi ảnh về. Thành công thì CRM đổi dòng lệnh thành
-- upsert_person đã xong kèm ảnh đó (luồng rút đồng ý / đẩy hồ sơ dùng lại không đổi).
-- Số V70: V63–V69 đã dành cho các nhánh Nhân sự / hội viên đang làm song song.

ALTER TABLE public.face_device_commands DROP CONSTRAINT IF EXISTS ck_face_device_commands_cmd;
ALTER TABLE public.face_device_commands ADD CONSTRAINT ck_face_device_commands_cmd
    CHECK ((command = 'upsert_person' AND photo IS NOT NULL)
        OR (command = 'delete_person' AND photo IS NULL)
        OR (command = 'capture_face' AND photo IS NULL));
