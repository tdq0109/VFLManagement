-- =============================================================================
-- V85 — The person who raised a manual-discount approval request may now approve or reject it
-- (decision of 14/12/2026). The four-eyes check is dropped; self-decisions are written to audit_logs
-- (DISCOUNT_APPROVE / DISCOUNT_REJECT with "selfDecision": true) so they can be reviewed later.
-- Only discount requests change: refunds and receipt voids keep their four-eyes rules.
-- =============================================================================
SET search_path = public, pg_catalog;

ALTER TABLE public.discount_approval_requests DROP CONSTRAINT IF EXISTS ck_dar_four_eyes;
