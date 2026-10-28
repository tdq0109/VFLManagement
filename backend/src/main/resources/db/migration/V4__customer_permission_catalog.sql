-- V4: permission catalog for the customer module.
--
-- Catalog only. This migration adds the permission CODES and nothing else: it grants them to
-- no role and to no tenant, because who gets what is a per-tenant decision (P06) and belongs
-- in data, not in a schema migration. `permissions` is global (code is unique, there is no
-- tenant_id), which is exactly why the catalog can live here while the grants cannot.
--
-- Demo grants for the seeded roles live in tools/demo_role_grants.sql, deliberately separate
-- from the P01 switch and from the demo packages, so turning one on never drags the others in.
--
-- ════════════════════════════════════════════════════════════════════
-- Why five codes and not two
-- ════════════════════════════════════════════════════════════════════
--
-- "Customers I am assigned" is narrower than "customers at my branch", and both are narrower
-- than "every customer in the tenant". If the code asked "is this user a STAFF?" to tell those
-- apart, the policy would be hard-coded in Java and every change would need a deploy. Instead
-- the REACH is the permission, and the role→permission mapping expresses the policy:
--
--   CUSTOMER_READ_ASSIGNED   only customers currently assigned to me
--   CUSTOMER_READ            any customer at a branch I hold the grant for
--   CUSTOMER_WRITE_ASSIGNED  update only customers currently assigned to me
--   CUSTOMER_WRITE           update any customer at a branch I hold the grant for
--   CUSTOMER_CREATE          take on a NEW customer at a branch I hold the grant for
--   CUSTOMER_LOOKUP          minimal cross-branch existence check, for duplicate prevention
--
-- Creating is split from updating because they are different actions with different reach. A
-- salesperson meets new people and must be able to take them on, while still only editing the
-- customers assigned to them; collapsing both into CUSTOMER_WRITE would force a choice between
-- "cannot take on a customer" and "can edit everyone at the club". There is no
-- CUSTOMER_CREATE_ASSIGNED: nothing is assigned yet at creation, so such a grant would have no
-- limit at all.
--
-- Tenant-wide reach is not a sixth code: it is the same code granted at TENANT scope through
-- tenant_user_roles, which is what "assignment rõ ràng" means for a director.
--
-- CUSTOMER_LOOKUP is deliberately small. Preventing a duplicate person needs to know THAT a
-- match exists somewhere in the tenant, not to read that person's record. Anything that
-- returns a full customer must require CUSTOMER_READ at a branch the caller holds.
--
-- There is no ADMIN bypass anywhere: a role named ADMIN reaches exactly what its
-- role→permission rows say, like every other role.

INSERT INTO permissions (code, description, created_at, updated_at) VALUES
  ('CUSTOMER_READ',
   'Xem khách hàng tại các CLB được cấp quyền',
   now(), now()),
  ('CUSTOMER_WRITE',
   'Sửa khách hàng tại các CLB được cấp quyền',
   now(), now()),
  ('CUSTOMER_CREATE',
   'Tiếp nhận khách hàng mới tại các CLB được cấp quyền',
   now(), now()),
  ('CUSTOMER_READ_ASSIGNED',
   'Chỉ xem khách hàng đang được phân công cho mình',
   now(), now()),
  ('CUSTOMER_WRITE_ASSIGNED',
   'Chỉ sửa khách hàng đang được phân công cho mình',
   now(), now()),
  ('CUSTOMER_LOOKUP',
   'Tra cứu tối thiểu liên CLB để chống tạo trùng khách hàng; chỉ trả về dấu hiệu trùng, không trả hồ sơ',
   now(), now())
ON CONFLICT (code) DO NOTHING;
