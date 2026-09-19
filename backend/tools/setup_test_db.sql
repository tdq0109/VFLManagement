-- Create the isolated test database and roles for BE-13.
--
-- Run ONCE as a superuser against your LOCAL PostgreSQL. It never touches production.
--
--   psql -h 127.0.0.1 -U postgres -f tools/setup_test_db.sql
--
-- Then run the integration suite (see docs/handoffs/BE-13.md):
--
--   set CRM_TEST_DB_PASSWORD=crm_test_pw
--   mvnw test -Dcrm.test.db=true
--
-- Two roles on purpose:
--
--   crm_test  -- owns the schema. Flyway connects as this to run the migrations.
--   crm_app   -- the RUNTIME role, created by SECTION B as NOSUPERUSER NOBYPASSRLS.
--               RLS only proves anything when the application connects as a role that
--               cannot bypass it. Connecting as a superuser silently disables every policy,
--               which is why BE-01's RLS items could never be verified against the
--               production database (its user is the postgres superuser).

-- Drop and recreate so the suite always starts from a known state.

-- Roles are cluster-wide, so crm_app survives dropping the database. SECTION B refuses to
-- run against a crm_app that already has LOGIN (it must be a safe NOLOGIN group), and the
-- integration tests grant it one. Reset that here, otherwise a second run of this script
-- fails inside V0.1 with 'crm_app must be a safe NOLOGIN runtime group'.
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_app') THEN
    ALTER ROLE crm_app NOLOGIN;
  END IF;
END
$$;

DROP DATABASE IF EXISTS crm_test;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'crm_test') THEN
    CREATE ROLE crm_test LOGIN PASSWORD 'crm_test_pw';
  ELSE
    ALTER ROLE crm_test LOGIN PASSWORD 'crm_test_pw';
  END IF;
END
$$;

CREATE DATABASE crm_test OWNER crm_test;

\connect crm_test

-- SECTION B creates crm_app itself (NOLOGIN NOSUPERUSER NOBYPASSRLS) and grants it the
-- privileges the application needs. Give it a password and LOGIN here so the runtime-role
-- tests can actually connect as it.
--
-- SECTION B refuses to proceed if crm_app already has LOGIN, so this runs AFTER migration.
-- Left as a documented follow-up rather than executed here:
--
--   ALTER ROLE crm_app LOGIN PASSWORD 'crm_app_pw';
--
-- See docs/handoffs/BE-13.md for the ordering.

GRANT ALL ON SCHEMA public TO crm_test;
