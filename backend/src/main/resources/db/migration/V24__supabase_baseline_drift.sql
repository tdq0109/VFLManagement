-- Bù phần baseline V0 mà Supabase (DB gốc, không dựng từ V0) chưa bao giờ có.
--
-- Phát hiện 26/09/2026 khi dựng DB local từ pg_dump Supabase rồi chạy V0.1 → V23: Hibernate
-- dừng ở "missing column [old_participant_id] in table [membership_change_requests]". Cột
-- này có trong V0 (và entity MembershipChangeRequest), nhưng không migration nào thêm nó cho
-- DB gốc. Trigger membership_request_lifecycle (V0.1) đọc NEW.old_participant_id, nên trên
-- Supabase mọi lệnh tạo / cập nhật yêu cầu đổi gói sẽ hỏng lúc chạy dù migrate báo thành công.
--
-- Không liên quan nhánh tdq0109; tách khỏi V23 để lịch sử rõ ràng. Idempotent: trên DB dựng
-- từ repo (đã có cột + FK) file này không đổi gì.

ALTER TABLE public.membership_change_requests
    ADD COLUMN IF NOT EXISTS old_participant_id bigint;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint k
                     JOIN pg_attribute a ON a.attrelid = k.conrelid AND a.attnum = ANY (k.conkey)
                    WHERE k.contype = 'f' AND k.conrelid = 'public.membership_change_requests'::regclass
                      AND a.attname = 'old_participant_id') THEN
        ALTER TABLE public.membership_change_requests
            ADD CONSTRAINT membership_change_requests_old_participant_id_fkey
            FOREIGN KEY (old_participant_id) REFERENCES public.membership_participants (id);
    END IF;
END $$;
