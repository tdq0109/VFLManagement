-- V38 — Đợt F việc 26 và 27 (QĐ11, QĐ7 — họp 15/10/2026), 21/10/2026.
--
--   MEM-09 / RV-T39: gia hạn = kéo dài gói đang dùng, BẮT BUỘC chọn lý do trong danh mục:
--     den_bu (CLB đóng cửa / sự cố / lỗi dịch vụ) · cham_soc (chăm sóc khách / tặng) ·
--     mua_them (khách mua thêm ngày — có phí) · khac (ghi rõ).
--   SYS-09 / SYS-15 / JOB-18: trạng thái hồ sơ hội viên tự theo gói — Đang hoạt động / Tạm khoá /
--     Hết hạn. Hồ sơ khách là nguồn định danh (members chỉ giữ mã, CLB chính, trạng thái), nên phần
--     "đồng bộ định danh" không cần cột nào; phần trạng thái làm bằng trigger trên memberships để
--     MỌI đường đổi trạng thái gói (kích hoạt, khoá, mở, hết hạn, huỷ, job) đều đồng bộ trong cùng
--     giao dịch. JOB-18 đối soát hằng đêm vẫn chạy để bắt lệch cũ / ghi tay.
--
-- Chạy lại được.

-- ─────────────────────────────── 1. Lý do gia hạn ───────────────────────────────
ALTER TABLE public.membership_change_requests ADD COLUMN IF NOT EXISTS extension_reason varchar(20);
ALTER TABLE public.membership_change_requests DROP CONSTRAINT IF EXISTS ck_mcr_extension_reason;
ALTER TABLE public.membership_change_requests ADD CONSTRAINT ck_mcr_extension_reason CHECK (
    extension_reason IS NULL
    OR (request_type = 'extension' AND extension_reason IN ('den_bu', 'cham_soc', 'mua_them', 'khac')));

-- ─────────────────────────────── 2. Trạng thái hồ sơ hội viên theo gói ───────────────────────────────
-- active = Đang hoạt động, frozen = Tạm khoá, expired = Hết hạn (Hội viên cũ). blocked / archived là
-- thao tác tay của quản lý, đồng bộ không đụng tới.
ALTER TABLE public.members DROP CONSTRAINT IF EXISTS ck_members_1;
-- NOT VALID: dữ liệu cũ từ Supabase có thể còn trạng thái ngoài miền (V3 chỉ báo cáo, không sửa) —
-- không chặn migration vì chúng; mọi lần ghi mới vẫn bị kiểm.
ALTER TABLE public.members ADD CONSTRAINT ck_members_1
    CHECK (status IN ('active', 'frozen', 'expired', 'blocked', 'archived')) NOT VALID;

CREATE OR REPLACE FUNCTION public.crm_trang_thai_hoi_vien(p_tenant bigint, p_customer bigint)
RETURNS varchar LANGUAGE sql STABLE AS $$
    -- Gói Chờ kích hoạt (vừa "Đổ về MBS") hoặc đã hẹn ngày bắt đầu (gói nối tiếp REN-07) không làm hồ sơ thành Hết hạn.
    SELECT CASE
             WHEN bool_or(m.status IN ('active', 'pending', 'scheduled')) THEN 'active'
             WHEN bool_or(m.status = 'frozen') THEN 'frozen'
             ELSE 'expired'
           END
      FROM public.memberships m
      JOIN public.membership_participants pa ON pa.membership_id = m.id AND pa.tenant_id = m.tenant_id
     WHERE m.tenant_id = p_tenant AND pa.customer_id = p_customer
$$;

CREATE OR REPLACE FUNCTION public.crm_dong_bo_hoi_vien_theo_goi() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.status IS NOT DISTINCT FROM OLD.status THEN
        RETURN NULL;
    END IF;
    UPDATE public.members mb
       SET status = public.crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id), updated_at = now()
     WHERE mb.tenant_id = NEW.tenant_id
       AND mb.status IN ('active', 'frozen', 'expired')
       AND mb.customer_id IN (SELECT pa.customer_id FROM public.membership_participants pa
                               WHERE pa.tenant_id = NEW.tenant_id AND pa.membership_id = NEW.id
                                 AND pa.customer_id IS NOT NULL)
       AND mb.status IS DISTINCT FROM public.crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id);
    RETURN NULL;
END $$;

DROP TRIGGER IF EXISTS tg_memberships_dong_bo_hoi_vien ON public.memberships;
CREATE TRIGGER tg_memberships_dong_bo_hoi_vien
    AFTER UPDATE OF status ON public.memberships
    FOR EACH ROW EXECUTE FUNCTION public.crm_dong_bo_hoi_vien_theo_goi();

-- Người tham gia được gắn SAU khi gói đã có trạng thái (cấp gói, chuyển nhượng): đồng bộ cả lúc thêm.
CREATE OR REPLACE FUNCTION public.crm_dong_bo_hoi_vien_theo_nguoi_dung() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.customer_id IS NULL THEN
        RETURN NULL;
    END IF;
    UPDATE public.members mb
       SET status = public.crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id), updated_at = now()
     WHERE mb.tenant_id = NEW.tenant_id AND mb.customer_id = NEW.customer_id
       AND mb.status IN ('active', 'frozen', 'expired')
       AND mb.status IS DISTINCT FROM public.crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id);
    RETURN NULL;
END $$;

DROP TRIGGER IF EXISTS tg_participants_dong_bo_hoi_vien ON public.membership_participants;
CREATE TRIGGER tg_participants_dong_bo_hoi_vien
    AFTER INSERT ON public.membership_participants
    FOR EACH ROW EXECUTE FUNCTION public.crm_dong_bo_hoi_vien_theo_nguoi_dung();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
        GRANT EXECUTE ON FUNCTION public.crm_trang_thai_hoi_vien(bigint, bigint) TO crm_app;
    END IF;
END $$;

-- ─────────────────────────────── 3. PTB-12: hạn xác nhận lịch PT (tham số theo CLB, QĐ12) ───────────────────────────────
-- Lịch Chờ xác nhận quá số phút này (mặc định 12 giờ) hoặc tới giờ tập thì job tự huỷ, không trừ buổi.
ALTER TABLE public.pt_booking_policies ADD COLUMN IF NOT EXISTS confirm_timeout_minutes integer NOT NULL DEFAULT 720;
ALTER TABLE public.pt_booking_policies DROP CONSTRAINT IF EXISTS ck_ptbp_confirm_timeout;
ALTER TABLE public.pt_booking_policies ADD CONSTRAINT ck_ptbp_confirm_timeout CHECK (confirm_timeout_minutes > 0);

-- Dữ liệu đang có: tính lại một lần (hồ sơ chưa có gói nào giữ nguyên).
UPDATE public.members mb
   SET status = public.crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id), updated_at = now()
 WHERE mb.status IN ('active', 'frozen', 'expired')
   AND EXISTS (SELECT 1 FROM public.membership_participants pa
                WHERE pa.tenant_id = mb.tenant_id AND pa.customer_id = mb.customer_id)
   AND mb.status IS DISTINCT FROM public.crm_trang_thai_hoi_vien(mb.tenant_id, mb.customer_id);
