-- V72 — Discount limits by company setting instead of a fixed 30% (rule of 03/12/2026).
--
-- Before: total discount (line cuts + promotions + voucher + manual) was capped at 30% of the
-- list-price total, and a manual discount needed approval above 5% (Sale) / 15% (club manager).
-- Now: anyone applies up to tenants.settings.thamSo.giamGiaTay.tuApToiDa (default 30%) without
-- approval; above that, up to tranTong (default 30%, raised per company), the quote needs an L1 approval. Both
-- values are per company, so the fixed 0.30 in the CHECKs below moves to the application. The
-- DB keeps only what is always true: the discount never exceeds the price.
--
-- discount_approval_requests.requested_rate now holds the TOTAL discount rate of the quote
-- (the number that is compared with the limit), not the manual part alone.

ALTER TABLE public.contract_discounts DROP CONSTRAINT IF EXISTS ck_contract_discounts_cap;
ALTER TABLE public.contract_discounts ADD CONSTRAINT ck_contract_discounts_cap CHECK (
    cap_amount >= 0 AND cap_amount <= base_amount AND discount_amount <= cap_amount);

ALTER TABLE public.contract_discounts DROP CONSTRAINT IF EXISTS ck_contract_discounts_rate;
ALTER TABLE public.contract_discounts ADD CONSTRAINT ck_contract_discounts_rate CHECK (
    effective_rate >= 0 AND effective_rate <= 1);

ALTER TABLE public.discount_approval_requests DROP CONSTRAINT IF EXISTS ck_dar_amounts;
ALTER TABLE public.discount_approval_requests ADD CONSTRAINT ck_dar_amounts CHECK (
    base_amount > 0 AND requested_amount > 0 AND other_discount_amount >= 0
    AND requested_amount + other_discount_amount <= base_amount);

ALTER TABLE public.discount_approval_requests DROP CONSTRAINT IF EXISTS ck_dar_rate;
ALTER TABLE public.discount_approval_requests ADD CONSTRAINT ck_dar_rate CHECK (
    requested_rate > 0 AND requested_rate <= 1);

-- Pending requests that the new rule no longer needs: total discount (manual + other) within the
-- default self-apply limit of 30% (no company has a custom limit yet). Without this they would stay
-- in the approval queue. Cancelled "by" the requester, like a withdrawal (ck_dar_decided needs a
-- decider; ck_dar_four_eyes only applies to approved / rejected).
UPDATE public.discount_approval_requests
   SET status        = 'cancelled',
       decided_by    = requested_by,
       decided_at    = now(),
       decision_note = 'Hạn mức mới (03/12/2026): tổng giảm không quá 30% thì không cần duyệt.',
       updated_at    = now()
 WHERE status = 'pending'
   AND requested_amount + other_discount_amount <= round(base_amount * 0.30);
