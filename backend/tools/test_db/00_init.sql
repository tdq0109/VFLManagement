SET client_encoding = 'UTF8';  -- psql trên Windows mặc định đọc file theo code page của console
-- =============================================================================
-- 00_init — Chuẩn bị DB test cho giống môi trường Supabase (chạy bằng superuser, DB rỗng).
-- Tạo các role Supabase có (anon, authenticated, service_role) và role chạy app crm_app,
-- schema extensions + 3 extension mà migration dùng, search_path và múi giờ như Supabase.
-- =============================================================================
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN CREATE ROLE anon NOLOGIN NOINHERIT; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN CREATE ROLE authenticated NOLOGIN NOINHERIT; END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'service_role') THEN CREATE ROLE service_role NOLOGIN NOINHERIT BYPASSRLS; END IF;
  -- crm_app: giống Supabase — NOLOGIN, không superuser, KHÔNG bypass RLS, NOINHERIT
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
    CREATE ROLE crm_app NOLOGIN NOSUPERUSER NOBYPASSRLS NOINHERIT;
  END IF;
END $$;
GRANT crm_app TO postgres;

CREATE SCHEMA IF NOT EXISTS extensions;
GRANT USAGE ON SCHEMA extensions TO PUBLIC, anon, authenticated, service_role;
CREATE EXTENSION IF NOT EXISTS pgcrypto    WITH SCHEMA extensions;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp" WITH SCHEMA extensions;
CREATE EXTENSION IF NOT EXISTS btree_gist  WITH SCHEMA extensions;

DO $$ BEGIN
  EXECUTE format('ALTER DATABASE %I SET search_path = "$user", public, extensions', current_database());
  EXECUTE format('ALTER DATABASE %I SET TimeZone = %L', current_database(), 'Asia/Ho_Chi_Minh');
END $$;
