-- V0.1: SECTION B of CRM_Phase_1_v2_migration.sql, extracted verbatim (BE-13).
--
-- The migration file's own header says a fresh v2 database is built by exporting the DBML
-- and then running ONLY SECTION B. V0 is that export; this is SECTION B.
--
-- It supplies the supplemental constraints, the RLS policies, the crm_app runtime role and
-- the crm_* helper functions (crm_assert_request_applicable, crm_record_free_activation_win,
-- the membership_request_lifecycle trigger) that BE-10A probes for at runtime.
--
-- Extracted, not rewritten: there is one source for these objects and it is the design SQL.
-- Regenerate with tools/extract_section_b.py if the design file changes.

SET search_path = public, pg_catalog;

-- SECTION B: supplemental constraints, RLS and views for BOTH upgrade and fresh v2.
-- Fresh install: execute from this marker through END SECTION B inside BEGIN/COMMIT.
CREATE EXTENSION IF NOT EXISTS btree_gist;
-- Bootstrap tenant only; operational tenant_id columns deliberately have NO default.
--
-- ════════════════════════════════════════════════════════════════════
-- Sửa 23/09 — bản cũ KHÔNG chạy được trên database đã có dữ liệu
-- ════════════════════════════════════════════════════════════════════
--
-- Bản cũ:
--     INSERT INTO public.tenants(code,name) VALUES ('vfl','VFL') ON CONFLICT (code) DO NOTHING;
--
-- Nó đổ ngay trên database production, và hỏng theo HAI cách khác nhau:
--
--  1. Chỉ liệt kê `code` và `name`, phần còn lại trông cậy vào DEFAULT của cột. Schema
--     production do Hibernate `ddl-auto` sinh ra, không phải do V0 — mà Hibernate đặt
--     NOT NULL nhưng KHÔNG đặt DEFAULT. Kết quả: "null value in column created_at violates
--     not-null constraint", và cả V0.1 dừng ở dòng này.
--
--  2. `ON CONFLICT (code)` chỉ né được khi trùng ĐÚNG chuỗi 'vfl'. Tenant đang có ở
--     production mang code 'VFL' (viết hoa), nên câu lệnh không coi là trùng và sẽ tạo
--     THÊM một tenant thứ hai. Một tenant lạ trong hệ thống nhiều tenant là thứ tệ hơn
--     hẳn một lỗi migration: nó không báo gì cả.
--
-- Bản mới chỉ mồi khi bảng RỖNG — đúng nghĩa "bootstrap tenant only" mà dòng chú thích
-- gốc nói — và ghi đủ mọi cột NOT NULL nên không phụ thuộc DEFAULT có tồn tại hay không.
--
-- Đây là chỗ DUY NHẤT trong 1065 dòng của V0.1 cần sửa: phần còn lại áp sạch lên bản sao
-- production, đã đo bằng một lần chạy trọn file.
--
-- Chú thích đầu file nói "extracted verbatim … regenerate with tools/extract_section_b.py".
-- Script đó KHÔNG tồn tại trong repo, nên không có đường tái sinh nào ghi đè mất sửa đổi
-- này. Nếu sau này dựng lại script ấy thì phải mang theo thay đổi ở đây.
INSERT INTO public.tenants(code, name, status, timezone, currency, settings, created_at, updated_at)
SELECT 'vfl', 'VFL', 'active', 'Asia/Ho_Chi_Minh', 'VND', '{}'::jsonb, now(), now()
 WHERE NOT EXISTS (SELECT 1 FROM public.tenants);


DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.bookings'::regclass AND conname='ck_booking_positive_cycle') THEN ALTER TABLE public.bookings ADD CONSTRAINT ck_booking_positive_cycle CHECK (consumption_cycle > 0); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.usage_ledger'::regclass AND conname='ck_usage_booking_cycle') THEN ALTER TABLE public.usage_ledger ADD CONSTRAINT ck_usage_booking_cycle CHECK (entry_type <> 'consume' OR booking_id IS NULL
         OR (booking_cycle IS NOT NULL AND booking_cycle > 0)); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.usage_ledger'::regclass AND conname='ck_usage_consume_source') THEN ALTER TABLE public.usage_ledger ADD CONSTRAINT ck_usage_consume_source CHECK (entry_type <> 'consume'
         OR ((booking_id IS NOT NULL)::integer + (access_visit_id IS NOT NULL)::integer = 1)); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.usage_ledger'::regclass AND conname='ck_usage_not_self_reversal') THEN ALTER TABLE public.usage_ledger ADD CONSTRAINT ck_usage_not_self_reversal CHECK (reverses_entry_id IS NULL OR reverses_entry_id <> id); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.staff_earnings'::regclass AND conname='ck_earning_not_self_reversal') THEN ALTER TABLE public.staff_earnings ADD CONSTRAINT ck_earning_not_self_reversal CHECK (reverses_earning_id IS NULL OR reverses_earning_id <> id); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.payroll_payments'::regclass AND conname='ck_payroll_not_self_reversal') THEN ALTER TABLE public.payroll_payments ADD CONSTRAINT ck_payroll_not_self_reversal CHECK (reverses_payment_id IS NULL OR reverses_payment_id <> id); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.memberships'::regclass AND conname='ck_membership_active_dates') THEN ALTER TABLE public.memberships ADD CONSTRAINT ck_membership_active_dates CHECK (status NOT IN ('active','frozen','expired','exhausted')
         OR (activated_at IS NOT NULL AND valid_from IS NOT NULL AND valid_until IS NOT NULL)); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.memberships'::regclass AND conname='ck_membership_snapshot_limits') THEN ALTER TABLE public.memberships ADD CONSTRAINT ck_membership_snapshot_limits CHECK ((max_freeze_count_snapshot IS NULL OR max_freeze_count_snapshot >= 0)
     AND (max_freeze_days_snapshot IS NULL OR max_freeze_days_snapshot >= 0)
     AND instance_no > 0); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.payments'::regclass AND conname='ck_payment_confirmed_metadata') THEN ALTER TABLE public.payments ADD CONSTRAINT ck_payment_confirmed_metadata CHECK (status <> 'confirmed' OR (confirmed_at IS NOT NULL AND confirmed_by IS NOT NULL)); END IF; END $$;

DO $$ BEGIN IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='public.sessions'::regclass AND conname='ck_series_occurrence_pair') THEN ALTER TABLE public.sessions ADD CONSTRAINT ck_series_occurrence_pair CHECK ((series_id IS NULL) = (series_occurrence_at IS NULL)); END IF; END $$;

CREATE UNIQUE INDEX uq_entitlement_shared ON public.membership_entitlements(tenant_id, membership_id, service_type_id, usage_kind) WHERE participant_id IS NULL;

CREATE UNIQUE INDEX uq_entitlement_person ON public.membership_entitlements(tenant_id, membership_id, participant_id, service_type_id, usage_kind) WHERE participant_id IS NOT NULL;

CREATE UNIQUE INDEX uq_access_open_customer ON public.access_visits(tenant_id, branch_id, customer_id) WHERE checked_out_at IS NULL AND customer_id IS NOT NULL;

CREATE UNIQUE INDEX uq_access_open_bearer ON public.access_visits(tenant_id, branch_id, participant_id) WHERE checked_out_at IS NULL AND customer_id IS NULL;

CREATE UNIQUE INDEX uq_employee_open_attendance ON public.employee_attendance(tenant_id, employee_id) WHERE clock_out_at IS NULL AND approval_status <> 'rejected';

CREATE UNIQUE INDEX uq_usage_booking_cycle ON public.usage_ledger(tenant_id, booking_id, booking_cycle) WHERE entry_type = 'consume' AND booking_id IS NOT NULL;

CREATE UNIQUE INDEX uq_usage_access ON public.usage_ledger(tenant_id, access_visit_id) WHERE entry_type = 'consume' AND access_visit_id IS NOT NULL;

CREATE UNIQUE INDEX uq_usage_initial_grant ON public.usage_ledger(tenant_id, entitlement_id) WHERE entry_type = 'grant';

CREATE UNIQUE INDEX uq_target_club ON public.kpi_targets(tenant_id, branch_id, metric_code, basis, target_kind, period_start, period_end) WHERE scope = 'club';

CREATE UNIQUE INDEX uq_target_team ON public.kpi_targets(tenant_id, branch_id, team_role_id, metric_code, basis, target_kind, period_start, period_end) WHERE scope = 'team';

CREATE UNIQUE INDEX uq_target_employee ON public.kpi_targets(tenant_id, branch_id, employee_id, metric_code, basis, target_kind, period_start, period_end) WHERE scope = 'employee';

ALTER TABLE public.customer_care_assignments ADD CONSTRAINT ex_customer_care_period
 EXCLUDE USING gist (tenant_id WITH =, customer_branch_id WITH =, tstzrange(valid_from,valid_until,'[)') WITH &&);
ALTER TABLE public.lead_owner_history ADD CONSTRAINT ex_lead_owner_period
 EXCLUDE USING gist (tenant_id WITH =, lead_id WITH =, tstzrange(valid_from,valid_until,'[)') WITH &&);
ALTER TABLE public.employee_shifts ADD CONSTRAINT ex_employee_shift_period
 EXCLUDE USING gist (tenant_id WITH =, employee_id WITH =, tstzrange(starts_at,ends_at,'[)') WITH &&)
 WHERE (status <> 'cancelled');
CREATE UNIQUE INDEX uq_open_renewal ON public.leads(tenant_id,source_membership_id,opportunity_type)
 WHERE source_membership_id IS NOT NULL AND stage NOT IN ('won','lost');
CREATE UNIQUE INDEX uq_open_membership_request ON public.membership_change_requests(tenant_id,membership_id)
 WHERE status IN ('requested','approved');


-- Core SQL invariants. Business commands still run in Spring @Transactional services.
CREATE FUNCTION public.crm_current_tenant_id() RETURNS bigint
LANGUAGE sql STABLE PARALLEL SAFE
SET search_path = pg_catalog
AS $$ SELECT NULLIF(current_setting('crm.tenant_id',true),'')::bigint $$;
REVOKE ALL ON FUNCTION public.crm_current_tenant_id() FROM PUBLIC;
CREATE FUNCTION public.crm_current_user_id() RETURNS bigint
LANGUAGE sql STABLE PARALLEL SAFE SET search_path=pg_catalog
AS $$ SELECT NULLIF(current_setting('crm.user_id',true),'')::bigint $$;
REVOKE ALL ON FUNCTION public.crm_current_user_id() FROM PUBLIC;

-- NOLOGIN group; provision login separately. Refuse an unsafe pre-existing role.
DO $$ BEGIN
 IF NOT EXISTS(SELECT 1 FROM pg_roles WHERE rolname='crm_app') THEN
   CREATE ROLE crm_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS;
 ELSIF EXISTS(SELECT 1 FROM pg_roles WHERE rolname='crm_app' AND (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb OR rolcanlogin)) THEN
   RAISE EXCEPTION 'crm_app must be a safe NOLOGIN runtime group';
 END IF;
END $$;
GRANT USAGE ON SCHEMA public TO crm_app;
GRANT EXECUTE ON FUNCTION public.crm_current_tenant_id() TO crm_app;
GRANT EXECUTE ON FUNCTION public.crm_current_user_id() TO crm_app;

CREATE FUNCTION public.crm_guard_identity() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$ BEGIN
 IF NEW.tenant_id IS DISTINCT FROM OLD.tenant_id OR NEW.id IS DISTINCT FROM OLD.id THEN
   RAISE EXCEPTION 'Entity tenant and id are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.crm_guard_identity() FROM PUBLIC;

CREATE FUNCTION public.crm_guard_customer_context() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE l public.leads%ROWTYPE; a public.lead_activities%ROWTYPE;
BEGIN
 IF NEW.lead_id IS NOT NULL THEN
   SELECT * INTO l FROM public.leads WHERE tenant_id=NEW.tenant_id AND id=NEW.lead_id;
   IF NOT FOUND OR l.customer_id<>NEW.customer_id OR l.branch_id<>NEW.branch_id THEN
     RAISE EXCEPTION 'Lead/customer/branch mismatch' USING ERRCODE='23514';
   END IF;
 END IF;
 IF TG_TABLE_NAME='consultation_appointments' THEN
   IF NEW.space_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM public.spaces s
     WHERE s.tenant_id=NEW.tenant_id AND s.id=NEW.space_id AND s.branch_id=NEW.branch_id) THEN
     RAISE EXCEPTION 'Appointment space/branch mismatch' USING ERRCODE='23514';
   END IF;
   IF NEW.activity_id IS NOT NULL THEN
     SELECT * INTO a FROM public.lead_activities WHERE tenant_id=NEW.tenant_id AND id=NEW.activity_id;
     IF NOT FOUND OR a.customer_id<>NEW.customer_id OR a.branch_id<>NEW.branch_id
       OR (a.lead_id IS NOT NULL AND a.lead_id IS DISTINCT FROM NEW.lead_id) THEN
       RAISE EXCEPTION 'Appointment/activity mismatch' USING ERRCODE='23514';
     END IF;
   END IF;
 END IF;
 RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.crm_guard_customer_context() FROM PUBLIC;
CREATE TRIGGER activity_context BEFORE INSERT OR UPDATE ON public.lead_activities
 FOR EACH ROW EXECUTE FUNCTION public.crm_guard_customer_context();
CREATE TRIGGER appointment_context BEFORE INSERT OR UPDATE ON public.consultation_appointments
 FOR EACH ROW EXECUTE FUNCTION public.crm_guard_customer_context();

-- Caller locks lead (if linked), then order, confirms receipt/allocations and calls in SAME transaction.
-- Function resolves FIRST qualifying receipt across the opportunity, not just caller payment.
-- Service must lock the same lead before changing its orders/payments to serialize concurrent wins.
CREATE FUNCTION public.crm_record_first_collection_win(p_payment_id bigint,p_actor_id bigint)
RETURNS boolean LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE o public.orders%ROWTYPE; l public.leads%ROWTYPE; first_payment record; tid bigint;
BEGIN
 tid:=public.crm_current_tenant_id();
 IF tid IS NULL THEN RAISE EXCEPTION 'Tenant context required' USING ERRCODE='42501'; END IF;
 IF p_actor_id IS DISTINCT FROM public.crm_current_user_id() OR p_actor_id IS NULL THEN
   RAISE EXCEPTION 'Actor must match trusted authenticated context' USING ERRCODE='42501';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM public.users WHERE tenant_id=tid AND id=p_actor_id AND is_active) THEN
   RAISE EXCEPTION 'Invalid actor' USING ERRCODE='42501';
 END IF;
 SELECT ord.* INTO o FROM public.orders ord JOIN public.payments p
   ON p.tenant_id=ord.tenant_id AND p.order_id=ord.id
   WHERE p.tenant_id=tid AND p.id=p_payment_id AND p.status='confirmed'
     AND p.direction='receipt' AND ord.status='confirmed';
 IF NOT FOUND THEN RAISE EXCEPTION 'Confirmed receipt and confirmed order required' USING ERRCODE='23514'; END IF;
 IF o.lead_id IS NULL THEN RETURN false; END IF;
 SELECT * INTO l FROM public.leads WHERE tenant_id=tid AND id=o.lead_id FOR UPDATE;
 IF NOT FOUND OR l.customer_id IS DISTINCT FROM o.customer_id OR l.branch_id<>o.branch_id THEN
   RAISE EXCEPTION 'Order/lead customer or branch mismatch' USING ERRCODE='23514';
 END IF;
 IF l.stage='won' OR l.won_at IS NOT NULL THEN RETURN false; END IF;
 SELECT p.id,p.order_id,p.confirmed_at INTO first_payment FROM public.payments p
 JOIN public.orders ord ON ord.tenant_id=p.tenant_id AND ord.id=p.order_id
 WHERE p.tenant_id=tid AND ord.lead_id=l.id AND ord.status='confirmed'
   AND p.status='confirmed' AND p.direction='receipt'
 ORDER BY p.confirmed_at,p.id LIMIT 1;
 INSERT INTO public.lead_stage_history(tenant_id,lead_id,from_stage,to_stage,changed_by,changed_at,reason,payment_id,order_id,idempotency_key)
 VALUES(tid,l.id,l.stage,'won',p_actor_id,first_payment.confirmed_at,'First confirmed collection',first_payment.id,first_payment.order_id,'first-collection-win:'||l.id);
 UPDATE public.leads SET stage='won',closed_at=first_payment.confirmed_at,won_at=first_payment.confirmed_at,
   won_payment_id=first_payment.id,won_order_id=first_payment.order_id,lost_reason=NULL,updated_at=now()
 WHERE tenant_id=tid AND id=l.id;
 RETURN true;
END $$;
REVOKE ALL ON FUNCTION public.crm_record_first_collection_win(bigint,bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.crm_record_first_collection_win(bigint,bigint) TO crm_app;

CREATE FUNCTION public.crm_guard_membership_request() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE m public.memberships%ROWTYPE; c public.membership_changes%ROWTYPE; expected_type text;
BEGIN
 IF TG_OP='INSERT' AND NEW.requested_by IS DISTINCT FROM public.crm_current_user_id() THEN
   RAISE EXCEPTION 'Requester must match trusted authenticated context' USING ERRCODE='42501';
 END IF;
 IF TG_OP='INSERT' AND NEW.status<>'requested' THEN
   RAISE EXCEPTION 'New request must be requested' USING ERRCODE='23514';
 END IF;
 IF TG_OP='UPDATE' THEN
   IF NEW.status IN ('approved','rejected') AND NEW.status IS DISTINCT FROM OLD.status
     AND NEW.decided_by IS DISTINCT FROM public.crm_current_user_id() THEN
     RAISE EXCEPTION 'Decision actor must match trusted authenticated context' USING ERRCODE='42501';
   END IF;
   IF OLD.status IN ('applied','rejected','cancelled') AND NEW IS DISTINCT FROM OLD THEN
     RAISE EXCEPTION 'Terminal request immutable; create a new request' USING ERRCODE='23514';
   END IF;
   IF OLD.status='requested' AND NEW.status NOT IN ('requested','approved','rejected','cancelled')
     OR OLD.status='approved' AND NEW.status NOT IN ('approved','applied','cancelled') THEN
     RAISE EXCEPTION 'Invalid request transition' USING ERRCODE='23514';
   END IF;
   IF ROW(NEW.membership_id,NEW.request_type,NEW.requested_by,NEW.requested_at,NEW.effective_at,
       NEW.expected_membership_updated_at,NEW.reason,NEW.new_customer_id,NEW.old_participant_id,NEW.target_product_version_id,NEW.replacement_membership_id,
       NEW.related_order_item_id,NEW.proposed_valid_until,NEW.proposal,NEW.idempotency_key)
      IS DISTINCT FROM ROW(OLD.membership_id,OLD.request_type,OLD.requested_by,OLD.requested_at,OLD.effective_at,
       OLD.expected_membership_updated_at,OLD.reason,OLD.new_customer_id,OLD.old_participant_id,OLD.target_product_version_id,OLD.replacement_membership_id,
       OLD.related_order_item_id,OLD.proposed_valid_until,OLD.proposal,OLD.idempotency_key) THEN
     RAISE EXCEPTION 'Submitted proposal immutable; cancel and resubmit' USING ERRCODE='23514';
   END IF;
   IF OLD.status='approved' AND ROW(NEW.decided_by,NEW.decided_at,NEW.decision_reason)
      IS DISTINCT FROM ROW(OLD.decided_by,OLD.decided_at,OLD.decision_reason) THEN
     RAISE EXCEPTION 'Approval evidence immutable' USING ERRCODE='23514';
   END IF;
 END IF;
 SELECT * INTO m FROM public.memberships WHERE tenant_id=NEW.tenant_id AND id=NEW.membership_id FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Membership unavailable' USING ERRCODE='23514'; END IF;
 IF NEW.old_participant_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM public.membership_participants p
   WHERE p.tenant_id=NEW.tenant_id AND p.id=NEW.old_participant_id AND p.membership_id=NEW.membership_id) THEN
   RAISE EXCEPTION 'Source participant does not belong to requested membership' USING ERRCODE='23514';
 END IF;
 IF NEW.status='approved' AND (TG_OP='INSERT' OR OLD.status<>'approved')
   AND m.updated_at IS DISTINCT FROM NEW.expected_membership_updated_at THEN
   RAISE EXCEPTION 'Membership changed since request; review new proposal' USING ERRCODE='40001';
 END IF;
 IF NEW.request_type='free_activation' AND NOT EXISTS(SELECT 1 FROM public.order_items i
   JOIN public.orders o ON o.tenant_id=i.tenant_id AND o.id=i.order_id
   WHERE i.tenant_id=m.tenant_id AND i.id=m.order_item_id AND i.gross_amount=0 AND o.status='confirmed') THEN
   RAISE EXCEPTION 'Free activation requires a zero-value line on confirmed order' USING ERRCODE='23514';
 END IF;
 IF NEW.status='applied' THEN
   SELECT * INTO c FROM public.membership_changes WHERE tenant_id=NEW.tenant_id AND id=NEW.applied_change_id;
   expected_type:=CASE WHEN NEW.request_type='free_activation' THEN 'activation' ELSE NEW.request_type END;
   IF NOT FOUND OR c.membership_id<>NEW.membership_id OR c.change_type<>expected_type
     OR c.approved_by<>NEW.decided_by OR c.applied_at IS DISTINCT FROM NEW.applied_at
     OR NEW.effective_at>NEW.applied_at THEN
     RAISE EXCEPTION 'Applied change does not match approved request' USING ERRCODE='23514';
   END IF;
 END IF;
 RETURN NEW;
END $$;
REVOKE ALL ON FUNCTION public.crm_guard_membership_request() FROM PUBLIC;
CREATE TRIGGER membership_request_lifecycle BEFORE INSERT OR UPDATE ON public.membership_change_requests
 FOR EACH ROW EXECUTE FUNCTION public.crm_guard_membership_request();

-- Must be called BEFORE mutating rights. An approval is not a guarantee that the package is unchanged.
CREATE FUNCTION public.crm_assert_request_applicable(p_request_id bigint) RETURNS void
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE r public.membership_change_requests%ROWTYPE; m public.memberships%ROWTYPE; tid bigint;
BEGIN
 tid:=public.crm_current_tenant_id();
 IF tid IS NULL THEN RAISE EXCEPTION 'Tenant context required' USING ERRCODE='42501'; END IF;
 SELECT * INTO r FROM public.membership_change_requests WHERE tenant_id=tid AND id=p_request_id FOR UPDATE;
 IF NOT FOUND OR r.status<>'approved' OR r.effective_at>now() THEN
   RAISE EXCEPTION 'Approved effective request required' USING ERRCODE='23514';
 END IF;
 SELECT * INTO m FROM public.memberships WHERE tenant_id=tid AND id=r.membership_id FOR UPDATE;
 IF NOT FOUND OR m.updated_at IS DISTINCT FROM r.expected_membership_updated_at THEN
   RAISE EXCEPTION 'Membership changed after request; cancel and review a new request' USING ERRCODE='40001';
 END IF;
END $$;
REVOKE ALL ON FUNCTION public.crm_assert_request_applicable(bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.crm_assert_request_applicable(bigint) TO crm_app;

-- Explicit free-sale exception: only after approved free activation has been applied.
CREATE FUNCTION public.crm_record_free_activation_win(p_request_id bigint,p_actor_id bigint)
RETURNS boolean LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE tid bigint; r public.membership_change_requests%ROWTYPE; o public.orders%ROWTYPE; l public.leads%ROWTYPE;
BEGIN
 tid:=public.crm_current_tenant_id();
 IF tid IS NULL THEN RAISE EXCEPTION 'Tenant context required' USING ERRCODE='42501'; END IF;
 IF NOT EXISTS(SELECT 1 FROM public.users WHERE tenant_id=tid AND id=p_actor_id AND is_active) THEN
   RAISE EXCEPTION 'Invalid actor' USING ERRCODE='42501';
 END IF;
 SELECT * INTO r FROM public.membership_change_requests WHERE tenant_id=tid AND id=p_request_id
   AND request_type='free_activation' AND status='applied';
 IF NOT FOUND THEN RAISE EXCEPTION 'Applied approved free activation required' USING ERRCODE='23514'; END IF;
 IF p_actor_id IS DISTINCT FROM public.crm_current_user_id() OR p_actor_id IS NULL THEN
   RAISE EXCEPTION 'Actor must match trusted authenticated context' USING ERRCODE='42501';
 END IF;
 SELECT ord.* INTO o FROM public.memberships m JOIN public.order_items i ON i.tenant_id=m.tenant_id AND i.id=m.order_item_id
 JOIN public.orders ord ON ord.tenant_id=i.tenant_id AND ord.id=i.order_id
 WHERE m.tenant_id=tid AND m.id=r.membership_id AND i.gross_amount=0 AND ord.status='confirmed';
 IF NOT FOUND THEN RAISE EXCEPTION 'Confirmed free sale required' USING ERRCODE='23514'; END IF;
 IF o.lead_id IS NULL THEN RETURN false; END IF;
 SELECT * INTO l FROM public.leads WHERE tenant_id=tid AND id=o.lead_id FOR UPDATE;
 IF NOT FOUND OR l.customer_id IS DISTINCT FROM o.customer_id OR l.branch_id<>o.branch_id THEN
   RAISE EXCEPTION 'Free order/lead context mismatch' USING ERRCODE='23514';
 END IF;
 IF l.stage='won' OR l.won_at IS NOT NULL THEN RETURN false; END IF;
 INSERT INTO public.lead_stage_history(tenant_id,lead_id,from_stage,to_stage,changed_by,changed_at,reason,order_id,membership_request_id,idempotency_key)
 VALUES(tid,l.id,l.stage,'won',p_actor_id,r.applied_at,'Approved free activation applied',o.id,r.id,'free-activation-win:'||l.id);
 UPDATE public.leads SET stage='won',closed_at=r.applied_at,won_at=r.applied_at,won_order_id=o.id,
   won_payment_id=NULL,lost_reason=NULL,updated_at=now() WHERE tenant_id=tid AND id=l.id;
 RETURN true;
END $$;
REVOKE ALL ON FUNCTION public.crm_record_free_activation_win(bigint,bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.crm_record_free_activation_win(bigint,bigint) TO crm_app;

-- All credit writers lock the parent order BEFORE editing notes, lines or installments.
-- Deferred triggers validate final transaction state so issuing and allocating can be atomic.
CREATE FUNCTION public.crm_validate_order_credits(p_tenant bigint,p_order bigint) RETURNS void
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
BEGIN
 PERFORM 1 FROM public.orders WHERE tenant_id=p_tenant AND id=p_order FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Credit order unavailable' USING ERRCODE='23514'; END IF;
 IF EXISTS(SELECT 1 FROM public.credit_note_items ci JOIN public.credit_notes cn
   ON cn.tenant_id=ci.tenant_id AND cn.id=ci.credit_note_id
   JOIN public.order_items oi ON oi.tenant_id=ci.tenant_id AND oi.id=ci.order_item_id
   WHERE cn.tenant_id=p_tenant AND cn.order_id=p_order AND oi.order_id<>p_order) THEN
   RAISE EXCEPTION 'Credit line belongs to another order' USING ERRCODE='23514';
 END IF;
 IF EXISTS(SELECT 1 FROM public.installment_credit_allocations a
   JOIN public.credit_note_items ci ON ci.tenant_id=a.tenant_id AND ci.id=a.credit_note_item_id
   JOIN public.credit_notes cn ON cn.tenant_id=ci.tenant_id AND cn.id=ci.credit_note_id
   JOIN public.payment_installments i ON i.tenant_id=a.tenant_id AND i.id=a.installment_id
   WHERE a.tenant_id=p_tenant AND (cn.order_id=p_order OR i.order_id=p_order) AND cn.order_id<>i.order_id) THEN
   RAISE EXCEPTION 'Credit and installment must belong to same order' USING ERRCODE='23514';
 END IF;
 IF EXISTS(SELECT 1 FROM public.credit_note_items ci JOIN public.credit_notes cn
   ON cn.tenant_id=ci.tenant_id AND cn.id=ci.credit_note_id
   WHERE cn.tenant_id=p_tenant AND cn.order_id=p_order AND cn.status='issued'
     AND EXISTS(SELECT 1 FROM public.payment_installments i WHERE i.tenant_id=p_tenant AND i.order_id=p_order)
     AND ci.gross_amount<>(SELECT COALESCE(SUM(a.amount),0) FROM public.installment_credit_allocations a
       WHERE a.tenant_id=p_tenant AND a.credit_note_item_id=ci.id)) THEN
   RAISE EXCEPTION 'Issued credit must be fully allocated to installments' USING ERRCODE='23514';
 END IF;
 IF EXISTS(SELECT 1 FROM public.payment_installments i
   WHERE i.tenant_id=p_tenant AND i.order_id=p_order AND i.amount_due <
     (SELECT COALESCE(SUM(a.amount),0) FROM public.installment_credit_allocations a
      JOIN public.credit_note_items ci ON ci.tenant_id=a.tenant_id AND ci.id=a.credit_note_item_id
      JOIN public.credit_notes cn ON cn.tenant_id=ci.tenant_id AND cn.id=ci.credit_note_id
      WHERE a.tenant_id=p_tenant AND a.installment_id=i.id AND cn.status='issued')) THEN
   RAISE EXCEPTION 'Credit exceeds installment obligation' USING ERRCODE='23514';
 END IF;
 IF EXISTS(SELECT 1 FROM public.order_items oi WHERE oi.tenant_id=p_tenant AND oi.order_id=p_order
   AND oi.gross_amount < (SELECT COALESCE(SUM(ci.gross_amount),0) FROM public.credit_note_items ci
    JOIN public.credit_notes cn ON cn.tenant_id=ci.tenant_id AND cn.id=ci.credit_note_id
    WHERE ci.tenant_id=p_tenant AND ci.order_item_id=oi.id AND cn.status='issued')) THEN
   RAISE EXCEPTION 'Issued credit exceeds sold line' USING ERRCODE='23514';
 END IF;
END $$;
REVOKE ALL ON FUNCTION public.crm_validate_order_credits(bigint,bigint) FROM PUBLIC;

CREATE FUNCTION public.crm_credit_integrity_trigger() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE r jsonb; p_tenant bigint; p_order bigint; old_r jsonb; new_r jsonb;
BEGIN
 IF TG_OP<>'INSERT' THEN old_r:=to_jsonb(OLD); END IF;
 IF TG_OP<>'DELETE' THEN new_r:=to_jsonb(NEW); END IF;
 FOR r IN SELECT x FROM unnest(ARRAY[old_r,new_r]) x WHERE x IS NOT NULL LOOP
   p_tenant:=(r->>'tenant_id')::bigint;
   IF TG_TABLE_NAME IN ('credit_notes','payment_installments','order_items') THEN p_order:=(r->>'order_id')::bigint;
   ELSIF TG_TABLE_NAME='credit_note_items' THEN
     SELECT order_id INTO p_order FROM public.credit_notes WHERE tenant_id=p_tenant AND id=(r->>'credit_note_id')::bigint;
   ELSE
     SELECT cn.order_id INTO p_order FROM public.credit_note_items ci JOIN public.credit_notes cn
       ON cn.tenant_id=ci.tenant_id AND cn.id=ci.credit_note_id
       WHERE ci.tenant_id=p_tenant AND ci.id=(r->>'credit_note_item_id')::bigint;
   END IF;
   IF p_order IS NOT NULL THEN PERFORM public.crm_validate_order_credits(p_tenant,p_order); END IF;
 END LOOP;
 RETURN NULL;
END $$;
REVOKE ALL ON FUNCTION public.crm_credit_integrity_trigger() FROM PUBLIC;
-- Trigger functions are invoked by PostgreSQL; helper execution needed for runtime invoker.
GRANT EXECUTE ON FUNCTION public.crm_validate_order_credits(bigint,bigint) TO crm_app;
CREATE CONSTRAINT TRIGGER credit_integrity AFTER INSERT OR UPDATE OR DELETE ON public.credit_notes
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.crm_credit_integrity_trigger();
CREATE CONSTRAINT TRIGGER credit_integrity AFTER INSERT OR UPDATE OR DELETE ON public.credit_note_items
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.crm_credit_integrity_trigger();
CREATE CONSTRAINT TRIGGER credit_integrity AFTER INSERT OR UPDATE OR DELETE ON public.installment_credit_allocations
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.crm_credit_integrity_trigger();
CREATE CONSTRAINT TRIGGER credit_integrity AFTER INSERT OR UPDATE OR DELETE ON public.payment_installments
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.crm_credit_integrity_trigger();
CREATE CONSTRAINT TRIGGER credit_integrity AFTER INSERT OR UPDATE OR DELETE ON public.order_items
 DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.crm_credit_integrity_trigger();


DO $$ DECLARE r record; BEGIN
 FOR r IN SELECT DISTINCT tenant_id,order_id FROM public.credit_notes WHERE status='issued' LOOP
   PERFORM public.crm_validate_order_credits(r.tenant_id,r.order_id);
 END LOOP;
END $$;

COMMENT ON TABLE public.branches IS 'CLB thuộc một tenant. Mỗi tenant có nhiều CLB; không chia sẻ dữ liệu khách hoặc nhân viên xuyên tenant.';

COMMENT ON COLUMN public.branches.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.branches.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.spaces IS 'Phòng tập, studio, khu gym hoặc bể bơi. Lịch đặt tài nguyên độc quyền dùng exclusive_booking.';

COMMENT ON COLUMN public.spaces.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.spaces.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.service_types IS 'Danh mục GYM, PILATES, PT, POOL, GROUP_CLASS, KICK, STRETCHING; quyền vào cửa và quyền học lớp là hai quyền riêng.';

COMMENT ON COLUMN public.service_types.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.service_types.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.job_roles IS 'Vai trò nghiệp vụ SALE, PT, CS, MANAGER, TEACHER; tách khỏi quyền truy cập phần mềm.';

COMMENT ON COLUMN public.job_roles.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.job_roles.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.employees IS 'Hồ sơ nhân sự. Lưu ngày sinh để tính tuổi; lương nằm trong compensation_terms.';

COMMENT ON COLUMN public.employees.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.employees.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.employee_job_roles IS 'Một nhân viên có nhiều vai trò/chi nhánh theo thời gian. Không xóa phân công cũ.';

COMMENT ON COLUMN public.employee_job_roles.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.employee_job_roles.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.users IS 'Tài khoản thuộc tenant; login unique trong tenant. Server xác thực tenant + login; quản trị nền tảng tách biệt.';

COMMENT ON COLUMN public.users.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.users.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.app_roles IS 'Nhóm quyền ADMIN, RECEPTION, SALES, TRAINER, HR, FINANCE.';

COMMENT ON COLUMN public.app_roles.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.app_roles.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.permissions IS 'Mã quyền như member.read, payment.confirm, payroll.read, booking.override.';

COMMENT ON COLUMN public.permissions.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.app_role_permissions IS 'Quyền của từng nhóm truy cập.';

COMMENT ON COLUMN public.app_role_permissions.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.user_branch_roles IS 'Quyền theo CLB trong tenant; tenant_user_roles cấp quyền toàn doanh nghiệp, không cấp quyền nền tảng.';

COMMENT ON COLUMN public.user_branch_roles.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.audit_logs IS 'Nhật ký append-only; entity_type/entity_id chỉ dùng truy vết, không thay thế FK nghiệp vụ. Che CCCD, mật khẩu, tài khoản ngân hàng trong JSON.';

COMMENT ON COLUMN public.audit_logs.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.lead_sources IS 'META DATA: WALK IN, REFERAL, PAGE, TỰ KIẾM. Chuẩn hóa mã nhưng giữ tên hiển thị.';

COMMENT ON COLUMN public.lead_sources.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.lead_sources.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.source_details IS 'Chi tiết nguồn: bảng biển, event, page, Google Map... Không tự suy đoán nguồn cha khi nhập Excel.';

COMMENT ON COLUMN public.source_details.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.source_details.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.customers IS 'Một người, một hồ sơ xuyên suốt lead → trial → hội viên. Không unique số điện thoại vì có thể dùng chung trong gia đình.';

COMMENT ON COLUMN public.customers.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.customers.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.members IS 'Hồ sơ hội viên mở rộng 1-1 với customers; một hội viên có thể có nhiều gói đồng thời.';

COMMENT ON COLUMN public.members.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.members.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.leads IS 'Một cơ hội bán mới/gia hạn cho khách; khách hiện hữu vẫn có lead mới. Cần lưu source tại thời điểm phát sinh.';

COMMENT ON COLUMN public.leads.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.leads.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.lead_activities IS 'Hoạt động chăm sóc theo customer; lead tùy chọn. employee_id là người thực hiện, assigned_employee_id là người được giao. scheduled_at là hạn/hẹn đơn giản; lịch chiếm tài nguyên dùng consultation_appointments.';

COMMENT ON COLUMN public.lead_activities.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.lead_activities.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.club_visits IS 'BÁO CÁO KHÁCH THAM QUAN; tách lượt tham quan khỏi lượt check-in tập luyện.';

COMMENT ON COLUMN public.club_visits.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.club_visits.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.products IS 'Mã gói/sản phẩm lâu dài: MBS01, PT 12ss, DAILY, vé bơi, hàng bán quầy. Không suy diễn quyền từ chuỗi mã.';

COMMENT ON COLUMN public.products.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.products.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.product_versions IS 'Phiên bản bất biến sau khi bán: giá và chính sách; tạo version mới khi thay đổi. Giá VND gồm thuế theo cách Excel đang dùng.';

COMMENT ON COLUMN public.product_versions.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.product_versions.tax_rate IS 'Không mặc định VAT 8%; nhập tỷ lệ áp dụng';

COMMENT ON COLUMN public.product_versions.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.plan_benefits IS 'Các quyền của gói. NULL total_units = không giới hạn. Per-person tạo entitlement cho mỗi người; shared tạo một quỹ dùng chung.';

COMMENT ON COLUMN public.plan_benefits.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.plan_benefits.allowed_weekdays IS 'ISO 1..7, ví dụ 1,2,3,4,5; NULL = mọi ngày';

COMMENT ON COLUMN public.plan_benefits.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.plan_branch_access IS 'Danh sách CLB được sử dụng theo version. Khi bán sao chép sang membership_branch_access, không hiểu rỗng là mọi CLB.';

COMMENT ON COLUMN public.plan_branch_access.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.orders IS 'Đơn bán chung cho hợp đồng và POS. Nhiều dòng hàng, nhiều lần trả. Customer NULL cho vé lẻ vô danh; hợp đồng cần khách xác định.';

COMMENT ON COLUMN public.orders.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.orders.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.order_items IS 'Snapshot giá: gross = round(quantity × unit_price_gross × (1-discount_rate),2) - discount_amount. Thuế đã nằm trong gross. Không sửa dòng sau xác nhận.';

COMMENT ON COLUMN public.order_items.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.order_items.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.contracts IS 'Một hợp đồng cho một đơn contract. Tách trạng thái pháp lý khỏi trạng thái gói và trạng thái thu tiền.';

COMMENT ON COLUMN public.contracts.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.contracts.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.payment_installments IS 'amount_due là nghĩa vụ gốc của đợt trước credit; không giảm trường này lần nữa khi đã phân installment_credit_allocations. Tổng gốc bằng giá trị đơn; nợ hiện tại trừ credit issued và thu ròng.';

COMMENT ON COLUMN public.payment_installments.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.payment_installments.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.payments IS 'Một giao dịch với một phương thức. Nhiều phương thức/lần trả tạo nhiều dòng. direction=refund cần original_payment_id. Không xóa tiền đã xác nhận.';

COMMENT ON COLUMN public.payments.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.payments.pos_fee IS 'Chi phí xử lý riêng; có thể âm khi hoàn phí';

COMMENT ON COLUMN public.payments.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.payment_allocations IS 'Phân tiền/chi phí của một lần thanh toán xuống từng dòng đơn để báo cáo theo MBS/PT/RETAIL và nhiều thuế suất. Các số tiền luôn dương; dấu lấy từ direction.';

COMMENT ON COLUMN public.payment_allocations.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.payment_allocations.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.installment_allocations IS 'Một lần thu có thể trả nhiều đợt; một đợt có thể trả nhiều lần. Tổng phân bổ bằng payment.amount khi đơn có lịch trả; refund mang dấu từ payments.direction.';

COMMENT ON COLUMN public.installment_allocations.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.installment_allocations.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.credit_notes IS 'Chứng từ giảm nghĩa vụ phải thu khi hủy/hoàn một phần. Khác với dòng tiền refund; tạo credit note không đồng nghĩa tiền đã hoàn.';

COMMENT ON COLUMN public.credit_notes.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.credit_notes.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.credit_note_items IS 'Phần giá trị và thuế giảm theo dòng đơn; tổng credit của một dòng không vượt giá trị đã bán.';

COMMENT ON COLUMN public.credit_note_items.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.credit_note_items.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.sales_attributions IS 'Thay SALE1/SALE2/PT1/PT2 bằng N dòng. Tổng share_ratio = 1 trong từng nhóm SALE hoặc PT của mỗi dòng đơn. Không cộng hai nhóm để tính tổng CLB.';

COMMENT ON COLUMN public.sales_attributions.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.sales_attributions.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.sales_credit_events IS 'Snapshot doanh số ghi nhận cho nhân sự theo từng phần thu/hoàn. Đây là doanh số KPI, chưa phải tiền hoa hồng.';

COMMENT ON COLUMN public.sales_credit_events.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.sales_credit_events.credited_amount IS 'Âm cho refund; dương cho receipt';

COMMENT ON COLUMN public.sales_credit_events.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.memberships IS 'Một instance gói đã mua, kể cả PT và vé ngày/bể bơi. Một dòng đơn số lượng 3 sinh 3 instance; gói gia đình là 1 instance nhiều participant.';

COMMENT ON COLUMN public.memberships.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.memberships.valid_until IS 'Mốc kết thúc không bao gồm; ngày cuối hiển thị quy đổi theo timezone CLB';

COMMENT ON COLUMN public.memberships.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.membership_participants IS 'Người có quyền dùng gói; hỗ trợ gói gia đình. Vé vô danh dùng is_bearer=true, customer_id=NULL, phát token riêng. Không dùng số điện thoại làm khóa.';

COMMENT ON COLUMN public.membership_participants.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.membership_participants.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.membership_branch_access IS 'Snapshot CLB được sử dụng; thay đổi được ghi audit. Quyền truy cập CLB độc lập với chi nhánh bán.';

COMMENT ON COLUMN public.membership_branch_access.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.membership_entitlements IS 'Snapshot quyền dịch vụ. participant_id NULL = quỹ chung; có id = quỹ cá nhân. Số dư của quỹ giới hạn chỉ lấy SUM(usage_ledger.delta_units).';

COMMENT ON COLUMN public.membership_entitlements.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.membership_entitlements.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.membership_freezes IS 'Mỗi lần bảo lưu một dòng, có phê duyệt. Ngày cộng bù phải tạo membership_changes; không vừa tự cộng từ freeze vừa cộng từ change.';

COMMENT ON COLUMN public.membership_freezes.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.membership_freezes.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.membership_changes IS 'Bảo lưu, đổi hạn, nâng gói, chuyển nhượng, hủy: nhật ký có trước/sau và người duyệt. Đổi chủ phải đóng participant cũ, thêm participant mới trong cùng transaction.';

COMMENT ON COLUMN public.membership_changes.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.membership_changes.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.membership_staff_assignments IS 'Lịch sử Sale chăm sóc, PT dạy. Khác nhân viên bán/được chia doanh số.';

COMMENT ON COLUMN public.membership_staff_assignments.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.membership_staff_assignments.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.usage_ledger IS 'Sổ lượt append-only: grant/bonus/consume/reversal/adjustment. Cấp ban đầu là một grant. Đảo một dòng bằng dòng ngược dấu; không sửa hoặc xóa lịch sử.';

COMMENT ON COLUMN public.usage_ledger.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.usage_ledger.booking_cycle IS 'Chu kỳ trừ lượt của booking; bắt buộc khi entry_type=consume và có booking_id';

COMMENT ON TABLE public.class_series IS 'Mẫu lịch lặp. Sinh session cụ thể để đổi lịch/hủy từng buổi; không chỉ lưu thứ trong tuần.';

COMMENT ON COLUMN public.class_series.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.class_series.recurrence_rule IS 'RRULE; bộ sinh lịch của ứng dụng xử lý';

COMMENT ON COLUMN public.class_series.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.sessions IS 'Một buổi thực tế: PT, lớp nhóm hoặc trial. CHECK SHOW LỚP NHÓM ánh xạ thời gian, GV, sĩ số, CS, trạng thái và hệ số trả dạy.';

COMMENT ON COLUMN public.sessions.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.sessions.series_occurrence_at IS 'Mốc gốc để sinh lịch lặp idempotent, giữ nguyên khi đổi lịch';

COMMENT ON COLUMN public.sessions.operation_outcome IS 'on_time, teacher_late, cancelled_no_student, cancelled_teacher, cancelled_club';

COMMENT ON COLUMN public.sessions.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.session_staff IS 'Nhiều HLV/buổi. pay_factor snapshot từ Excel có thể 1, 0.5, 0; không diễn giải là khách đã thanh toán.';

COMMENT ON COLUMN public.session_staff.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.session_staff.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.trial_outcomes IS 'Giữ F.O/F.A đúng như workbook; cần chủ nghiệp vụ xác nhận nghĩa trước khi đặt logic chuyển đổi.';

COMMENT ON COLUMN public.trial_outcomes.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.trial_outcomes.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.bookings IS 'Một người đặt một buổi. Trial có thể chưa có gói; booking trả phí phải có participant và entitlement phù hợp. reserved_units giữ lượt khi pending/confirmed/checked_in.';

COMMENT ON COLUMN public.bookings.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.bookings.trial_customer_type IS 'NEW MBS, MBS ON FLOOR, KHÁCH THAM QUAN trong META DATA';

COMMENT ON COLUMN public.bookings.consumption_cycle IS 'Tăng khi mở lại booking đã đảo lượt để trừ lượt lại có kiểm soát';

COMMENT ON COLUMN public.bookings.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.booking_events IS 'Lịch sử trạng thái/override để đối soát ai chấm show. Reopen một booking đã trừ lượt chỉ thực hiện theo quy trình sửa sai trong tài liệu.';

COMMENT ON COLUMN public.booking_events.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.access_tokens IS 'QR/thẻ/RFID định danh một participant; lưu hash mã, không lưu QR bí mật dạng rõ.';

COMMENT ON COLUMN public.access_tokens.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.access_tokens.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.access_visits IS 'Một lượt vào/ra được chấp nhận; một người tối đa một lượt chưa checkout trong mỗi CLB. Điểm danh lớp là bookings, không trừ PT thêm tại cửa.';

COMMENT ON COLUMN public.access_visits.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.access_visits.customer_id IS 'Snapshot khách; NULL chỉ cho vé vô danh';

COMMENT ON COLUMN public.access_visits.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.access_attempts IS 'Ghi cả lần bị từ chối: expired, debt, wrong_branch, frozen, exhausted, invalid_token, already_inside. Không tạo lượt tập cho lần bị từ chối.';

COMMENT ON COLUMN public.access_attempts.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.shift_templates IS 'Mẫu ca. end_day_offset=1 cho ca qua đêm; lịch thực tế lưu timestamp ở employee_shifts.';

COMMENT ON COLUMN public.shift_templates.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.shift_templates.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.employee_shifts IS 'Ca làm theo timestamp, hỗ trợ qua đêm. SQL exclusion chống chồng ca cùng nhân viên xuyên CLB trong tenant; đổi ca phải kiểm tra lịch dạy, tư vấn, phép và khoảng bận trong transaction.';

COMMENT ON COLUMN public.employee_shifts.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.employee_shifts.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.employee_attendance IS 'Phiên chấm công thực tế, tách khỏi check-in hội viên. Có thể có nhiều phiên/ca; sửa công phải có người duyệt và audit.';

COMMENT ON COLUMN public.employee_attendance.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.employee_attendance.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.attendance_breaks IS 'Khoảng nghỉ thực tế nằm trong phiên chấm công; nghỉ không trả lương trừ khỏi giờ công.';

COMMENT ON COLUMN public.attendance_breaks.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.attendance_breaks.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.leave_requests IS 'Nghỉ phép/nghỉ không lương để tính công và kiểm tra khả dụng nhân sự.';

COMMENT ON COLUMN public.leave_requests.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.leave_requests.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.compensation_terms IS 'Lịch sử thỏa thuận lương. Chưa tự áp công thức luật/thuế. Quy tắc tính, định mức công và tỷ lệ hoa hồng do doanh nghiệp cấu hình.';

COMMENT ON COLUMN public.compensation_terms.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.compensation_terms.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.staff_earnings IS 'Thu nhập phát sinh đã duyệt: commission từ sales_credit_events hoặc tiền dạy từ session_staff. Một nguồn chỉ ghi một lần; điều chỉnh dùng dòng reversal.';

COMMENT ON COLUMN public.staff_earnings.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.staff_earnings.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.payroll_periods IS 'Kỳ lương toàn doanh nghiệp, tránh trả trùng nhân viên làm nhiều CLB.';

COMMENT ON COLUMN public.payroll_periods.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.payroll_periods.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.payroll_slips IS 'Một phiếu/nhân viên/kỳ. Tổng thực lĩnh = SUM(payroll_lines.amount_signed); số đã chi từ payroll_payments confirmed.';

COMMENT ON COLUMN public.payroll_slips.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.payroll_slips.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.payroll_lines IS 'Dòng lương snapshot: base/overtime/teaching/commission/allowance/bonus/insurance/tax/deduction/adjustment. Thu nhập dương, khấu trừ âm.';

COMMENT ON COLUMN public.payroll_lines.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.payroll_lines.calculation_snapshot IS 'Công đã duyệt, phiên bản chính sách, khoảng hiệu lực, cách làm tròn';

COMMENT ON COLUMN public.payroll_lines.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.payroll_payments IS 'Chi trả lương nhiều lần. Hủy/sai giao dịch đã xác nhận bằng reversal có dấu ngược, không xóa.';

COMMENT ON COLUMN public.payroll_payments.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.payroll_payments.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.kpi_targets IS 'Mục tiêu/commit theo CLB, team, nhân viên và kỳ ngày/tuần/tháng. Không lưu số MTD tính lại được. Một dashboard phải chọn một basis nhất quán.';

COMMENT ON COLUMN public.kpi_targets.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.kpi_targets.updated_at IS 'Ứng dụng/trigger cập nhật khi sửa';

COMMENT ON TABLE public.tenants IS 'Doanh nghiệp thuê CRM. VFL là tenant đầu tiên; không có billing SaaS trong Phase 1.';

COMMENT ON COLUMN public.tenants.settings IS 'Chỉ cấu hình có schema được version hóa; không tự diễn giải công thức lương';

COMMENT ON TABLE public.tenant_user_roles IS 'Quyền toàn tenant; không cấp quyền quản trị nền tảng.';

COMMENT ON COLUMN public.tenant_user_roles.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.customer_branches IS 'Quan hệ khách–CLB; owner nằm trong lịch sử phân công, có thể chưa được giao.';

COMMENT ON COLUMN public.customer_branches.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.customer_care_assignments IS 'Một owner chính/customer–CLB trong khoảng [valid_from,valid_until). SQL exclusion chống chồng cả lịch sử và tương lai.';

COMMENT ON COLUMN public.customer_care_assignments.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.lead_owner_history IS 'Lịch sử owner cơ hội. Snapshot migration chỉ xác nhận owner hiện tại ở thời điểm migration, không dựng quá khứ.';

COMMENT ON COLUMN public.lead_owner_history.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.lead_stage_history IS 'Append-only; chuyển won gắn chứng từ thu hoặc ngoại lệ miễn phí đã duyệt. Không tự đảo won khi refund.';

COMMENT ON COLUMN public.lead_stage_history.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.consultation_appointments IS 'Lịch tư vấn một khách, một nhân viên. Hoạt động chăm sóc tham chiếu tùy chọn; không copy session sang bảng này.';

COMMENT ON COLUMN public.consultation_appointments.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.employee_busy_blocks IS 'Khoảng bận dự kiến. branch_id NULL chặn ở mọi CLB của tenant; không tính giờ công/lương từ bảng này.';

COMMENT ON COLUMN public.employee_busy_blocks.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON TABLE public.membership_change_requests IS 'Yêu cầu tách kết quả applied; không đổi quyền chỉ vì status approved. Recheck phiên bản gói, tài chính, lịch tại lúc áp dụng.';

COMMENT ON COLUMN public.membership_change_requests.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

COMMENT ON COLUMN public.membership_change_requests.proposal IS 'Payload có version và schema theo request_type; FK nghiệp vụ nằm trong cột riêng';

COMMENT ON TABLE public.installment_credit_allocations IS 'Phân giảm trừ credit item vào đợt cùng đơn; chỉ credit issued được tính. Tổng kiểm tra deferred trong SQL.';

COMMENT ON COLUMN public.installment_credit_allocations.tenant_id IS 'Server lấy từ phiên xác thực; không có default VFL';

DROP VIEW IF EXISTS public.v_order_balance;

CREATE VIEW public.v_order_balance WITH (security_invoker=true) AS
WITH sold AS (
  SELECT order_id, SUM(gross_amount) AS gross_sold FROM order_items GROUP BY order_id
), credited AS (
  SELECT c.order_id, SUM(i.gross_amount) AS gross_credited
  FROM credit_notes c JOIN credit_note_items i ON i.credit_note_id = c.id
  WHERE c.status = 'issued' GROUP BY c.order_id
), paid AS (
  SELECT order_id,
    SUM(CASE direction WHEN 'receipt' THEN amount ELSE -amount END) AS net_paid,
    SUM(pos_fee) AS processing_cost
  FROM payments WHERE status = 'confirmed' GROUP BY order_id
)
SELECT o.tenant_id, o.id AS order_id, o.order_no, o.branch_id, o.customer_id, o.currency, o.status,
  COALESCE(s.gross_sold,0) AS gross_sold,
  COALESCE(c.gross_credited,0) AS gross_credited,
  COALESCE(s.gross_sold,0)-COALESCE(c.gross_credited,0) AS adjusted_order_value,
  COALESCE(p.net_paid,0) AS net_paid,
  COALESCE(p.processing_cost,0) AS processing_cost,
  COALESCE(p.net_paid,0)-COALESCE(p.processing_cost,0) AS cash_after_fees,
  COALESCE(s.gross_sold,0)-COALESCE(c.gross_credited,0)-COALESCE(p.net_paid,0) AS balance_due
FROM orders o LEFT JOIN sold s ON s.order_id=o.id
LEFT JOIN credited c ON c.order_id=o.id LEFT JOIN paid p ON p.order_id=o.id;

DROP VIEW IF EXISTS public.v_entitlement_balance;

CREATE VIEW public.v_entitlement_balance WITH (security_invoker=true) AS
WITH ledger AS (
  SELECT entitlement_id, SUM(delta_units) AS units_balance
  FROM usage_ledger GROUP BY entitlement_id
), reserved AS (
  SELECT entitlement_id, SUM(reserved_units) AS reserved_units
  FROM bookings WHERE status IN ('pending','confirmed','checked_in')
    AND (status <> 'pending' OR reservation_expires_at > now())
  GROUP BY entitlement_id
)
SELECT e.tenant_id, e.id AS entitlement_id, e.membership_id, e.participant_id,
  e.service_type_id, e.usage_kind, e.is_unlimited,
  CASE WHEN e.is_unlimited THEN NULL ELSE COALESCE(l.units_balance,0) END AS units_balance,
  COALESCE(r.reserved_units,0) AS reserved_units,
  CASE WHEN e.is_unlimited THEN NULL
       ELSE COALESCE(l.units_balance,0)-COALESCE(r.reserved_units,0) END AS available_units
FROM membership_entitlements e LEFT JOIN ledger l ON l.entitlement_id=e.id
LEFT JOIN reserved r ON r.entitlement_id=e.id;

DROP VIEW IF EXISTS public.v_daily_collections;

CREATE VIEW public.v_daily_collections WITH (security_invoker=true) AS
SELECT o.tenant_id, o.branch_id, (p.paid_at AT TIME ZONE b.timezone)::date AS business_date,
  o.currency, pr.revenue_category, p.method,
  SUM(CASE p.direction WHEN 'receipt' THEN a.gross_amount ELSE -a.gross_amount END) AS gross_collected,
  SUM(CASE p.direction WHEN 'receipt' THEN a.net_amount ELSE -a.net_amount END) AS collected_ex_vat,
  SUM(CASE p.direction WHEN 'receipt' THEN a.tax_amount ELSE -a.tax_amount END) AS tax_component,
  SUM(a.allocated_pos_fee) AS processing_cost,
  SUM(CASE p.direction WHEN 'receipt' THEN a.gross_amount ELSE -a.gross_amount END
      - a.allocated_pos_fee) AS cash_after_fees,
  SUM(ROUND((CASE p.direction WHEN 'receipt' THEN a.gross_amount ELSE -a.gross_amount END
      - a.allocated_pos_fee)/(1+i.tax_rate),2)) AS legacy_wb_basis
FROM payments p JOIN orders o ON o.id=p.order_id
JOIN branches b ON b.id=o.branch_id
JOIN payment_allocations a ON a.payment_id=p.id
JOIN order_items i ON i.id=a.order_item_id
JOIN product_versions pv ON pv.id=i.product_version_id
JOIN products pr ON pr.id=pv.product_id
WHERE p.status='confirmed'
GROUP BY o.tenant_id, o.branch_id, (p.paid_at AT TIME ZONE b.timezone)::date,
         o.currency, pr.revenue_category, p.method;

DROP VIEW IF EXISTS public.v_employee_sales;

CREATE VIEW public.v_employee_sales WITH (security_invoker=true) AS
SELECT o.tenant_id, o.branch_id, a.employee_id, a.credit_group, ev.basis,
  (ev.recognized_at AT TIME ZONE b.timezone)::date AS business_date,
  o.currency, pr.revenue_category, SUM(ev.credited_amount) AS credited_amount
FROM sales_credit_events ev JOIN sales_attributions a ON a.id=ev.attribution_id
JOIN order_items i ON i.id=a.order_item_id JOIN orders o ON o.id=i.order_id
JOIN branches b ON b.id=o.branch_id
JOIN product_versions pv ON pv.id=i.product_version_id
JOIN products pr ON pr.id=pv.product_id
JOIN payment_allocations pa ON pa.id=ev.payment_allocation_id
JOIN payments p ON p.id=pa.payment_id
WHERE p.status='confirmed'
GROUP BY o.tenant_id, o.branch_id, a.employee_id, a.credit_group, ev.basis,
  (ev.recognized_at AT TIME ZONE b.timezone)::date, o.currency, pr.revenue_category;

DROP VIEW IF EXISTS public.v_class_occupancy;

CREATE VIEW public.v_class_occupancy WITH (security_invoker=true) AS
SELECT s.tenant_id, s.id AS session_id, s.branch_id, s.name, s.starts_at, s.ends_at,
  s.status, s.session_kind, s.capacity,
  COUNT(b.id) FILTER (WHERE b.status IN ('confirmed','checked_in','completed','no_show')
    OR (b.status='pending' AND b.reservation_expires_at > now())) AS occupied_seats,
  COUNT(b.id) FILTER (WHERE b.status='waitlisted') AS waitlist_count,
  COUNT(b.id) FILTER (WHERE b.checked_in_at IS NOT NULL AND b.status IN ('checked_in','completed')) AS attended_count,
  COUNT(b.id) FILTER (WHERE b.status='no_show') AS no_show_count
FROM sessions s LEFT JOIN bookings b ON b.session_id=s.id
GROUP BY s.tenant_id, s.id, s.branch_id, s.name, s.starts_at, s.ends_at, s.status, s.session_kind, s.capacity;

DROP VIEW IF EXISTS public.v_pt_monthly_show;

CREATE VIEW public.v_pt_monthly_show WITH (security_invoker=true) AS
SELECT e.tenant_id, e.membership_id, bk.entitlement_id,
  date_trunc('month',s.starts_at AT TIME ZONE br.timezone)::date AS month_start,
  COUNT(*) AS completed_pt_bookings
FROM bookings bk JOIN sessions s ON s.id=bk.session_id
JOIN branches br ON br.id=s.branch_id
JOIN membership_entitlements e ON e.id=bk.entitlement_id
WHERE bk.status='completed' AND bk.checked_in_at IS NOT NULL
  AND bk.is_trial=false AND e.usage_kind='pt'
GROUP BY e.tenant_id, e.membership_id, bk.entitlement_id,
         date_trunc('month',s.starts_at AT TIME ZONE br.timezone)::date;

DROP VIEW IF EXISTS public.v_payroll_balance;

CREATE VIEW public.v_payroll_balance WITH (security_invoker=true) AS
WITH earned AS (
  SELECT payroll_slip_id, SUM(amount_signed) AS net_pay
  FROM payroll_lines GROUP BY payroll_slip_id
), paid AS (
  SELECT payroll_slip_id, SUM(amount_signed) AS amount_paid
  FROM payroll_payments WHERE status='confirmed' GROUP BY payroll_slip_id
)
SELECT s.tenant_id, s.id AS payroll_slip_id, s.payroll_period_id, s.employee_id,
  s.status, s.currency, COALESCE(e.net_pay,0) AS net_pay,
  COALESCE(p.amount_paid,0) AS amount_paid,
  COALESCE(e.net_pay,0)-COALESCE(p.amount_paid,0) AS remaining_to_pay
FROM payroll_slips s LEFT JOIN earned e ON e.payroll_slip_id=s.id
LEFT JOIN paid p ON p.payroll_slip_id=s.id;

DROP VIEW IF EXISTS public.v_installment_balance;
CREATE VIEW public.v_installment_balance WITH (security_invoker=true) AS
WITH paid AS (
 SELECT a.tenant_id,a.installment_id,SUM(CASE p.direction WHEN 'receipt' THEN a.amount ELSE -a.amount END) net_paid
 FROM public.installment_allocations a JOIN public.payments p ON p.tenant_id=a.tenant_id AND p.id=a.payment_id
 WHERE p.status='confirmed' GROUP BY a.tenant_id,a.installment_id
), credited AS (
 SELECT a.tenant_id,a.installment_id,SUM(a.amount) credited_amount FROM public.installment_credit_allocations a
 JOIN public.credit_note_items ci ON ci.tenant_id=a.tenant_id AND ci.id=a.credit_note_item_id
 JOIN public.credit_notes c ON c.tenant_id=ci.tenant_id AND c.id=ci.credit_note_id
 WHERE c.status='issued' GROUP BY a.tenant_id,a.installment_id
)
SELECT i.tenant_id,i.id installment_id,i.order_id,i.sequence_no,i.installment_type,i.due_at,
 i.amount_due,COALESCE(c.credited_amount,0) credited_amount,
 i.amount_due-COALESCE(c.credited_amount,0) adjusted_amount_due,
 COALESCE(p.net_paid,0) net_paid,
 i.amount_due-COALESCE(c.credited_amount,0)-COALESCE(p.net_paid,0) balance_due
FROM public.payment_installments i
LEFT JOIN paid p ON p.tenant_id=i.tenant_id AND p.installment_id=i.id
LEFT JOIN credited c ON c.tenant_id=i.tenant_id AND c.installment_id=i.id;

-- Calendar contains only scheduling facts, deliberately omits private reasons/outcomes.
-- source_type + source_id identify original records. A shift is AVAILABLE, not busy.
CREATE VIEW public.v_employee_calendar WITH (security_invoker=true) AS
SELECT tenant_id,employee_id,branch_id,'shift'::text source_type,id source_id,starts_at,ends_at,
 'available'::text interval_kind FROM public.employee_shifts WHERE status<>'cancelled'
UNION ALL
SELECT tenant_id,employee_id,NULL::bigint,'leave',id,starts_at,ends_at,'busy'
 FROM public.leave_requests WHERE status='approved'
UNION ALL
SELECT s.tenant_id,ss.employee_id,s.branch_id,'session',s.id,s.starts_at,s.ends_at,'busy'
 FROM public.sessions s JOIN public.session_staff ss ON ss.tenant_id=s.tenant_id AND ss.session_id=s.id
 WHERE s.status<>'cancelled'
UNION ALL
SELECT tenant_id,employee_id,branch_id,'consultation',id,starts_at,ends_at,'busy'
 FROM public.consultation_appointments WHERE status<>'cancelled'
UNION ALL
SELECT tenant_id,employee_id,branch_id,'busy_block',id,starts_at,ends_at,'busy'
 FROM public.employee_busy_blocks WHERE status='active';

-- Not a slot generator and not an automatic trigger on every legacy table.
-- Spring command services MUST call before writing, holding locks through commit.
-- Lock all involved employees ascending id before calling repeatedly for multi-staff operations.
-- Branch permissions, required professional role/service qualification, customer, room,
-- capacity, entitlements and financial restrictions are additional command preconditions.
CREATE FUNCTION public.crm_assert_employee_available(
 p_employee bigint,p_branch bigint,p_starts timestamptz,p_ends timestamptz,
 p_exclude_type text DEFAULT NULL,p_exclude_id bigint DEFAULT NULL)
RETURNS void LANGUAGE plpgsql SET search_path=pg_catalog,public AS $$
DECLARE tid bigint; emp public.employees%ROWTYPE; tz text; coverage tstzmultirange;
BEGIN
 tid:=public.crm_current_tenant_id();
 IF tid IS NULL THEN RAISE EXCEPTION 'Tenant context required' USING ERRCODE='42501'; END IF;
 IF p_starts IS NULL OR p_ends IS NULL OR p_ends<=p_starts THEN
   RAISE EXCEPTION 'Invalid scheduling interval' USING ERRCODE='23514';
 END IF;
 IF (p_exclude_type IS NULL)<>(p_exclude_id IS NULL)
   OR (p_exclude_type IS NOT NULL AND p_exclude_type NOT IN ('session','consultation','busy_block')) THEN
   RAISE EXCEPTION 'Invalid rescheduling source' USING ERRCODE='23514';
 END IF;
 SELECT * INTO emp FROM public.employees WHERE tenant_id=tid AND id=p_employee FOR UPDATE;
 IF NOT FOUND OR emp.employment_status='terminated' THEN
   RAISE EXCEPTION 'Employee unavailable' USING ERRCODE='23514';
 END IF;
 SELECT timezone INTO tz FROM public.branches WHERE tenant_id=tid AND id=p_branch AND is_active;
 IF NOT FOUND THEN RAISE EXCEPTION 'Branch unavailable' USING ERRCODE='23514'; END IF;
 IF (p_starts AT TIME ZONE tz)::date < emp.hire_date
   OR (emp.end_date IS NOT NULL AND ((p_ends-interval '1 microsecond') AT TIME ZONE tz)::date > emp.end_date) THEN
   RAISE EXCEPTION 'Outside employment period' USING ERRCODE='23514';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM public.employee_job_roles r WHERE r.tenant_id=tid AND r.employee_id=p_employee
   AND r.branch_id=p_branch AND r.valid_from<=(p_starts AT TIME ZONE tz)::date
   AND (r.valid_to IS NULL OR r.valid_to>=((p_ends-interval '1 microsecond') AT TIME ZONE tz)::date)) THEN
   RAISE EXCEPTION 'No effective professional role at branch' USING ERRCODE='23514';
 END IF;
 SELECT range_agg(tstzrange(starts_at,ends_at,'[)')) INTO coverage FROM public.employee_shifts
 WHERE tenant_id=tid AND employee_id=p_employee AND branch_id=p_branch AND status<>'cancelled';
 IF coverage IS NULL OR NOT coverage @> tstzrange(p_starts,p_ends,'[)') THEN
   RAISE EXCEPTION 'Outside assigned shifts' USING ERRCODE='23514';
 END IF;
 IF EXISTS(SELECT 1 FROM public.v_employee_calendar c WHERE c.tenant_id=tid AND c.employee_id=p_employee
   AND c.interval_kind='busy' AND c.starts_at<p_ends AND c.ends_at>p_starts
   AND NOT COALESCE(c.source_type=p_exclude_type AND c.source_id=p_exclude_id,false)) THEN
   RAISE EXCEPTION 'Employee schedule conflict' USING ERRCODE='23P01';
 END IF;
END $$;
REVOKE ALL ON FUNCTION public.crm_assert_employee_available(bigint,bigint,timestamptz,timestamptz,text,bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION public.crm_assert_employee_available(bigint,bigint,timestamptz,timestamptz,text,bigint) TO crm_app;


DO $$ DECLARE t text; BEGIN
 FOREACH t IN ARRAY ARRAY['branches','spaces','service_types','job_roles','employees','employee_job_roles','users','app_roles','app_role_permissions','user_branch_roles','audit_logs','lead_sources','source_details','customers','members','leads','lead_activities','club_visits','products','product_versions','plan_benefits','plan_branch_access','orders','order_items','contracts','payment_installments','payments','payment_allocations','installment_allocations','credit_notes','credit_note_items','sales_attributions','sales_credit_events','memberships','membership_participants','membership_branch_access','membership_entitlements','membership_freezes','membership_changes','membership_staff_assignments','usage_ledger','class_series','sessions','session_staff','trial_outcomes','bookings','booking_events','access_tokens','access_visits','access_attempts','shift_templates','employee_shifts','employee_attendance','attendance_breaks','leave_requests','compensation_terms','staff_earnings','payroll_periods','payroll_slips','payroll_lines','payroll_payments','kpi_targets','tenant_user_roles','customer_branches','customer_care_assignments','lead_owner_history','lead_stage_history','consultation_appointments','employee_busy_blocks','membership_change_requests','installment_credit_allocations'] LOOP
  EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY',t);
  EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY',t);
  EXECUTE format('CREATE POLICY tenant_isolation ON public.%I USING (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active'')) WITH CHECK (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active''))',t);
  EXECUTE format('CREATE TRIGGER tenant_identity_immutable BEFORE UPDATE ON public.%I FOR EACH ROW EXECUTE FUNCTION public.crm_guard_identity()',t);
  EXECUTE format('GRANT SELECT, INSERT, UPDATE ON public.%I TO crm_app',t);
 END LOOP;
END $$;
ALTER TABLE public.tenants ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tenants FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_self ON public.tenants FOR SELECT USING (id=public.crm_current_tenant_id());
GRANT SELECT ON public.tenants, public.permissions TO crm_app;
REVOKE INSERT,UPDATE,DELETE,TRUNCATE ON public.tenants,public.permissions FROM crm_app;
-- Append-only sources: corrections require new events/reversals.
REVOKE UPDATE ON public.audit_logs,public.usage_ledger,public.sales_credit_events,public.lead_stage_history,public.booking_events FROM crm_app;
-- Explicit grants; never GRANT ON ALL TABLES/SEQUENCES in a mixed application schema.
DO $$ DECLARE r record; BEGIN
 FOR r IN SELECT pg_get_serial_sequence('public.'||t,'id') seq FROM unnest(ARRAY['branches','spaces','service_types','job_roles','employees','employee_job_roles','users','app_roles','app_role_permissions','user_branch_roles','audit_logs','lead_sources','source_details','customers','members','leads','lead_activities','club_visits','products','product_versions','plan_benefits','plan_branch_access','orders','order_items','contracts','payment_installments','payments','payment_allocations','installment_allocations','credit_notes','credit_note_items','sales_attributions','sales_credit_events','memberships','membership_participants','membership_branch_access','membership_entitlements','membership_freezes','membership_changes','membership_staff_assignments','usage_ledger','class_series','sessions','session_staff','trial_outcomes','bookings','booking_events','access_tokens','access_visits','access_attempts','shift_templates','employee_shifts','employee_attendance','attendance_breaks','leave_requests','compensation_terms','staff_earnings','payroll_periods','payroll_slips','payroll_lines','payroll_payments','kpi_targets','tenant_user_roles','customer_branches','customer_care_assignments','lead_owner_history','lead_stage_history','consultation_appointments','employee_busy_blocks','membership_change_requests','installment_credit_allocations']) t LOOP
  IF r.seq IS NOT NULL THEN EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE %s TO crm_app',r.seq); END IF;
 END LOOP;
END $$;
GRANT SELECT ON public.v_order_balance,public.v_installment_balance,public.v_entitlement_balance,
 public.v_daily_collections,public.v_employee_sales,public.v_class_occupancy,public.v_pt_monthly_show,
 public.v_payroll_balance,public.v_employee_calendar TO crm_app;
-- END SECTION B
