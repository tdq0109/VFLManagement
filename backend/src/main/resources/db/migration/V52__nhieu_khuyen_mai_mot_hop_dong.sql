-- =============================================================================
-- V52 — Nhiều chương trình khuyến mãi trong một hợp đồng (31/10/2026)
--
-- Trước đây mỗi hợp đồng áp được một chương trình: V35 dựng ux_contract_discounts_order_source
-- (tenant_id, order_id, source) — tối đa một dòng 'program' và một dòng 'manual' mỗi đơn.
--
-- Từ bản này người lập chọn được nhiều chương trình, áp NỐI TIẾP (phần trăm trước, tính trên phần còn
-- lại; rồi số tiền cố định), trần 30% vẫn trên TỔNG. Mỗi chương trình ghi một dòng 'program' riêng (giữ
-- snapshot mã / tên / kiểu / giá trị của chính nó), nên khoá duy nhất thêm promotion_id:
--   * 'program': duy nhất theo (đơn, chương trình) — không ghi một chương trình hai lần;
--   * 'manual' : promotion_id luôn NULL (ck_contract_discounts_manual) → COALESCE về 0, vẫn tối đa một
--                dòng giảm tay mỗi đơn như trước.
-- Ràng buộc từng dòng (ck_contract_discounts_amounts / _cap / _rate) giữ nguyên: mỗi dòng chỉ mang phần
-- giảm của chính nó, phần giảm từng dòng (nếu có) nằm ở dòng chương trình đầu.
-- Chạy lại được.
-- =============================================================================
SET search_path = public, pg_catalog;

CREATE UNIQUE INDEX IF NOT EXISTS ux_contract_discounts_order_source_promotion
    ON public.contract_discounts (tenant_id, order_id, source, COALESCE(promotion_id, 0));

DROP INDEX IF EXISTS public.ux_contract_discounts_order_source;
