-- =============================================================================
-- V35 — Đợt C (Tiền), 16/10/2026. MỘT file cho mọi thay đổi schema của đợt C.
--
-- Việc 12 PAY-08  biên nhận thu tiền, số theo CLB ............ receipts, receipt_counters
-- Việc 13 PAY-12  công nợ theo đơn / khách ................... view v_cong_no_don
-- Việc 14 PAY-19  thu thừa → yêu cầu hoàn .................... refund_requests (reason_code 'tra_thua')
-- Việc 15 MEM-10/PTP-09/PAY-09 huỷ gói + hoàn có duyệt ........ refund_requests, contracts.terminated_*,
--                                                              membership_change_requests.cancel_initiator,
--                                                              credit_notes.requested_by/source/...
-- Việc 16 ORD-03/PAY-10 trả lượt voucher khi huỷ đơn chưa thu .. voucher_redemptions.reversed_*
-- Việc 17 ORD-01/PAY-02/RV-T25 giảm tay theo hạn mức + duyệt ... discount_approval_requests,
--                                                              contract_discounts: một dòng mỗi NGUỒN
--                                                              (cộng dồn khuyến mại + giảm tay), mã quyền
--                                                              DISCOUNT_MANUAL / _APPROVE_L1 / _APPROVE_L2
-- Việc 18 ORD-02/MEM-01/MEM-02 hợp đồng 8 trạng thái ......... contracts.workflow_status thêm
--                                                              'awaiting_activation' (Chờ kích hoạt) và
--                                                              'terminated' (Đã chấm dứt — CRM-12 khi huỷ gói);
--                                                              chuyển dữ liệu hợp đồng đã ký có gói chưa sống.
--
-- Bảng mới theo đúng mẫu V34: khoá (tenant_id, id), RLS tenant_isolation, trigger
-- tenant_identity_immutable, quyền tường minh cho crm_app (không DELETE).
-- Migration KHÔNG cấp quyền cho vai trò nào (SchemaConformanceIT) — cấp ở tools/srs_vai_tro_quyen.sql.
-- Tham số RV-T25 (hạn mức giảm) và RV-T26b (ngưỡng hoàn cần Ban điều hành) KHÔNG nằm ở đây:
-- chúng là cấu hình công ty, đọc từ tenants.settings.thamSo (mặc định trong ThamSoTien.java).
-- =============================================================================
SET search_path = public, pg_catalog;

-- ─────────────────────────────────────────────────────────────────────────────
-- 0. Mã quyền SRS 8.2 mà V30 cố ý chưa thêm (QĐ2 cũ "bỏ giảm tay"). Họp 15/10 sửa QĐ2: làm
--    giảm tay theo hạn mức như SRS v1.0, nên ba mã này quay lại danh mục. Chỉ từ vựng.
-- ─────────────────────────────────────────────────────────────────────────────
-- Dãy id của permissions có thể tụt sau dữ liệu nạp tay với id tường minh (gặp trên DB mẫu 16/10):
-- kéo dãy lên ít nhất max(id) trước khi thêm. Không bao giờ kéo lùi.
DO $$
DECLARE s text := pg_get_serial_sequence('public.permissions', 'id'); m bigint; v bigint;
BEGIN
  IF s IS NOT NULL THEN
    SELECT COALESCE(max(id), 0) INTO m FROM public.permissions;
    EXECUTE format('SELECT last_value FROM %s', s) INTO v;
    IF m > v THEN PERFORM setval(s, m); END IF;
  END IF;
END $$;
INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('DISCOUNT_MANUAL',     'Nhập giảm giá tay kèm lý do; trong hạn mức vai trò thì áp ngay (ORD-01, RV-T25).', now(), now()),
  ('DISCOUNT_APPROVE_L1', 'Duyệt giảm tay vượt hạn mức Sale, tới hạn mức Quản lý CLB 15% (ORD-01).', now(), now()),
  ('DISCOUNT_APPROVE_L2', 'Duyệt giảm tay vượt 15%, tới trần 30% — Ban điều hành (ORD-01).', now(), now())
ON CONFLICT (code) DO NOTHING;

-- ─────────────────────────────────────────────────────────────────────────────
-- 1. Hợp đồng 8 trạng thái (việc 18) + Đã chấm dứt khi huỷ gói (việc 15)
--
--    workflow_status        FE                 nhãn
--    draft                  bao-gia            Báo giá
--    awaiting_payment       cho-thu-tien /     Chờ thu tiền / Chờ xác minh (suy từ phiếu pending)
--                           cho-xac-minh
--    issued                 da-phat-hanh       Đã phát hành
--    signed                 da-ky              Đã ký
--    awaiting_activation    cho-kich-hoat      Chờ kích hoạt   ← MỚI (lưu, không còn suy ra)
--    completed              da-kich-hoat       Đã kích hoạt    ← đổi nhãn từ "Hiệu lực"
--    void                   da-huy             Đã huỷ (trước phát hành)
--    terminated             da-cham-dut        Đã chấm dứt     ← MỚI (mọi gói của hợp đồng đã huỷ)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE public.contracts ADD COLUMN IF NOT EXISTS terminated_at timestamptz;
ALTER TABLE public.contracts ADD COLUMN IF NOT EXISTS terminated_by bigint;
ALTER TABLE public.contracts ADD COLUMN IF NOT EXISTS termination_reason text;
ALTER TABLE public.contracts ADD CONSTRAINT fk_contracts_terminated_by
  FOREIGN KEY (tenant_id, terminated_by) REFERENCES public.users (tenant_id, id);

ALTER TABLE public.contracts DROP CONSTRAINT IF EXISTS ck_contracts_workflow;
ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_workflow CHECK (workflow_status IN
  ('draft','awaiting_payment','issued','signed','awaiting_activation','completed','void','terminated'));

-- Dời dữ liệu TRƯỚC khi dựng lại ràng buộc cặp: hợp đồng đang 'completed' mà còn gói chưa sống
-- phải bỏ completed_at, nếu không ràng buộc mới (completed ⇔ completed_at) sẽ chặn chính lệnh dời.
--
-- "Gói chưa sống" = 'pending' (chờ đủ điều kiện) hoặc 'scheduled' (đã chốt, chờ tới ngày bắt đầu).
-- Hợp đồng 'signed' CHƯA cấp gói nào giữ nguyên 'signed' (chưa thu đủ / chưa phát hành gói).
-- Mỗi hợp đồng dời đi để lại một dòng nhật ký có giá trị cũ — completed_at bị xoá là dữ liệu,
-- không được mất dấu.
CREATE TEMP TABLE _v35_cho_kich_hoat AS
SELECT c.tenant_id, c.id, c.workflow_status AS cu, c.completed_at, c.completed_by, o.branch_id
  FROM public.contracts c
  JOIN public.orders o ON o.tenant_id = c.tenant_id AND o.id = c.order_id
 WHERE c.workflow_status IN ('signed', 'completed')
   AND EXISTS (SELECT 1 FROM public.order_items oi
                 JOIN public.memberships m ON m.tenant_id = oi.tenant_id AND m.order_item_id = oi.id
                WHERE oi.tenant_id = c.tenant_id AND oi.order_id = c.order_id
                  AND m.status IN ('pending', 'scheduled'));

INSERT INTO public.audit_logs (tenant_id, actor_user_id, branch_id, action, entity_type, entity_id,
                               before_data, after_data, reason, occurred_at)
SELECT t.tenant_id, NULL, t.branch_id, 'V35_CHO_KICH_HOAT', 'Contract', t.id,
       jsonb_build_object('workflowStatus', t.cu, 'completedAt', t.completed_at, 'completedBy', t.completed_by),
       jsonb_build_object('workflowStatus', 'awaiting_activation'),
       'V35 (QĐ10, họp 15/10): hợp đồng đã ký có gói chưa kích hoạt chuyển sang Chờ kích hoạt', now()
  FROM _v35_cho_kich_hoat t;

ALTER TABLE public.contracts DROP CONSTRAINT IF EXISTS ck_contracts_workflow_pair;
UPDATE public.contracts c
   SET workflow_status = 'awaiting_activation', status = 'signed',
       completed_at = NULL, completed_by = NULL, updated_at = now()
  FROM _v35_cho_kich_hoat t
 WHERE c.tenant_id = t.tenant_id AND c.id = t.id;
DROP TABLE _v35_cho_kich_hoat;

-- Cặp (tiến trình, chứng từ). completed_at là mốc "Đã kích hoạt"; hợp đồng chấm dứt sau khi đã
-- kích hoạt giữ lại mốc đó (lịch sử), nên completed_at được phép tồn tại ở 'terminated'.
ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_workflow_pair CHECK (
      (workflow_status NOT IN ('signed','awaiting_activation','completed') OR status = 'signed')
  AND (workflow_status <> 'void' OR status IN ('void','terminated'))
  AND (workflow_status <> 'terminated' OR status = 'terminated')
  AND (workflow_status <> 'completed' OR completed_at IS NOT NULL)
  AND (completed_at IS NULL OR workflow_status IN ('completed','terminated'))
);
ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_terminated CHECK (
  (workflow_status = 'terminated') = (terminated_at IS NOT NULL)
  AND (terminated_at IS NULL OR (termination_reason IS NOT NULL AND btrim(termination_reason) <> ''))
);

-- Bằng chứng ký: giữ NOT VALID như V9 (xem lý do ở V9), chỉ thêm trạng thái mới vào phạm vi.
ALTER TABLE public.contracts DROP CONSTRAINT IF EXISTS ck_contracts_signed_evidence;
ALTER TABLE public.contracts ADD CONSTRAINT ck_contracts_signed_evidence CHECK (
  workflow_status NOT IN ('signed','awaiting_activation','completed')
  OR (signed_at IS NOT NULL AND signature_mode IS NOT NULL AND content_hash IS NOT NULL)
) NOT VALID;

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
 WHERE c.workflow_status IN ('signed','awaiting_activation','completed')
   AND (c.signed_at IS NULL OR c.signature_mode IS NULL OR c.content_hash IS NULL);

COMMENT ON COLUMN public.contracts.workflow_status IS
  'Tiến trình 8 trạng thái (SRS v2.1 ORD-02, QĐ10): draft → awaiting_payment → issued → signed → awaiting_activation → completed (Đã kích hoạt); void (huỷ trước phát hành); terminated (Đã chấm dứt khi mọi gói đã huỷ, CRM-12/MEM-10).';

-- ─────────────────────────────────────────────────────────────────────────────
-- 2. Biên nhận thu tiền (việc 12, PAY-08). Mỗi khoản thu ĐÃ XÁC NHẬN một biên nhận.
--    Số biên nhận: BN-<mã CLB>-<số thứ tự 6 chữ số theo CLB>, ví dụ BN-Q1-000001. Đếm theo CLB
--    (kế hoạch việc 12) nhưng có mã CLB trong số nên vẫn duy nhất trong công ty (PAY-08).
--    Các cột *_snapshot chụp lúc sinh: in lại (bản sao) phải ra đúng con số lần đầu.
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE public.receipt_counters (
    id          bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id   bigint      NOT NULL,
    branch_id   bigint      NOT NULL,
    last_seq    bigint      NOT NULL DEFAULT 0,
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_receipt_counters_seq CHECK (last_seq >= 0),
    CONSTRAINT uq_receipt_counters_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_receipt_counters_branch UNIQUE (tenant_id, branch_id),
    CONSTRAINT fk_receipt_counters_tenant FOREIGN KEY (tenant_id) REFERENCES public.tenants (id),
    CONSTRAINT fk_receipt_counters_branch FOREIGN KEY (tenant_id, branch_id) REFERENCES public.branches (tenant_id, id)
);

CREATE TABLE public.receipts (
    id                     bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id              bigint        NOT NULL,
    branch_id              bigint        NOT NULL,
    payment_id             bigint        NOT NULL,
    order_id               bigint        NOT NULL,
    receipt_no             varchar(40)   NOT NULL,
    seq_no                 bigint        NOT NULL,
    issued_at              timestamptz   NOT NULL DEFAULT now(),
    issued_by              bigint,
    payer_customer_id      bigint,
    payer_name_snapshot    varchar(200),
    method_snapshot        varchar(30)   NOT NULL,
    amount_snapshot        numeric(18,2) NOT NULL,
    net_amount_snapshot    numeric(18,2) NOT NULL,
    tax_amount_snapshot    numeric(18,2) NOT NULL,
    collected_by           bigint        NOT NULL,
    print_count            integer       NOT NULL DEFAULT 0,
    last_printed_at        timestamptz,
    last_printed_by        bigint,
    created_at             timestamptz   NOT NULL DEFAULT now(),
    updated_at             timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_receipts_amounts CHECK (amount_snapshot > 0 AND net_amount_snapshot >= 0 AND tax_amount_snapshot >= 0
                                          AND amount_snapshot = net_amount_snapshot + tax_amount_snapshot),
    CONSTRAINT ck_receipts_method CHECK (method_snapshot IN ('cash','bank_transfer','card','other')),
    CONSTRAINT ck_receipts_seq CHECK (seq_no > 0),
    CONSTRAINT ck_receipts_print CHECK (print_count >= 0 AND ((print_count = 0) = (last_printed_at IS NULL))),
    CONSTRAINT uq_receipts_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_receipts_payment UNIQUE (tenant_id, payment_id),
    CONSTRAINT uq_receipts_no UNIQUE (tenant_id, receipt_no),
    CONSTRAINT uq_receipts_branch_seq UNIQUE (tenant_id, branch_id, seq_no),
    CONSTRAINT fk_receipts_tenant FOREIGN KEY (tenant_id) REFERENCES public.tenants (id),
    CONSTRAINT fk_receipts_branch FOREIGN KEY (tenant_id, branch_id) REFERENCES public.branches (tenant_id, id),
    CONSTRAINT fk_receipts_payment FOREIGN KEY (tenant_id, payment_id) REFERENCES public.payments (tenant_id, id),
    CONSTRAINT fk_receipts_order FOREIGN KEY (tenant_id, order_id) REFERENCES public.orders (tenant_id, id),
    CONSTRAINT fk_receipts_payer FOREIGN KEY (tenant_id, payer_customer_id) REFERENCES public.customers (tenant_id, id),
    CONSTRAINT fk_receipts_issued_by FOREIGN KEY (tenant_id, issued_by) REFERENCES public.users (tenant_id, id),
    CONSTRAINT fk_receipts_collected_by FOREIGN KEY (tenant_id, collected_by) REFERENCES public.users (tenant_id, id),
    CONSTRAINT fk_receipts_printed_by FOREIGN KEY (tenant_id, last_printed_by) REFERENCES public.users (tenant_id, id)
);
CREATE INDEX ix_receipts_order ON public.receipts (tenant_id, order_id);
CREATE INDEX ix_receipts_branch_issued ON public.receipts (tenant_id, branch_id, issued_at DESC);

-- ─────────────────────────────────────────────────────────────────────────────
-- 3. Yêu cầu hoàn tiền (PAY-09; nguồn: huỷ gói MEM-10/PTP-09, thu nhầm, trả thừa PAY-19).
--
--    status DB        FE              nghĩa
--    requested        cho-duyet       chờ Kế toán trưởng
--    chief_approved   cho-bdh-duyet   KTT đã duyệt, số tiền > ngưỡng RV-T26b → chờ Ban điều hành
--    approved         da-duyet        đủ duyệt, chờ chi
--    paid             da-chi          đã chi (phiếu chi / mã giao dịch)
--    rejected         tu-choi         từ chối (có lý do)
--    cancelled        da-huy          người lập rút trước khi duyệt xong
--
--    reason_code: huy_goi (gắn membership_change_request 'cancellation'), thu_nham, tra_thua.
--    Chi tiền: huy_goi / thu_nham → một dòng payments direction='refund' (original_payment_id =
--    khoản thu gốc, cash_session_id = ca đang mở nếu tiền mặt) — đó là "phiếu chi gắn ca", và
--    refund_guard (V0) chặn tổng hoàn vượt phiếu gốc. tra_thua → KHÔNG tạo payments: phần dư
--    chưa từng vào sổ (khoản thu chỉ ghi đúng số còn phải trả), chỉ ghi paid_* + tham chiếu chi.
--    Số tiền do người lập NHẬP (PAY-09 "hệ thống không tự tính"), chỉ kiểm trần.
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE public.refund_requests (
    id                            bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id                     bigint        NOT NULL,
    branch_id                     bigint        NOT NULL,
    order_id                      bigint        NOT NULL,
    original_payment_id           bigint        NOT NULL,
    reason_code                   varchar(20)   NOT NULL,
    membership_change_request_id  bigint,
    membership_id                 bigint,
    amount                        numeric(18,2) NOT NULL,
    method                        varchar(30)   NOT NULL,
    reason                        text          NOT NULL,
    status                        varchar(20)   NOT NULL DEFAULT 'requested',
    exec_required                 boolean       NOT NULL DEFAULT false,
    requested_by                  bigint        NOT NULL,
    requested_at                  timestamptz   NOT NULL DEFAULT now(),
    chief_approved_by             bigint,
    chief_approved_at             timestamptz,
    exec_approved_by              bigint,
    exec_approved_at              timestamptz,
    rejected_by                   bigint,
    rejected_at                   timestamptz,
    decision_note                 text,
    cancelled_at                  timestamptz,
    paid_by                       bigint,
    paid_at                       timestamptz,
    refund_payment_id             bigint,
    cash_session_id               bigint,
    payout_reference              varchar(150),
    payout_account                varchar(200),
    customer_signature_ref        text,
    idempotency_key               varchar(150),
    created_at                    timestamptz   NOT NULL DEFAULT now(),
    updated_at                    timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_rr_reason_code CHECK (reason_code IN ('huy_goi','thu_nham','tra_thua')),
    CONSTRAINT ck_rr_huy_goi CHECK (reason_code <> 'huy_goi' OR membership_change_request_id IS NOT NULL),
    CONSTRAINT ck_rr_amount CHECK (amount > 0),
    CONSTRAINT ck_rr_method CHECK (method IN ('cash','bank_transfer','card','other')),
    CONSTRAINT ck_rr_reason CHECK (btrim(reason) <> ''),
    CONSTRAINT ck_rr_status CHECK (status IN ('requested','chief_approved','approved','paid','rejected','cancelled')),
    -- Không ai tự duyệt (PAY-09, AC-033): người duyệt nào cũng khác người lập.
    CONSTRAINT ck_rr_four_eyes CHECK ((chief_approved_by IS NULL OR chief_approved_by <> requested_by)
                                  AND (exec_approved_by IS NULL OR exec_approved_by <> requested_by)
                                  AND (rejected_by IS NULL OR rejected_by <> requested_by)),
    CONSTRAINT ck_rr_chief CHECK ((chief_approved_by IS NULL) = (chief_approved_at IS NULL)
                              AND (status NOT IN ('chief_approved','approved','paid') OR chief_approved_by IS NOT NULL)),
    CONSTRAINT ck_rr_exec CHECK ((exec_approved_by IS NULL) = (exec_approved_at IS NULL)
                             AND (status NOT IN ('approved','paid') OR NOT exec_required OR exec_approved_by IS NOT NULL)
                             AND (status <> 'chief_approved' OR exec_required)),
    CONSTRAINT ck_rr_rejected CHECK ((status = 'rejected') = (rejected_by IS NOT NULL AND rejected_at IS NOT NULL)
                                 AND (status <> 'rejected' OR (decision_note IS NOT NULL AND btrim(decision_note) <> ''))),
    CONSTRAINT ck_rr_cancelled CHECK ((status = 'cancelled') = (cancelled_at IS NOT NULL)),
    CONSTRAINT ck_rr_paid CHECK ((status = 'paid') = (paid_at IS NOT NULL AND paid_by IS NOT NULL)
                             AND (status <> 'paid' OR reason_code = 'tra_thua' OR refund_payment_id IS NOT NULL)
                             AND (reason_code <> 'tra_thua' OR refund_payment_id IS NULL)),
    CONSTRAINT uq_rr_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_rr_refund_payment UNIQUE (tenant_id, refund_payment_id),
    CONSTRAINT uq_rr_idempotency UNIQUE (tenant_id, idempotency_key),
    CONSTRAINT fk_rr_tenant FOREIGN KEY (tenant_id) REFERENCES public.tenants (id),
    CONSTRAINT fk_rr_branch FOREIGN KEY (tenant_id, branch_id) REFERENCES public.branches (tenant_id, id),
    CONSTRAINT fk_rr_order FOREIGN KEY (tenant_id, order_id) REFERENCES public.orders (tenant_id, id),
    CONSTRAINT fk_rr_original_payment FOREIGN KEY (tenant_id, original_payment_id) REFERENCES public.payments (tenant_id, id),
    CONSTRAINT fk_rr_refund_payment FOREIGN KEY (tenant_id, refund_payment_id) REFERENCES public.payments (tenant_id, id),
    CONSTRAINT fk_rr_change_request FOREIGN KEY (tenant_id, membership_change_request_id)
        REFERENCES public.membership_change_requests (tenant_id, id),
    CONSTRAINT fk_rr_membership FOREIGN KEY (tenant_id, membership_id) REFERENCES public.memberships (tenant_id, id),
    CONSTRAINT fk_rr_session FOREIGN KEY (tenant_id, cash_session_id) REFERENCES public.cash_sessions (tenant_id, id),
    CONSTRAINT fk_rr_requested_by FOREIGN KEY (tenant_id, requested_by) REFERENCES public.users (tenant_id, id),
    CONSTRAINT fk_rr_chief_by FOREIGN KEY (tenant_id, chief_approved_by) REFERENCES public.users (tenant_id, id),
    CONSTRAINT fk_rr_exec_by FOREIGN KEY (tenant_id, exec_approved_by) REFERENCES public.users (tenant_id, id),
    CONSTRAINT fk_rr_rejected_by FOREIGN KEY (tenant_id, rejected_by) REFERENCES public.users (tenant_id, id),
    CONSTRAINT fk_rr_paid_by FOREIGN KEY (tenant_id, paid_by) REFERENCES public.users (tenant_id, id)
);
CREATE INDEX ix_refund_requests_queue ON public.refund_requests (tenant_id, branch_id, status, requested_at);
CREATE INDEX ix_refund_requests_order ON public.refund_requests (tenant_id, order_id);
CREATE INDEX ix_refund_requests_original ON public.refund_requests (tenant_id, original_payment_id);
CREATE INDEX ix_refund_requests_change ON public.refund_requests (tenant_id, membership_change_request_id)
    WHERE membership_change_request_id IS NOT NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- 4. Duyệt giảm tay vượt hạn mức (việc 17, ORD-01).
--    required_level: L1 = Quản lý CLB duyệt (mức ≤ 15%), L2 = Ban điều hành (> 15%, ≤ trần 30%).
--    requested_rate = số giảm tay / tổng giá niêm yết (base_amount) — xem giả định trong PHAN_CONG.
--    pricing_fingerprint: dấu vân tay bảng giá lúc xin duyệt; sửa báo giá làm lệch vân tay thì
--    yêu cầu cũ hết giá trị (ứng dụng huỷ nó và lập yêu cầu mới).
--    status: pending (chờ duyệt) / approved / rejected / cancelled (bị thay hoặc người lập rút).
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE public.discount_approval_requests (
    id                   bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    tenant_id            bigint        NOT NULL,
    branch_id            bigint        NOT NULL,
    order_id             bigint        NOT NULL,
    contract_id          bigint,
    base_amount          numeric(18,2) NOT NULL,
    requested_amount     numeric(18,2) NOT NULL,
    requested_rate       numeric(7,4)  NOT NULL,
    other_discount_amount numeric(18,2) NOT NULL DEFAULT 0,
    required_level       varchar(2)    NOT NULL,
    reason               text          NOT NULL,
    pricing_fingerprint  varchar(128),
    status               varchar(10)   NOT NULL DEFAULT 'pending',
    requested_by         bigint        NOT NULL,
    requested_at         timestamptz   NOT NULL DEFAULT now(),
    decided_by           bigint,
    decided_at           timestamptz,
    decision_note        text,
    created_at           timestamptz   NOT NULL DEFAULT now(),
    updated_at           timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_dar_amounts CHECK (base_amount > 0 AND requested_amount > 0 AND other_discount_amount >= 0
                                     AND requested_amount + other_discount_amount <= round(base_amount * 0.30)),
    CONSTRAINT ck_dar_rate CHECK (requested_rate > 0 AND requested_rate <= 0.30),
    CONSTRAINT ck_dar_level CHECK (required_level IN ('L1','L2')),
    CONSTRAINT ck_dar_reason CHECK (btrim(reason) <> ''),
    CONSTRAINT ck_dar_status CHECK (status IN ('pending','approved','rejected','cancelled')),
    CONSTRAINT ck_dar_decided CHECK (
        (status = 'pending' AND decided_by IS NULL AND decided_at IS NULL)
     OR (status IN ('approved','rejected','cancelled') AND decided_by IS NOT NULL AND decided_at IS NOT NULL)),
    -- Người duyệt khác người lập (ORD-01, 8.1). Rút yêu cầu của chính mình thì được trùng người.
    CONSTRAINT ck_dar_four_eyes CHECK (status NOT IN ('approved','rejected') OR decided_by <> requested_by),
    CONSTRAINT ck_dar_reject_note CHECK (status <> 'rejected' OR (decision_note IS NOT NULL AND btrim(decision_note) <> '')),
    CONSTRAINT uq_dar_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_dar_tenant FOREIGN KEY (tenant_id) REFERENCES public.tenants (id),
    CONSTRAINT fk_dar_branch FOREIGN KEY (tenant_id, branch_id) REFERENCES public.branches (tenant_id, id),
    CONSTRAINT fk_dar_order FOREIGN KEY (tenant_id, order_id) REFERENCES public.orders (tenant_id, id),
    CONSTRAINT fk_dar_contract FOREIGN KEY (tenant_id, contract_id) REFERENCES public.contracts (tenant_id, id),
    CONSTRAINT fk_dar_requested_by FOREIGN KEY (tenant_id, requested_by) REFERENCES public.users (tenant_id, id),
    CONSTRAINT fk_dar_decided_by FOREIGN KEY (tenant_id, decided_by) REFERENCES public.users (tenant_id, id)
);
CREATE UNIQUE INDEX ux_discount_approval_requests_pending ON public.discount_approval_requests (tenant_id, order_id)
    WHERE status = 'pending';
CREATE INDEX ix_discount_approval_requests_queue
    ON public.discount_approval_requests (tenant_id, branch_id, status, required_level, requested_at);
CREATE INDEX ix_discount_approval_requests_order ON public.discount_approval_requests (tenant_id, order_id);

-- Cộng dồn khuyến mại + giảm tay (PAY-02, QĐ2 họp 15/10): mỗi đơn tối đa MỘT dòng mỗi nguồn,
-- thay cho "một nguồn mỗi đơn" (D09). Trần 30% tính trên TỔNG các dòng — ứng dụng kiểm; từng dòng
-- vẫn bị ck_contract_discounts_cap chặn riêng.
DROP INDEX IF EXISTS public.ux_contract_discounts_order;
CREATE UNIQUE INDEX ux_contract_discounts_order_source ON public.contract_discounts (tenant_id, order_id, source);

-- ─────────────────────────────────────────────────────────────────────────────
-- 5. Trả lượt voucher (việc 16, PAY-10/ORD-03): đơn huỷ khi CHƯA có khoản thu xác nhận thì lượt
--    tiêu được đảo. Không xoá dòng tiêu — ghi mốc đảo. Lượt đã đảo không tính vào giới hạn dùng,
--    và mã lẻ đã đảo dùng lại được cho đơn khác (nên chỉ số duy nhất theo voucher bỏ dòng đã đảo).
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE public.voucher_redemptions ADD COLUMN IF NOT EXISTS reversed_at timestamptz;
ALTER TABLE public.voucher_redemptions ADD COLUMN IF NOT EXISTS reversed_by bigint;
ALTER TABLE public.voucher_redemptions ADD COLUMN IF NOT EXISTS reverse_reason text;
ALTER TABLE public.voucher_redemptions ADD CONSTRAINT ck_voucher_redemptions_reversed CHECK (
  (reversed_at IS NULL AND reversed_by IS NULL AND reverse_reason IS NULL)
  OR (reversed_at IS NOT NULL AND reverse_reason IS NOT NULL AND btrim(reverse_reason) <> ''));
ALTER TABLE public.voucher_redemptions ADD CONSTRAINT fk_voucher_redemptions_reversed_by
  FOREIGN KEY (tenant_id, reversed_by) REFERENCES public.users (tenant_id, id);
DROP INDEX IF EXISTS public.ux_voucher_redemptions_voucher;
CREATE UNIQUE INDEX ux_voucher_redemptions_voucher ON public.voucher_redemptions (tenant_id, voucher_id)
    WHERE voucher_id IS NOT NULL AND reversed_at IS NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- 6. Huỷ gói (việc 15, MEM-10/PTP-09): bên khởi xướng (khách / CLB) là đầu vào của MEM-10.
--    Đề xuất giảm công nợ khi huỷ (đóng các kỳ chưa trả, MEM-10 → PAY-14): credit_notes 'draft'
--    ghi người đề xuất + nguồn để PAY-14 duyệt sau (không tự duyệt).
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE public.membership_change_requests ADD COLUMN IF NOT EXISTS cancel_initiator varchar(10);
ALTER TABLE public.membership_change_requests ADD CONSTRAINT ck_mcr_cancel_initiator CHECK (
  cancel_initiator IS NULL OR (request_type = 'cancellation' AND cancel_initiator IN ('customer','club')));

ALTER TABLE public.credit_notes ADD COLUMN IF NOT EXISTS requested_by bigint;
ALTER TABLE public.credit_notes ADD COLUMN IF NOT EXISTS source varchar(20);
ALTER TABLE public.credit_notes ADD COLUMN IF NOT EXISTS membership_change_request_id bigint;
ALTER TABLE public.credit_notes ADD CONSTRAINT ck_credit_notes_source CHECK (
  source IS NULL OR source IN ('manual','huy_goi'));
ALTER TABLE public.credit_notes ADD CONSTRAINT ck_credit_notes_huy_goi CHECK (
  source IS DISTINCT FROM 'huy_goi' OR membership_change_request_id IS NOT NULL);
ALTER TABLE public.credit_notes ADD CONSTRAINT ck_credit_notes_four_eyes CHECK (
  approved_by IS NULL OR requested_by IS NULL OR approved_by <> requested_by);
ALTER TABLE public.credit_notes ADD CONSTRAINT fk_credit_notes_requested_by
  FOREIGN KEY (tenant_id, requested_by) REFERENCES public.users (tenant_id, id);
ALTER TABLE public.credit_notes ADD CONSTRAINT fk_credit_notes_change_request
  FOREIGN KEY (tenant_id, membership_change_request_id) REFERENCES public.membership_change_requests (tenant_id, id);

-- ─────────────────────────────────────────────────────────────────────────────
-- 7. Công nợ theo đơn (việc 13, PAY-12) — đúng công thức SRS:
--      còn phải trả = phải trả − giảm công nợ đã duyệt − (thu đã xác nhận − hoàn ĐÃ CHI lý do thu nhầm)
--    Hoàn do huỷ gói KHÔNG làm tăng còn phải trả (kỳ chưa trả đã đóng khi huỷ). Phiếu hoàn cũ
--    không gắn yêu cầu nào (trước V35) được coi là thu nhầm — giữ nguyên hành vi trừ như trước.
--    Chỉ đơn 'confirmed' mới có công nợ; nháp / huỷ trả 0 với tinh_trang 'khong-tinh'.
--    v_order_balance giữ nguyên (đối soát dòng tiền); màn hình dùng view này.
-- ─────────────────────────────────────────────────────────────────────────────
CREATE VIEW public.v_cong_no_don WITH (security_invoker=true) AS
WITH dong AS (
  SELECT tenant_id, order_id, SUM(gross_amount) AS phai_tra
    FROM public.order_items GROUP BY tenant_id, order_id
), giam AS (
  SELECT cn.tenant_id, cn.order_id, SUM(ci.gross_amount) AS giam
    FROM public.credit_notes cn
    JOIN public.credit_note_items ci ON ci.tenant_id = cn.tenant_id AND ci.credit_note_id = cn.id
   WHERE cn.status = 'issued'
   GROUP BY cn.tenant_id, cn.order_id
), tien AS (
  SELECT p.tenant_id, p.order_id,
         SUM(p.amount) FILTER (WHERE p.direction = 'receipt' AND p.status = 'confirmed') AS da_thu,
         SUM(p.amount) FILTER (WHERE p.direction = 'receipt' AND p.status = 'pending')   AS cho_xac_minh,
         SUM(p.amount) FILTER (WHERE p.direction = 'refund' AND p.status = 'confirmed'
                                 AND COALESCE(rr.reason_code, 'thu_nham') = 'thu_nham') AS hoan_thu_nham,
         SUM(p.amount) FILTER (WHERE p.direction = 'refund' AND p.status = 'confirmed'
                                 AND rr.reason_code = 'huy_goi')                        AS hoan_huy_goi
    FROM public.payments p
    LEFT JOIN public.refund_requests rr ON rr.tenant_id = p.tenant_id AND rr.refund_payment_id = p.id
   GROUP BY p.tenant_id, p.order_id
), so AS (
  SELECT o.tenant_id, o.id AS order_id, o.order_no, o.branch_id, o.customer_id, o.status AS order_status,
         COALESCE(d.phai_tra, 0)      AS phai_tra,
         COALESCE(g.giam, 0)          AS giam_cong_no,
         COALESCE(t.da_thu, 0)        AS da_thu,
         COALESCE(t.hoan_thu_nham, 0) AS hoan_thu_nham,
         COALESCE(t.hoan_huy_goi, 0)  AS hoan_huy_goi,
         COALESCE(t.cho_xac_minh, 0)  AS cho_xac_minh
    FROM public.orders o
    LEFT JOIN dong d  ON d.tenant_id = o.tenant_id AND d.order_id = o.id
    LEFT JOIN giam g  ON g.tenant_id = o.tenant_id AND g.order_id = o.id
    LEFT JOIN tien t  ON t.tenant_id = o.tenant_id AND t.order_id = o.id
)
SELECT so.*,
       so.da_thu - so.hoan_thu_nham AS thu_thuan,
       CASE WHEN so.order_status = 'confirmed'
            THEN so.phai_tra - so.giam_cong_no - (so.da_thu - so.hoan_thu_nham)
            ELSE 0 END AS con_phai_tra,
       CASE WHEN so.order_status <> 'confirmed' THEN 'khong-tinh'
            WHEN so.phai_tra - so.giam_cong_no - (so.da_thu - so.hoan_thu_nham) <= 0 THEN 'da-thu-du'
            WHEN so.da_thu - so.hoan_thu_nham > 0 THEN 'thu-mot-phan'
            ELSE 'chua-thu' END AS tinh_trang
  FROM so;

COMMENT ON VIEW public.v_cong_no_don IS
  'PAY-12 (V35): còn phải trả theo đơn. Âm = thu vượt (lỗi dữ liệu cần đối soát, PAY-19 không cho xảy ra).';

-- ─────────────────────────────────────────────────────────────────────────────
-- 8. RLS + trigger định danh + quyền cho bốn bảng mới (mẫu V34)
-- ─────────────────────────────────────────────────────────────────────────────
DO $$
DECLARE t text;
BEGIN
  FOREACH t IN ARRAY ARRAY['receipt_counters','receipts','refund_requests','discount_approval_requests'] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY', t);
    EXECUTE format($p$CREATE POLICY tenant_isolation ON public.%I
        USING (tenant_id = public.crm_current_tenant_id()
               AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id = tenant_id AND z.status = 'active'))
        WITH CHECK (tenant_id = public.crm_current_tenant_id()
               AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id = tenant_id AND z.status = 'active'))$p$, t);
    EXECUTE format('CREATE TRIGGER tenant_identity_immutable BEFORE UPDATE ON public.%I
        FOR EACH ROW EXECUTE FUNCTION public.crm_guard_identity()', t);
    EXECUTE format('GRANT SELECT, INSERT, UPDATE ON public.%I TO crm_app', t);
    EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE %s TO crm_app', pg_get_serial_sequence('public.' || t, 'id'));
  END LOOP;
END $$;
GRANT SELECT ON public.v_cong_no_don TO crm_app;
