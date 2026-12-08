-- V80: promotions can also give extra DAYS, and hand-typed line gifts are stored apart (bug log #12).
--
-- Gift days of a programme are copied onto order_items.bonus_days of every membership / PT / class
-- package line in its scope, the same way gift_months is (V48). The activation path already adds
-- bonus_days to the package validity (HanDungGoi), so nothing else changes.

ALTER TABLE public.promotions
    ADD COLUMN gift_days integer DEFAULT 0 NOT NULL;

ALTER TABLE public.promotions ADD CONSTRAINT ck_promotions_gift_days_range CHECK (gift_days >= 0 AND gift_days <= 366);

ALTER TABLE public.promotions DROP CONSTRAINT ck_promotions_gift_any;
ALTER TABLE public.promotions ADD CONSTRAINT ck_promotions_gift_any CHECK (
    discount_kind <> 'gift' OR gift_months > 0 OR gift_days > 0 OR gift_sessions > 0 OR gift_item IS NOT NULL);

COMMENT ON COLUMN public.promotions.gift_days IS 'V80: số ngày tặng thêm vào hạn dùng của mỗi gói hội viên / PT / lớp trong phạm vi chương trình (chụp xuống order_items.bonus_days).';

-- Gifts typed by hand on a contract line, kept apart from the programme gifts so that editing a draft
-- contract shows what the seller typed (bonus_* = hand-typed + programme, as before).
ALTER TABLE public.order_items
    ADD COLUMN manual_bonus_months integer DEFAULT 0 NOT NULL,
    ADD COLUMN manual_bonus_days integer DEFAULT 0 NOT NULL,
    ADD COLUMN manual_bonus_sessions integer DEFAULT 0 NOT NULL;

ALTER TABLE public.order_items ADD CONSTRAINT ck_order_items_manual_bonus CHECK (
    manual_bonus_months >= 0 AND manual_bonus_days >= 0 AND manual_bonus_sessions >= 0
    AND manual_bonus_months <= bonus_months AND manual_bonus_days <= bonus_days
    AND manual_bonus_sessions <= bonus_sessions);

COMMENT ON COLUMN public.order_items.manual_bonus_months IS 'V80: phần tháng tặng nhập tay trên dòng (đã gồm trong bonus_months).';
COMMENT ON COLUMN public.order_items.manual_bonus_days IS 'V80: phần ngày tặng nhập tay trên dòng (đã gồm trong bonus_days).';
COMMENT ON COLUMN public.order_items.manual_bonus_sessions IS 'V80: phần buổi PT tặng nhập tay trên dòng (đã gồm trong bonus_sessions).';
