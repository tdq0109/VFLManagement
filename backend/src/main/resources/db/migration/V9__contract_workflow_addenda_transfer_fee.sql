-- V9: tiến trình hợp đồng, phụ lục gia hạn, kết quả lệnh idempotent và phí chuyển nhượng.
--
-- Căn cứ: docs/hop-dong-hoi-vien/03-luong-xu-ly.md FL07 (máy trạng thái) và
--         docs/hop-dong-hoi-vien/04-thiet-ke-ky-thuat.md TK05 (dữ liệu và ràng buộc).
--
-- Additive. Không sửa migration đã áp dụng, không DROP cột nào đang có dữ liệu.

SET search_path = public, pg_catalog;

-- ════════════════════════════════════════════════════════════════════
-- 1. contracts — tiến trình tách khỏi trạng thái chứng từ
-- ════════════════════════════════════════════════════════════════════
--
-- FL07: "contracts.status tiếp tục là trạng thái chứng từ draft/signed/terminated/void.
-- Thêm workflow_status cho tiến trình dưới; DB cần ràng buộc cặp trạng thái."
--
-- HAI LỚP TRẠNG THÁI, KHÔNG PHẢI MỘT.
--
--   status          — chứng từ pháp lý: đã ký chưa, còn hiệu lực không.
--   workflow_status — tiến trình vận hành: đang ở bước nào của quy trình bán.
--
-- Gộp chúng lại là cách nhanh nhất để mất một trong hai. Một hợp đồng `signed` có thể đang
-- `signed` (chờ hoàn tất) hoặc `completed` (đã cấp gói) — cùng một chứng từ, hai tình trạng
-- vận hành khác hẳn nhau. Ngược lại `void` là chuyện của chứng từ, không phải của tiến trình.
--
-- Giá trị mặc định 'draft' đúng cho dữ liệu cũ: hợp đồng chưa có tiến trình nào được ghi.

ALTER TABLE public.contracts
  ADD COLUMN IF NOT EXISTS workflow_status varchar(30) NOT NULL DEFAULT 'draft';

ALTER TABLE public.contracts
  ADD COLUMN IF NOT EXISTS content_hash    varchar(64),
  ADD COLUMN IF NOT EXISTS signature_mode  varchar(20),
  ADD COLUMN IF NOT EXISTS signature_ref   text,
  ADD COLUMN IF NOT EXISTS confirmed_at    timestamptz,
  ADD COLUMN IF NOT EXISTS issued_at       timestamptz,
  ADD COLUMN IF NOT EXISTS completed_at    timestamptz,
  ADD COLUMN IF NOT EXISTS completed_by    bigint,
  ADD COLUMN IF NOT EXISTS created_by      bigint,
  ADD COLUMN IF NOT EXISTS updated_by      bigint;

-- Dữ liệu cũ: hợp đồng đã ký trước V9 phải mang workflow khớp, nếu không ràng buộc cặp
-- trạng thái dưới đây sẽ từ chối chính dữ liệu đang có.
UPDATE public.contracts SET workflow_status = 'signed'
 WHERE status = 'signed' AND workflow_status = 'draft';
UPDATE public.contracts SET workflow_status = 'void'
 WHERE status IN ('void', 'terminated') AND workflow_status = 'draft';

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contracts'::regclass AND conname = 'ck_contracts_workflow') THEN
    ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_workflow
      CHECK (workflow_status IN ('draft','awaiting_payment','issued','signed','completed','void'));
  END IF;

  -- Cặp trạng thái phải nhất quán (FL07).
  --
  --   · workflow signed/completed ⇒ chứng từ phải là signed;
  --   · workflow void            ⇒ chứng từ phải là void hoặc terminated;
  --   · completed                ⇒ phải có completed_at.
  --
  -- Không có ràng buộc này thì một lệnh sai đường có thể để lại hợp đồng "đã hoàn tất" mà
  -- chứng từ vẫn là nháp, và không truy vấn nào phát hiện ra.
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contracts'::regclass AND conname = 'ck_contracts_workflow_pair') THEN
    ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_workflow_pair CHECK (
      (workflow_status NOT IN ('signed','completed') OR status = 'signed')
      AND (workflow_status <> 'void' OR status IN ('void','terminated'))
      AND ((workflow_status = 'completed') = (completed_at IS NOT NULL))
    );
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contracts'::regclass AND conname = 'ck_contracts_signature_mode') THEN
    -- D08: ghi LOẠI ký. 'paper' = ký giấy rồi lưu tài liệu tham chiếu; 'on_screen' = ký trên
    -- màn hình, cần thêm signature_ref. KHÔNG có giá trị nào nghĩa là chữ ký số của nhà cung
    -- cấp — phần đó chưa tích hợp và không được giả vờ là đã có.
    ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_signature_mode CHECK (
      signature_mode IS NULL
      OR (signature_mode = 'paper')
      OR (signature_mode = 'on_screen' AND signature_ref IS NOT NULL)
    );
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contracts'::regclass AND conname = 'ck_contracts_signed_evidence') THEN
    -- Đã ký thì phải biết ký kiểu gì và ký vào nội dung nào. content_hash gắn chữ ký với đúng
    -- phiên bản nội dung đã khóa lúc confirm-sale (FN08: "chữ ký gắn đúng content hash").
    --
    -- ════════════════════════════════════════════════════════════════
    -- NOT VALID — và vì sao đây không phải cách né ràng buộc
    -- ════════════════════════════════════════════════════════════════
    --
    -- Bản đầu của V9 thêm ràng buộc này ở dạng thường. Nó chạy xanh trên DB test vì DB test
    -- bắt đầu RỖNG. Trên một database đã có dữ liệu thì nó **abort cả migration**, và đường
    -- đi tới lỗi nằm ngay trong chính file này:
    --
    --   1. `signature_mode` và `content_hash` vừa được THÊM ở trên, nên mọi dòng cũ đều NULL;
    --   2. lệnh UPDATE phía trên đẩy mọi hợp đồng `status = 'signed'` lên
    --      `workflow_status = 'signed'`;
    --   3. ràng buộc này đòi `signed` phải có đủ signature_mode + content_hash.
    --
    -- Tức là chỉ cần production có MỘT hợp đồng đã ký là V9 đổ, và Flyway dừng giữa chuỗi.
    --
    -- Cách sửa KHÔNG được chọn: backfill `signature_mode = 'paper'` và một `content_hash` nào
    -- đó cho dữ liệu cũ. Đó là bịa bằng chứng ký vào một chứng từ pháp lý — content_hash sinh
    -- lúc migration không gắn với nội dung nào đã được ai ký, và 'paper' là một khẳng định về
    -- thế giới thật mà migration không có cơ sở để đưa ra.
    --
    -- NOT VALID nói đúng sự thật: ràng buộc này là CHÍNH SÁCH MỚI. Postgres áp nó cho mọi
    -- INSERT và UPDATE từ đây trở đi — tức là mọi đường ký mới đều bị chặn y như bản cũ —
    -- nhưng không hồi tố khẳng định rằng dữ liệu cũ đã tuân thủ. Hợp đồng ký trước khi hệ
    -- thống biết lưu bằng chứng thì vẫn là đã ký; thiếu sót nằm ở chỗ hệ thống chưa ghi, không
    -- phải ở chỗ chữ ký không có.
    --
    -- Khoảng hở đó KHÔNG được giấu: xem view `contracts_signature_gap` cuối file. Khi nghiệp
    -- vụ đã đối soát xong và view trả 0 dòng thì chạy tay:
    --
    --   ALTER TABLE public.contracts VALIDATE CONSTRAINT ck_contracts_signed_evidence;
    --
    -- Cùng tinh thần với V3: dữ liệu không khớp chính sách mới thì phải ĐẾM ĐƯỢC, không phải
    -- bị ràng buộc từ chối giữa lúc deploy.
    ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_signed_evidence CHECK (
      workflow_status NOT IN ('signed','completed')
      OR (signed_at IS NOT NULL AND signature_mode IS NOT NULL AND content_hash IS NOT NULL)
    ) NOT VALID;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contracts'::regclass AND conname = 'fk_contracts_completed_by') THEN
    ALTER TABLE public.contracts ADD CONSTRAINT fk_contracts_completed_by
      FOREIGN KEY (tenant_id, completed_by) REFERENCES public.users (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contracts'::regclass AND conname = 'fk_contracts_created_by') THEN
    ALTER TABLE public.contracts ADD CONSTRAINT fk_contracts_created_by
      FOREIGN KEY (tenant_id, created_by) REFERENCES public.users (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contracts'::regclass AND conname = 'fk_contracts_updated_by') THEN
    ALTER TABLE public.contracts ADD CONSTRAINT fk_contracts_updated_by
      FOREIGN KEY (tenant_id, updated_by) REFERENCES public.users (tenant_id, id);
  END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_contracts_workflow
  ON public.contracts (tenant_id, workflow_status, created_at DESC);

COMMENT ON COLUMN public.contracts.workflow_status IS
  'Tiến trình vận hành: draft → awaiting_payment → issued → signed → completed, hoặc void. TÁCH khỏi status (chứng từ pháp lý). FL07.';

-- ════════════════════════════════════════════════════════════════════
-- 2. contract_addenda — phụ lục gia hạn
-- ════════════════════════════════════════════════════════════════════
--
-- TK05: "Một contract có nhiều addenda; không phá unique order_id của contracts để nhét phụ
-- lục vào." Bảng riêng chính là cách giữ điều đó.
--
-- `change_request_id` nullable cho tới khi submit: bản nháp phụ lục tồn tại trước khi có yêu
-- cầu thay đổi nào được gửi đi.

CREATE TABLE IF NOT EXISTS public.contract_addenda (
  id            bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id     bigint      NOT NULL,
  addendum_no   varchar(40) NOT NULL,
  contract_id   bigint      NOT NULL,
  membership_id bigint      NOT NULL,

  old_valid_until timestamptz,
  new_valid_until timestamptz NOT NULL,
  reason          text        NOT NULL,

  -- Phí gia hạn: số tiền NHẬP TAY, không phải công thức. fee_order_id trỏ tới đơn thu phí khi
  -- có thu thật; fee = 0 thì KHÔNG dựng payment giả (TK05: "fee=0 không giả tạo payment").
  fee_amount   numeric(18,2) NOT NULL DEFAULT 0,
  fee_reason   text,
  fee_order_id bigint,

  change_request_id bigint,

  workflow_status varchar(20) NOT NULL DEFAULT 'draft',
  document_url    text,
  content_hash    varchar(64),
  signature_mode  varchar(20),
  signature_ref   text,
  signed_at       timestamptz,

  requested_by bigint,
  decided_by   bigint,
  decided_at   timestamptz,
  decision_reason text,
  completed_at timestamptz,

  created_by bigint,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),

  CONSTRAINT ck_contract_addenda_workflow CHECK (
    workflow_status IN ('draft','requested','approved','rejected','signed','completed','void')),

  -- Gia hạn phải ĐẨY hạn ra xa. new ≤ old không phải gia hạn, và nếu lọt xuống đây thì nó
  -- rút ngắn quyền lợi của khách mà không ai gọi tên việc đó.
  CONSTRAINT ck_contract_addenda_forward CHECK (
    old_valid_until IS NULL OR new_valid_until > old_valid_until),

  CONSTRAINT ck_contract_addenda_fee CHECK (
    fee_amount >= 0 AND (fee_amount = 0 OR fee_reason IS NOT NULL)),

  CONSTRAINT ck_contract_addenda_decided CHECK (
    workflow_status NOT IN ('approved','rejected') OR (decided_by IS NOT NULL AND decided_at IS NOT NULL)),

  -- Từ chối phải có lý do (UI04: "Từ chối phải có lý do").
  CONSTRAINT ck_contract_addenda_reject_reason CHECK (
    workflow_status <> 'rejected' OR decision_reason IS NOT NULL),

  CONSTRAINT ck_contract_addenda_signed CHECK (
    workflow_status NOT IN ('signed','completed')
    OR (signed_at IS NOT NULL AND signature_mode IS NOT NULL)),

  CONSTRAINT ck_contract_addenda_completed CHECK (
    (workflow_status = 'completed') = (completed_at IS NOT NULL)),

  CONSTRAINT ck_contract_addenda_signature_mode CHECK (
    signature_mode IS NULL
    OR signature_mode = 'paper'
    OR (signature_mode = 'on_screen' AND signature_ref IS NOT NULL))
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_contract_addenda_tenant_id
  ON public.contract_addenda (tenant_id, id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_contract_addenda_no
  ON public.contract_addenda (tenant_id, addendum_no);
-- Một yêu cầu thay đổi sinh ra ĐÚNG MỘT phụ lục.
CREATE UNIQUE INDEX IF NOT EXISTS ux_contract_addenda_change_request
  ON public.contract_addenda (tenant_id, change_request_id)
  WHERE change_request_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_contract_addenda_contract
  ON public.contract_addenda (tenant_id, contract_id);
CREATE INDEX IF NOT EXISTS ix_contract_addenda_membership
  ON public.contract_addenda (tenant_id, membership_id);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contract_addenda'::regclass AND conname = 'fk_contract_addenda_contract') THEN
    ALTER TABLE public.contract_addenda ADD CONSTRAINT fk_contract_addenda_contract
      FOREIGN KEY (tenant_id, contract_id) REFERENCES public.contracts (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contract_addenda'::regclass AND conname = 'fk_contract_addenda_membership') THEN
    ALTER TABLE public.contract_addenda ADD CONSTRAINT fk_contract_addenda_membership
      FOREIGN KEY (tenant_id, membership_id) REFERENCES public.memberships (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contract_addenda'::regclass AND conname = 'fk_contract_addenda_request') THEN
    ALTER TABLE public.contract_addenda ADD CONSTRAINT fk_contract_addenda_request
      FOREIGN KEY (tenant_id, change_request_id) REFERENCES public.membership_change_requests (tenant_id, id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.contract_addenda'::regclass AND conname = 'fk_contract_addenda_fee_order') THEN
    ALTER TABLE public.contract_addenda ADD CONSTRAINT fk_contract_addenda_fee_order
      FOREIGN KEY (tenant_id, fee_order_id) REFERENCES public.orders (tenant_id, id);
  END IF;
END $$;

COMMENT ON TABLE public.contract_addenda IS
  'Phụ lục gia hạn. Một hợp đồng có nhiều phụ lục; mỗi lần gia hạn giữ old/new valid_until riêng nên lịch sử hạn không bị ghi đè.';

-- ════════════════════════════════════════════════════════════════════
-- 3. operation_requests — kết quả lệnh, để retry trả lại đúng kết quả cũ
-- ════════════════════════════════════════════════════════════════════
--
-- TK05 đề xuất bảng này, TK06 mô tả cách dùng: "cùng key+hash trả resource/result hiện tại
-- được lọc quyền".
--
-- Vì sao cần một bảng riêng thay vì chỉ dựa vào unique index nghiệp vụ: một lệnh như
-- `complete` chạm nhiều bảng (memberships, participants, entitlements, leads, contracts).
-- Không có bản ghi nào trong số đó trả lời được câu "lệnh với key K đã chạy chưa, và kết quả
-- là gì". Unique index chặn ghi trùng; bảng này trả lại KẾT QUẢ, để lần retry thứ hai nhận
-- đúng thứ lần đầu nhận thay vì một lỗi 409 khó hiểu.
--
-- payload_hash phân biệt "retry cùng thao tác" với "khoá bị dùng lại cho nội dung khác".

CREATE TABLE IF NOT EXISTS public.operation_requests (
  id              bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
  tenant_id       bigint       NOT NULL,
  idempotency_key varchar(150) NOT NULL,
  operation       varchar(60)  NOT NULL,
  resource_type   varchar(40),
  resource_id     bigint,
  payload_hash    varchar(64)  NOT NULL,
  -- Kết quả ở dạng gọn, ĐỦ để dựng lại response. KHÔNG lưu nguyên response: nó có thể chứa
  -- dữ liệu tiền và PII mà người retry sau đó không còn quyền xem (TK05).
  result          jsonb        NOT NULL DEFAULT '{}'::jsonb,
  created_by      bigint,
  created_at      timestamptz  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS ux_operation_requests_key
  ON public.operation_requests (tenant_id, operation, idempotency_key);
CREATE UNIQUE INDEX IF NOT EXISTS ux_operation_requests_tenant_id
  ON public.operation_requests (tenant_id, id);

COMMENT ON TABLE public.operation_requests IS
  'Kết quả của lệnh idempotent. Cùng key + cùng payload_hash → trả kết quả cũ; cùng key khác hash → IDEMPOTENCY_CONFLICT. Không lưu nguyên response vì nó có thể chứa tiền/PII vượt quyền người retry.';

-- ════════════════════════════════════════════════════════════════════
-- 4. Phí chuyển nhượng — số tiền NHẬP TAY
-- ════════════════════════════════════════════════════════════════════
--
-- P05 để ngỏ công thức tính phí, nên `TransferApplyHandler` từ chối áp dụng khi tenant có thu
-- phí — đúng ở thời điểm đó, vì bịa một công thức tính tiền là điều tệ hơn việc không chạy.
--
-- Chủ dự án đã chốt: **phí chuyển nhượng được NHẬP VÀO**, không tính bằng công thức. Điều đó
-- gỡ bế tắc mà không cần P05 trả lời phần công thức: người yêu cầu nhập số tiền và lý do,
-- người duyệt nhìn thấy đúng con số đó, và nó được lưu lại như mọi khoản tiền khác.
--
-- Cùng khuôn với giảm giá nhập tay của hợp đồng: có số tiền thì phải có lý do.

ALTER TABLE public.membership_change_requests
  ADD COLUMN IF NOT EXISTS transfer_fee_amount numeric(18,2),
  ADD COLUMN IF NOT EXISTS transfer_fee_reason text;

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.membership_change_requests'::regclass
                   AND conname = 'ck_mcr_transfer_fee') THEN
    ALTER TABLE public.membership_change_requests ADD CONSTRAINT ck_mcr_transfer_fee CHECK (
      transfer_fee_amount IS NULL
      OR (transfer_fee_amount >= 0
          AND (transfer_fee_amount = 0 OR (transfer_fee_reason IS NOT NULL
                                           AND btrim(transfer_fee_reason) <> '')))
    );
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.membership_change_requests'::regclass
                   AND conname = 'ck_mcr_fee_only_transfer') THEN
    -- Phí chuyển nhượng chỉ có nghĩa với yêu cầu chuyển nhượng.
    ALTER TABLE public.membership_change_requests ADD CONSTRAINT ck_mcr_fee_only_transfer CHECK (
      transfer_fee_amount IS NULL OR request_type = 'transfer');
  END IF;
END $$;

COMMENT ON COLUMN public.membership_change_requests.transfer_fee_amount IS
  'Phí chuyển nhượng NHẬP TAY (không phải công thức). NULL = chưa nhập; 0 = miễn phí. Khác 0 bắt buộc có transfer_fee_reason.';

-- ════════════════════════════════════════════════════════════════════
-- 5. RLS và quyền cho bảng mới
-- ════════════════════════════════════════════════════════════════════

DO $$
DECLARE t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['contract_addenda','operation_requests'] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY', t);
    IF NOT EXISTS (SELECT 1 FROM pg_policies
                   WHERE schemaname = 'public' AND tablename = t AND policyname = 'tenant_isolation') THEN
      EXECUTE format(
        'CREATE POLICY tenant_isolation ON public.%I '
        'USING (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active'')) '
        'WITH CHECK (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active''))', t);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_trigger
                   WHERE tgrelid = format('public.%I', t)::regclass AND tgname = 'tenant_identity_immutable') THEN
      EXECUTE format('CREATE TRIGGER tenant_identity_immutable BEFORE UPDATE ON public.%I '
                     'FOR EACH ROW EXECUTE FUNCTION public.crm_guard_identity()', t);
    END IF;
    EXECUTE format('GRANT SELECT, INSERT, UPDATE ON public.%I TO crm_app', t);
  END LOOP;
END $$;

-- operation_requests là sổ kết quả lệnh: ghi một lần, đọc nhiều lần. Sửa được nó nghĩa là
-- sửa được câu trả lời cho một lần retry.
REVOKE UPDATE ON public.operation_requests FROM crm_app;

DO $$
DECLARE r record;
BEGIN
  FOR r IN SELECT pg_get_serial_sequence('public.' || t, 'id') seq
             FROM unnest(ARRAY['contract_addenda','operation_requests']) t LOOP
    IF r.seq IS NOT NULL THEN
      EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE %s TO crm_app', r.seq);
    END IF;
  END LOOP;
END $$;

-- ════════════════════════════════════════════════════════════════════
-- 6. memberships.quota_policy_snapshot — Family chốt chính sách lúc bán
-- ════════════════════════════════════════════════════════════════════
--
-- D13 và §5.2: chính sách quota phải theo cấu hình ProductVersion và **được snapshot**.
-- `max_participants_snapshot` đã có từ V0 nhưng một mình nó không đủ: hai gói cùng 4 người có
-- thể một bên dùng chung quỹ lượt, một bên mỗi người một quỹ.
--
-- Sửa cấu hình sản phẩm sau khi bán KHÔNG được đổi quyền lợi của gói đã cấp, nên giá trị phải
-- nằm trên chính bản ghi membership chứ không phải đọc ngược về product_versions.
--
-- NULL hợp lệ cho dữ liệu cũ và cho gói một người: chỉ gói nhiều người mới bắt buộc có.

ALTER TABLE public.memberships
  ADD COLUMN IF NOT EXISTS quota_policy_snapshot varchar(20);

DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.memberships'::regclass
                   AND conname = 'ck_memberships_quota_policy') THEN
    ALTER TABLE public.memberships ADD CONSTRAINT ck_memberships_quota_policy CHECK (
      quota_policy_snapshot IS NULL OR quota_policy_snapshot IN ('shared','per_person'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint
                 WHERE conrelid = 'public.memberships'::regclass
                   AND conname = 'ck_memberships_family_needs_policy') THEN
    -- Gói nhiều người KHÔNG có chính sách quota là gói không tính đúng được quyền lợi.
    -- Chặn ở DB chứ không chỉ ở service: đây là ràng buộc về ý nghĩa dữ liệu, không phải
    -- một bước kiểm tra có thể quên gọi.
    --
    -- NOT VALID, cùng lý do với `ck_contracts_signed_evidence` ở trên và cùng một cái bẫy:
    -- `max_participants_snapshot` là cột NOT NULL đã có từ V0, còn `quota_policy_snapshot`
    -- vừa được thêm ở migration này nên mọi dòng cũ đều NULL. Trên DB test rỗng không có gì
    -- để vi phạm; trên một database đã bán gói nhiều người thì ràng buộc dạng thường sẽ
    -- abort V9.
    --
    -- Đoán hộ `shared` hay `per_person` cho gói đã bán là quyết định thay nghiệp vụ về việc
    -- khách được dùng bao nhiêu lượt — hai giá trị cho ra hai cách tính quyền lợi khác hẳn
    -- nhau. Để NULL và đếm được (view `memberships_quota_policy_gap` cuối file) thì sai sót
    -- còn nhìn thấy; đoán bừa thì nó biến thành dữ liệu trông như đúng.
    ALTER TABLE public.memberships ADD CONSTRAINT ck_memberships_family_needs_policy CHECK (
      max_participants_snapshot <= 1 OR quota_policy_snapshot IS NOT NULL) NOT VALID;
  END IF;
END $$;

COMMENT ON COLUMN public.memberships.quota_policy_snapshot IS
  'shared = cả Family dùng chung quỹ lượt; per_person = mỗi participant một quỹ. Chụp lúc cấp gói (D13); sửa sản phẩm sau đó không đổi gói đã bán.';

-- ════════════════════════════════════════════════════════════════════
-- Khoảng hở của dữ liệu cũ — đếm được, không giấu
-- ════════════════════════════════════════════════════════════════════
--
-- Hai ràng buộc trong file này được thêm ở dạng NOT VALID vì chúng là CHÍNH SÁCH MỚI, và áp
-- hồi tố lên dữ liệu tạo ra dưới luật cũ là một câu khẳng định sai. Hai view dưới đây là cái
-- giá phải trả cho lựa chọn đó: khoảng hở phải nhìn thấy và đếm được, nếu không NOT VALID chỉ
-- là cách làm migration chạy xanh rồi quên.
--
-- Quy trình đóng từng khoảng hở:
--   1. chạy view, đối soát với hồ sơ giấy / nghiệp vụ;
--   2. cập nhật đúng từng dòng bằng dữ liệu THẬT;
--   3. khi view trả 0 dòng thì VALIDATE ràng buộc (lệnh ghi trong mỗi view).

CREATE OR REPLACE VIEW public.contracts_signature_gap AS
SELECT c.tenant_id,
       c.id            AS contract_id,
       c.contract_no,
       c.status,
       c.workflow_status,
       c.signed_at,
       c.signature_mode,
       c.content_hash
  FROM public.contracts c
 WHERE c.workflow_status IN ('signed','completed')
   AND (c.signed_at IS NULL OR c.signature_mode IS NULL OR c.content_hash IS NULL);

COMMENT ON VIEW public.contracts_signature_gap IS
  'Hợp đồng mang workflow signed/completed nhưng thiếu bằng chứng ký (ký trước khi hệ thống lưu signature_mode/content_hash). Khi view rỗng: ALTER TABLE public.contracts VALIDATE CONSTRAINT ck_contracts_signed_evidence;';

CREATE OR REPLACE VIEW public.memberships_quota_policy_gap AS
SELECT m.tenant_id,
       m.id AS membership_id,
       m.max_participants_snapshot,
       m.quota_policy_snapshot
  FROM public.memberships m
 WHERE m.max_participants_snapshot > 1
   AND m.quota_policy_snapshot IS NULL;

COMMENT ON VIEW public.memberships_quota_policy_gap IS
  'Gói nhiều người bán trước V9, chưa chụp chính sách quota. Phải điền shared/per_person theo nghiệp vụ THẬT, không đoán. Khi view rỗng: ALTER TABLE public.memberships VALIDATE CONSTRAINT ck_memberships_family_needs_policy;';
