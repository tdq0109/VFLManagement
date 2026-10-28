-- V39 — QĐ1 (13/10/2026), SRS v2.1 PRD-03 / PAY-02 / BR-37 / AC-020:
-- giá niêm yết CHƯA gồm VAT; VAT (mặc định 8%) được CỘNG khi tính tiền, tính và lưu theo dòng.
--
-- Trước V39 mọi dòng đơn coi đơn giá là giá ĐÃ gồm thuế và tách thuế ra:
--     gross = round(qty × unit_price_gross × (1 − discount_rate), 2) − discount_amount
-- (ck_order_items_7). Từ V39 đơn giá và khoản giảm là tiền CHƯA VAT:
--     net   = round(qty × unit_price_gross × (1 − discount_rate), 2) − discount_amount
--     gross = net + round(net × tax_rate)
--
-- Dòng đã lập giữ nguyên số tiền (đã thu, đã in biên nhận, đã vào báo cáo): đánh dấu
-- price_includes_tax = true và tiếp tục kiểm theo luật cũ. Không đổi tên cột *_gross.
--
-- Giá trong product_versions KHÔNG đổi: màn Sản phẩm đã nhập và hiển thị giá là "chưa VAT".

ALTER TABLE public.order_items
    ADD COLUMN IF NOT EXISTS price_includes_tax boolean NOT NULL DEFAULT true;
-- Cột vừa thêm đã gán true cho mọi dòng cũ; dòng mới mặc định chưa VAT.
ALTER TABLE public.order_items ALTER COLUMN price_includes_tax SET DEFAULT false;

COMMENT ON COLUMN public.order_items.price_includes_tax IS
    'QĐ1/V39: false = unit_price_gross và discount_amount chưa VAT, thuế cộng thêm (net = qty×giá−giảm); '
    'true = dòng lập trước V39, đơn giá đã gồm thuế (gross = qty×giá−giảm).';

ALTER TABLE public.order_items DROP CONSTRAINT IF EXISTS ck_order_items_7;
ALTER TABLE public.order_items ADD CONSTRAINT ck_order_items_7 CHECK (
    CASE WHEN price_includes_tax THEN gross_amount ELSE net_amount END
        = round(quantity::numeric * unit_price_gross * (1 - discount_rate), 2) - discount_amount
);
