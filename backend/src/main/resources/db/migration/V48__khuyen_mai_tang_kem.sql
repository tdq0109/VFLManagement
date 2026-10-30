-- =============================================================================
-- V48 — Khuyến mãi dạng TẶNG KÈM: tặng tháng / tặng buổi / tặng vật phẩm (phản hồi 30/10/2026)
--
--   Trước đây chương trình khuyến mãi chỉ có hai kiểu giảm tiền (percent / amount). Vận hành cần thêm
--   hình thức tặng kèm. Hai cách dùng:
--     • discount_kind = 'gift'      — chỉ tặng kèm, không giảm tiền (discount_value = 0).
--     • percent / amount + quà      — vừa giảm tiền vừa tặng kèm ("giảm 10% tặng 1 tháng").
--
--   Quà được CHỤP xuống dòng đơn lúc lập/sửa hợp đồng (order_items.bonus_months / bonus_sessions /
--   gift_description) — các cột đó đã có và đã được đường kích hoạt gói (hạn dùng), cấp gói (buổi PT
--   tặng vào usage_ledger 'bonus') và bản PDF đọc. Sửa chương trình sau đó KHÔNG đổi hợp đồng đã lập.
--
-- Chỉ thêm cột và nới ràng buộc. Không đổi dữ liệu cũ (mọi chương trình cũ: 0 tháng, 0 buổi, không quà).
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.promotions
    ADD COLUMN gift_months integer DEFAULT 0 NOT NULL,
    ADD COLUMN gift_sessions integer DEFAULT 0 NOT NULL,
    ADD COLUMN gift_item character varying(200);

ALTER TABLE public.promotions DROP CONSTRAINT ck_promotions_kind;
ALTER TABLE public.promotions ADD CONSTRAINT ck_promotions_kind
    CHECK (discount_kind IN ('percent', 'amount', 'gift'));

ALTER TABLE public.promotions DROP CONSTRAINT ck_promotions_value;
ALTER TABLE public.promotions ADD CONSTRAINT ck_promotions_value CHECK (
    (discount_kind = 'percent' AND discount_value > 0 AND discount_value <= 100)
    OR (discount_kind = 'amount' AND discount_value > 0)
    OR (discount_kind = 'gift' AND discount_value = 0));

ALTER TABLE public.promotions ADD CONSTRAINT ck_promotions_gift_range CHECK (
    gift_months >= 0 AND gift_months <= 60
    AND gift_sessions >= 0 AND gift_sessions <= 200
    AND (gift_item IS NULL OR btrim(gift_item) <> ''));

-- Chương trình "chỉ tặng kèm" mà không tặng gì là một chương trình rỗng.
ALTER TABLE public.promotions ADD CONSTRAINT ck_promotions_gift_any CHECK (
    discount_kind <> 'gift' OR gift_months > 0 OR gift_sessions > 0 OR gift_item IS NOT NULL);

COMMENT ON COLUMN public.promotions.discount_kind IS 'percent | amount | gift (V48: chỉ tặng kèm, discount_value = 0).';
COMMENT ON COLUMN public.promotions.gift_months IS 'V48: số tháng tặng thêm vào hạn dùng của mỗi gói hội viên / PT trong phạm vi chương trình (chụp xuống order_items.bonus_months).';
COMMENT ON COLUMN public.promotions.gift_sessions IS 'V48: số buổi PT tặng thêm cho mỗi gói PT trong phạm vi chương trình (chụp xuống order_items.bonus_sessions).';
COMMENT ON COLUMN public.promotions.gift_item IS 'V48: vật phẩm tặng kèm (vd "1 áo VFL + 1 bình nước"), ghi vào order_items.gift_description của dòng gói đầu tiên trong phạm vi.';
