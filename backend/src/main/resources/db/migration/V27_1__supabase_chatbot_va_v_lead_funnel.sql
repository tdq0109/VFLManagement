-- =============================================================================
-- V27_1 — Đưa các đối tượng chỉ có trên Supabase vào repo: 4 bảng chatbot + view v_lead_funnel
-- Nguồn: đọc cấu trúc (chỉ đọc) từ Supabase "ERP VFL Alpha Management (Dev version)"
-- ngày 29/09/2026. Các bảng này có trên DB thật nhưng không có trong migration nào,
-- nên dựng lại DB bằng Flyway sẽ mất chúng. Giữ nguyên tên cột, CHECK, FK, index.
-- 01/10/2026: thêm v_lead_funnel (định nghĩa chép nguyên từ Supabase, security_invoker).
-- IF NOT EXISTS: chạy an toàn trên DB đã có bảng.
-- =============================================================================
SET search_path = public, pg_catalog;

CREATE TABLE IF NOT EXISTS public.conversations (
  id                        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id                 bigint      NOT NULL,
  customer_id               bigint      NOT NULL,
  lead_id                   bigint      NOT NULL,
  fb_conversation_id        varchar,
  status                    varchar     NOT NULL DEFAULT 'open',
  mode                      varchar     NOT NULL DEFAULT 'bot',
  assigned_employee_id      bigint,
  bot_enabled               boolean     NOT NULL DEFAULT true,
  last_message_at           timestamptz,
  last_customer_message_at  timestamptz,
  last_employee_message_at  timestamptz,
  unread_count              integer     NOT NULL DEFAULT 0,
  created_at                timestamptz NOT NULL DEFAULT now(),
  updated_at                timestamptz NOT NULL DEFAULT now(),
  closed_at                 timestamptz,
  CONSTRAINT conversations_tenant_fkey            FOREIGN KEY (tenant_id) REFERENCES public.tenants(id),
  CONSTRAINT conversations_customer_fkey          FOREIGN KEY (customer_id) REFERENCES public.customers(id),
  CONSTRAINT conversations_lead_fkey              FOREIGN KEY (lead_id) REFERENCES public.leads(id),
  CONSTRAINT conversations_assigned_employee_fkey FOREIGN KEY (assigned_employee_id) REFERENCES public.employees(id),
  CONSTRAINT conversations_mode_check         CHECK (mode IN ('bot','human')),
  CONSTRAINT conversations_status_check       CHECK (status IN ('open','pending','resolved','closed')),
  CONSTRAINT conversations_unread_count_check CHECK (unread_count >= 0)
);
CREATE INDEX IF NOT EXISTS idx_conversations_employee     ON public.conversations (assigned_employee_id);
CREATE INDEX IF NOT EXISTS idx_conversations_last_message ON public.conversations (tenant_id, last_message_at DESC);
CREATE INDEX IF NOT EXISTS idx_conversations_lead         ON public.conversations (lead_id);
CREATE INDEX IF NOT EXISTS idx_conversations_status       ON public.conversations (tenant_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS uq_conversations_fb_conversation ON public.conversations (tenant_id, fb_conversation_id) WHERE fb_conversation_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_conversations_tenant_customer ON public.conversations (tenant_id, customer_id);

CREATE TABLE IF NOT EXISTS public.messages (
  id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id           bigint      NOT NULL,
  conversation_id     bigint      NOT NULL,
  facebook_message_id varchar,
  direction           varchar     NOT NULL,
  sender_type         varchar     NOT NULL,
  employee_id         bigint,
  message_type        varchar     NOT NULL DEFAULT 'text',
  content             text,
  attachment_url      text,
  metadata            jsonb,
  sent_at             timestamptz,
  created_at          timestamptz NOT NULL DEFAULT now(),
  processed_at        timestamptz,
  batch_id            uuid,
  CONSTRAINT messages_tenant_fkey       FOREIGN KEY (tenant_id) REFERENCES public.tenants(id),
  CONSTRAINT messages_conversation_fkey FOREIGN KEY (conversation_id) REFERENCES public.conversations(id) ON DELETE CASCADE,
  CONSTRAINT messages_employee_fkey     FOREIGN KEY (employee_id) REFERENCES public.employees(id),
  CONSTRAINT messages_direction_check    CHECK (direction IN ('inbound','outbound')),
  CONSTRAINT messages_sender_type_check  CHECK (sender_type IN ('customer','bot','employee','system')),
  CONSTRAINT messages_message_type_check CHECK (message_type IN ('text','image','video','audio','file','sticker','postback','unknown'))
);
CREATE INDEX IF NOT EXISTS idx_messages_conversation_created ON public.messages (conversation_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_messages_conversation_sent    ON public.messages (conversation_id, sent_at DESC);
CREATE INDEX IF NOT EXISTS idx_messages_employee             ON public.messages (employee_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_messages_facebook_message ON public.messages (tenant_id, facebook_message_id) WHERE facebook_message_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.chatbot_sessions (
  id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id        bigint      NOT NULL,
  conversation_id  bigint      NOT NULL,
  status           varchar     NOT NULL DEFAULT 'active',
  current_intent   varchar,
  current_step     varchar,
  context          jsonb       NOT NULL DEFAULT '{}'::jsonb,
  collected_data   jsonb       NOT NULL DEFAULT '{}'::jsonb,
  started_at       timestamptz NOT NULL DEFAULT now(),
  last_activity_at timestamptz,
  ended_at         timestamptz,
  created_at       timestamptz NOT NULL DEFAULT now(),
  updated_at       timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chatbot_sessions_tenant_fkey       FOREIGN KEY (tenant_id) REFERENCES public.tenants(id),
  CONSTRAINT chatbot_sessions_conversation_fkey FOREIGN KEY (conversation_id) REFERENCES public.conversations(id) ON DELETE CASCADE,
  CONSTRAINT chatbot_sessions_status_check CHECK (status IN ('active','paused','ended'))
);
CREATE INDEX IF NOT EXISTS idx_chatbot_sessions_status ON public.chatbot_sessions (tenant_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS uq_chatbot_sessions_conversation ON public.chatbot_sessions (conversation_id);

CREATE TABLE IF NOT EXISTS public.conversation_assignments (
  id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  tenant_id         bigint      NOT NULL,
  conversation_id   bigint      NOT NULL,
  employee_id       bigint      NOT NULL,
  assigned_by       bigint,
  assignment_source varchar     NOT NULL DEFAULT 'automatic',
  reason            text,
  status            varchar     NOT NULL DEFAULT 'assigned',
  assigned_at       timestamptz NOT NULL DEFAULT now(),
  accepted_at       timestamptz,
  ended_at          timestamptz,
  created_at        timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT conversation_assignments_tenant_fkey       FOREIGN KEY (tenant_id) REFERENCES public.tenants(id),
  CONSTRAINT conversation_assignments_conversation_fkey FOREIGN KEY (conversation_id) REFERENCES public.conversations(id) ON DELETE CASCADE,
  CONSTRAINT conversation_assignments_employee_fkey     FOREIGN KEY (employee_id) REFERENCES public.employees(id),
  CONSTRAINT conversation_assignments_assigned_by_fkey  FOREIGN KEY (assigned_by) REFERENCES public.users(id),
  CONSTRAINT conversation_assignments_source_check CHECK (assignment_source IN ('automatic','manual','bot','system')),
  CONSTRAINT conversation_assignments_status_check CHECK (status IN ('assigned','accepted','ended','transferred'))
);
CREATE INDEX IF NOT EXISTS idx_conversation_assignments_active       ON public.conversation_assignments (conversation_id, employee_id) WHERE ended_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_conversation_assignments_conversation ON public.conversation_assignments (conversation_id, assigned_at DESC);
CREATE INDEX IF NOT EXISTS idx_conversation_assignments_employee     ON public.conversation_assignments (employee_id, status);

-- Bảng nghiệp vụ theo tenant → cùng mẫu V0.1 / V9: ENABLE + FORCE RLS, policy tenant_isolation,
-- trigger tenant_identity_immutable, quyền cho crm_app.
-- LƯU Ý: trên DB cũ các bảng này KHÔNG bật RLS và anon/authenticated có toàn quyền. Thành phần
-- chatbot (ghi conversations/messages) phải kết nối bằng vai trò có BYPASSRLS (postgres / service_role)
-- hoặc đặt crm.tenant_id + SET ROLE crm_app — xác nhận trước khi chuyển (08_Rui_ro_Cau_hoi.md, C3).
DO $$
DECLARE t text; seq text;
BEGIN
  FOREACH t IN ARRAY ARRAY['conversations','messages','chatbot_sessions','conversation_assignments'] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', t);
    EXECUTE format('ALTER TABLE public.%I FORCE ROW LEVEL SECURITY', t);
    EXECUTE format('DROP POLICY IF EXISTS tenant_isolation ON public.%I', t);
    EXECUTE format(
      'CREATE POLICY tenant_isolation ON public.%I '
      'USING (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active'')) '
      'WITH CHECK (tenant_id = public.crm_current_tenant_id() AND EXISTS (SELECT 1 FROM public.tenants z WHERE z.id=tenant_id AND z.status=''active''))', t);
    IF NOT EXISTS (SELECT 1 FROM pg_trigger
                   WHERE tgrelid = format('public.%I', t)::regclass AND tgname = 'tenant_identity_immutable') THEN
      EXECUTE format('CREATE TRIGGER tenant_identity_immutable BEFORE UPDATE ON public.%I '
                     'FOR EACH ROW EXECUTE FUNCTION public.crm_guard_identity()', t);
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
      EXECUTE format('GRANT SELECT, INSERT, UPDATE ON public.%I TO crm_app', t);
      seq := pg_get_serial_sequence('public.' || t, 'id');
      IF seq IS NOT NULL THEN EXECUTE format('GRANT USAGE, SELECT ON SEQUENCE %s TO crm_app', seq); END IF;
    END IF;
  END LOOP;
END $$;

-- Phễu lead: bằng chứng thực tế cho từng stage (lịch hẹn, lượt đến, tập thử, hợp đồng, hội viên).
-- security_invoker: người đọc view chịu RLS của bảng gốc như khi đọc thẳng bảng.
CREATE OR REPLACE VIEW public.v_lead_funnel WITH (security_invoker = true) AS
 SELECT l.id AS lead_id,
    l.tenant_id,
    l.branch_id,
    l.customer_id,
    c.full_name,
    c.phone,
    c.facebook_url,
    c.has_phone,
    l.stage,
    l.need_note,
    l.assigned_sale_id,
    l.source_id,
    l.source_detail_id,
    (EXISTS ( SELECT 1
           FROM consultation_appointments a
          WHERE (a.lead_id = l.id))) AS has_appointment,
    (EXISTS ( SELECT 1
           FROM club_visits v
          WHERE (v.lead_id = l.id))) AS has_club_visit,
    ( SELECT count(*) AS count
           FROM bookings b
          WHERE ((b.lead_id = l.id) AND b.is_trial)) AS trial_count,
    (EXISTS ( SELECT 1
           FROM bookings b
          WHERE ((b.lead_id = l.id) AND (b.trial_session_no = 1)))) AS has_fo,
    (EXISTS ( SELECT 1
           FROM bookings b
          WHERE ((b.lead_id = l.id) AND (b.trial_session_no = 2)))) AS has_fa,
    l.won_order_id,
    (EXISTS ( SELECT 1
           FROM members m
          WHERE ((m.customer_id = l.customer_id) AND (m.tenant_id = l.tenant_id)))) AS is_member,
    l.created_at,
    l.closed_at
   FROM (leads l
     JOIN customers c ON ((c.id = l.customer_id)));
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
    GRANT SELECT ON public.v_lead_funnel TO crm_app;
  END IF;
END $$;
