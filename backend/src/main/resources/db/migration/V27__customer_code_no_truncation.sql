-- ════════════════════════════════════════════════════════════════════
-- customers.customer_code — không cắt cụt số khi sequence vượt 4 chữ số
-- ════════════════════════════════════════════════════════════════════
--
-- V6 đặt DEFAULT 'CUS-' || lpad(nextval(...)::text, 4, '0'). `lpad` CẮT chuỗi dài hơn độ dài
-- đích, nên khi sequence vượt 9999 mọi giá trị 7397xx đều thành 'CUS-7397': khách thứ hai
-- trở đi đụng unique (tenant_id, customer_code). Trên dữ liệu Supabase điều này xảy ra ngay,
-- vì V6 đẩy sequence lên theo mã cũ 'KH-739775' (bước setval quét mọi tiền tố).
--
-- `to_char` với mẫu 'FM…9990000' giữ tối thiểu 4 chữ số và không bao giờ cắt (đủ 19 chữ số
-- của bigint).

ALTER TABLE public.customers
  ALTER COLUMN customer_code
  SET DEFAULT 'CUS-' || to_char(nextval('public.customer_code_seq'), 'FM9999999999999990000');

-- Chỉ mã 'CUS-<số>' mới có thể trùng với mã sequence sinh ra; mã 'KH-…', 'CUS0012' là chuỗi
-- khác nên không cần tránh. Kéo sequence về ngay trên mã 'CUS-' lớn nhất để mã mới không
-- nhảy lên hàng trăm nghìn vì dữ liệu cũ khác tiền tố.
DO $$
DECLARE max_cus bigint;
BEGIN
  SELECT MAX(substring(customer_code FROM 5)::bigint)
    INTO max_cus
    FROM public.customers
   WHERE customer_code ~ '^CUS-\d{1,18}$';
  IF max_cus IS NULL THEN
    PERFORM setval('public.customer_code_seq', 1, false);
  ELSE
    PERFORM setval('public.customer_code_seq', max_cus, true);
  END IF;
END $$;
