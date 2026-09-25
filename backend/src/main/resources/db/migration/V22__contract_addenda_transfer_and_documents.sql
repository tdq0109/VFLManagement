-- Phụ lục hợp đồng cho CẢ gia hạn lẫn chuyển nhượng, và PDF của phụ lục.
--
-- V9 dựng contract_addenda cho phụ lục GIA HẠN (new_valid_until NOT NULL) nhưng chưa có code
-- nào dùng. Chuyển nhượng không đổi hạn mà đổi NGƯỜI dùng gói, nên:
--   · addendum_type phân biệt hai loại;
--   · new_valid_until chỉ bắt buộc với gia hạn;
--   · chuyển nhượng ghi bên chuyển (người đang dùng) và bên nhận.
-- Mỗi phụ lục sinh từ đúng một yêu cầu thay đổi gói (ux_contract_addenda_change_request, V9).

ALTER TABLE public.contract_addenda
  ADD COLUMN IF NOT EXISTS addendum_type varchar(20) NOT NULL DEFAULT 'extension',
  ADD COLUMN IF NOT EXISTS transferor_customer_id bigint,
  ADD COLUMN IF NOT EXISTS transferee_customer_id bigint,
  ADD COLUMN IF NOT EXISTS terms_snapshot text;

ALTER TABLE public.contract_addenda ALTER COLUMN new_valid_until DROP NOT NULL;

ALTER TABLE public.contract_addenda ADD CONSTRAINT ck_contract_addenda_type CHECK (
  addendum_type IN ('extension', 'transfer'));

-- Gia hạn phải có hạn mới; chuyển nhượng phải có đủ hai bên và khác nhau.
ALTER TABLE public.contract_addenda ADD CONSTRAINT ck_contract_addenda_type_fields CHECK (
  (addendum_type = 'extension' AND new_valid_until IS NOT NULL)
  OR (addendum_type = 'transfer' AND transferor_customer_id IS NOT NULL
      AND transferee_customer_id IS NOT NULL
      AND transferor_customer_id <> transferee_customer_id));

ALTER TABLE public.contract_addenda ADD CONSTRAINT fk_contract_addenda_transferor
  FOREIGN KEY (tenant_id, transferor_customer_id) REFERENCES public.customers (tenant_id, id);
ALTER TABLE public.contract_addenda ADD CONSTRAINT fk_contract_addenda_transferee
  FOREIGN KEY (tenant_id, transferee_customer_id) REFERENCES public.customers (tenant_id, id);

-- ════════════════════════════════════════════════════════════════════
-- PDF của phụ lục nằm cùng bảng với PDF hợp đồng (V18)
-- ════════════════════════════════════════════════════════════════════
--
-- Một hợp đồng có nhiều phụ lục, nên khoá duy nhất (tenant, contract, kind) của V18 chỉ còn
-- áp cho tệp của CHÍNH hợp đồng; tệp phụ lục duy nhất theo (tenant, addendum).
ALTER TABLE public.contract_documents ADD COLUMN IF NOT EXISTS addendum_id bigint;

ALTER TABLE public.contract_documents DROP CONSTRAINT IF EXISTS ck_contract_documents_kind;
ALTER TABLE public.contract_documents ADD CONSTRAINT ck_contract_documents_kind CHECK (
  (kind IN ('issued', 'signed') AND addendum_id IS NULL)
  OR (kind = 'addendum' AND addendum_id IS NOT NULL));

ALTER TABLE public.contract_documents DROP CONSTRAINT IF EXISTS uq_contract_documents_kind;
CREATE UNIQUE INDEX IF NOT EXISTS ux_contract_documents_kind
  ON public.contract_documents (tenant_id, contract_id, kind) WHERE addendum_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_contract_documents_addendum
  ON public.contract_documents (tenant_id, addendum_id) WHERE addendum_id IS NOT NULL;

ALTER TABLE public.contract_documents ADD CONSTRAINT fk_contract_documents_addendum
  FOREIGN KEY (tenant_id, addendum_id) REFERENCES public.contract_addenda (tenant_id, id);
