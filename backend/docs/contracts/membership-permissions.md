# Membership Permissions Catalog

**Version:** 1.0.0  
**Status:** Proposed — awaiting P06 approval before seed  
**Date:** 2026-09-17  
**Owner:** BE-00 (contract), HV01 (implementation)

## 1. Current State

Source: `TenantUserPrincipal.java`, `SecurityConfig.java`, service `@PreAuthorize` annotations.

Currently existing permissions used in code:
- `MEMBERSHIP_WRITE` — used for grant, change request submission
- `MEMBERSHIP_APPROVE` — used for approve/reject change requests
- `ACCESS_CHECKIN` — not seen in source but referenced in plan

All other authorization is `hasRole('ADMIN')` bypass.

### Problem with current model
1. `MEMBERSHIP_WRITE` is too broad: grants, freeze requests, usage adjustments all share one permission.
2. `hasRole('ADMIN')` bypasses ALL scope checks — Admin in tenant can do everything regardless of branch.
3. No scope distinction: `hasAuthority('MEMBERSHIP_WRITE')` grants the same power at all branches.
4. Branch roles exist in `TenantUserPrincipal.branchRoles` but are not evaluated by services.

## 2. Proposed Permission Catalog

### 2.1. Member Profile Permissions

| Code | Action | Scope levels | Notes |
|---|---|---|---|
| `MEMBER_READ` | View member profile and summary | assigned, branch, tenant | PT assigned sees minimal; CS sees branch; ops sees tenant if granted |
| `MEMBER_UPDATE` | Edit profile fields | assigned (if granted), branch | Whitelist fields; does NOT include status change |
| `MEMBER_STATUS_CHANGE` | Block/archive member | branch (if granted), tenant (if granted) | Requires reason; does NOT automatically cancel packages |
| `MEMBER_CONTACT_READ` | View full phone/email/identity | assigned (if granted), branch (if granted) | Without this, contacts are masked in response |
| `MEMBER_FINANCE_READ` | View financial summary (balances, debts) | branch (if granted), tenant (if granted) | Does NOT authorize collection/refund actions |
| `MEMBER_EXPORT` | Export member data | branch (if granted), tenant (if granted) | Must respect field mask from other permissions |

### 2.2. Membership Package Permissions

| Code | Action | Scope levels | Notes |
|---|---|---|---|
| `MEMBERSHIP_READ` | View package details, entitlements | assigned, branch, tenant | Filtered by branch access of the package |
| `MEMBERSHIP_GRANT` | Create membership from confirmed order | branch (if granted) | Replaces part of `MEMBERSHIP_WRITE` |
| `MEMBERSHIP_ACTIVATE` | Activate pending package | branch (if granted) | Checks eligibility; policy P02 required |
| `MEMBERSHIP_ASSIGN` | Assign/reassign staff to package | branch | Validates employee branch/job role |

### 2.3. Usage Permissions

| Code | Action | Scope levels | Notes |
|---|---|---|---|
| `MEMBERSHIP_USAGE_READ` | View usage ledger/balance | assigned, branch, tenant | PT sees own-assigned only |
| `MEMBERSHIP_USAGE_ADJUST` | Manual usage adjustment | branch (if granted), tenant (if granted) | Requires reason, key; append-only |

### 2.4. Freeze Permissions

| Code | Action | Scope levels | Notes |
|---|---|---|---|
| `MEMBERSHIP_FREEZE_REQUEST` | Submit freeze request | assigned (if granted), branch | Does NOT extend validity |
| `MEMBERSHIP_FREEZE_APPROVE` | Approve/reject freeze | branch (if granted), tenant (if granted) | Policy P04 limits apply |

### 2.5. Change Request Permissions

| Code | Action | Scope levels | Notes |
|---|---|---|---|
| `MEMBERSHIP_CHANGE_REQUEST` | Submit extension/transfer/upgrade/cancellation/free_activation | assigned (if granted), branch | Replaces part of `MEMBERSHIP_WRITE` |
| `MEMBERSHIP_CHANGE_APPROVE` | Approve/reject change requests | branch (if granted), tenant (if granted) | Policy: requester ≠ approver by default |
| `MEMBERSHIP_CHANGE_APPLY` | Apply approved changes | branch (if granted), tenant (if granted) | Separate from approve; rechecks conditions |

### 2.6. Access Permissions

| Code | Action | Scope levels | Notes |
|---|---|---|---|
| `ACCESS_TOKEN_ISSUE` | Issue QR/card/RFID to participant | branch | Token secret not logged |
| `ACCESS_TOKEN_REVOKE` | Revoke access token | branch | Immediate effect |
| `ACCESS_CHECKIN` | Process check-in/check-out | branch | Validates eligibility at branch |
| `ACCESS_READ` | View access history/active visits | branch, tenant | Scope-filtered |

### 2.7. Admin Permissions

| Code | Action | Scope levels | Notes |
|---|---|---|---|
| `MEMBER_AUDIT_READ` | View audit trail | branch (if granted), tenant (if granted) | Read-only |
| `ACCESS_ASSIGNMENT_MANAGE` | Configure role/permission assignments | tenant | Cannot grant permissions the user doesn't have |

## 3. Legacy Mapping (MEMBERSHIP_WRITE → new permissions)

> **⚠ WARNING:** This mapping is a PROPOSAL. Do NOT auto-seed all new permissions to every role that currently has `MEMBERSHIP_WRITE`. The mapping must be reviewed and approved per role by the project owner (P06).

| Legacy permission | Proposed new permissions | Rationale |
|---|---|---|
| `MEMBERSHIP_WRITE` | `MEMBERSHIP_READ`, `MEMBERSHIP_GRANT`, `MEMBERSHIP_CHANGE_REQUEST`, `MEMBERSHIP_FREEZE_REQUEST` | Split write into specific actions; sensitive actions need separate grants |
| `MEMBERSHIP_APPROVE` | `MEMBERSHIP_CHANGE_APPROVE` | 1:1 but clarified scope |
| `hasRole('ADMIN')` bypass | **REMOVE** | No role should bypass scope checks |

### Per-role proposed mapping (MUST be approved by project owner)

| Role | Current effective | Proposed new grants | Notes |
|---|---|---|---|
| Sale | MEMBERSHIP_WRITE via branch role (assumed) | MEMBER_READ (assigned), MEMBERSHIP_READ (assigned), MEMBERSHIP_CHANGE_REQUEST (assigned) | Cannot approve/apply; sees only assigned customers |
| CS/Receptionist | MEMBERSHIP_WRITE via branch role (assumed) | MEMBER_READ (branch), MEMBER_UPDATE (branch), MEMBERSHIP_READ (branch), MEMBERSHIP_FREEZE_REQUEST (branch), ACCESS_CHECKIN (branch) | Branch scope |
| PT/Trainer | Not clearly assigned | MEMBER_READ (assigned, minimal), MEMBERSHIP_READ (assigned), MEMBERSHIP_USAGE_READ (assigned) | Minimal; only task-relevant data |
| Branch Manager | MEMBERSHIP_WRITE + APPROVE via branch role (assumed) | MEMBER_READ (branch), MEMBER_UPDATE (branch), MEMBER_STATUS_CHANGE (branch), MEMBER_CONTACT_READ (branch), MEMBERSHIP_READ (branch), MEMBERSHIP_GRANT (branch), MEMBERSHIP_ACTIVATE (branch), MEMBERSHIP_CHANGE_APPROVE (branch), MEMBERSHIP_CHANGE_APPLY (branch), MEMBERSHIP_FREEZE_APPROVE (branch), MEMBERSHIP_ASSIGN (branch), MEMBERSHIP_USAGE_ADJUST (branch) | Subject to P06 limits |
| Accountant | MEMBER_FINANCE_READ (assumed) | MEMBER_READ (branch for reconciliation), MEMBER_FINANCE_READ (branch), MEMBERSHIP_READ (branch) | No approve/grant by default |
| Operations | Broad (assumed) | MEMBER_READ (tenant), MEMBER_CONTACT_READ (tenant, if granted), MEMBERSHIP_READ (tenant), MEMBERSHIP_CHANGE_APPROVE (tenant, with limits), MEMBERSHIP_CHANGE_APPLY (tenant, with limits) | Per P06 |
| Admin tenant | Full via hasRole('ADMIN') | `ACCESS_ASSIGNMENT_MANAGE` (tenant) | Does NOT auto-grant business permissions; must be explicitly assigned |

## 4. Scope Evaluation Rules

```
evaluate(user, permission, resource):
  1. Find all grants of `permission` for the user in the active tenant
  2. For each grant, determine scope level (assigned/branch/tenant)
  3. For scope=tenant: allow if resource belongs to tenant
  4. For scope=branch: allow if resource is associated with a branch
     where user has this permission
  5. For scope=assigned: allow if resource is directly assigned to user
     (e.g., staff_assignment, lead assignment)
  6. Multiple grants of same permission with different scopes:
     union of allowed resources (for same permission only)
  7. Permission at branch A does NOT grant permission at branch B
  8. DENY by default if no matching grant found
```

### Implementation notes for HV01:
- `TenantUserPrincipal.branchRoles` already carries branch→roles mapping
- Need: resolve roles→permissions per branch (currently done globally)
- Need: `AuthorizationService.evaluate(userId, permission, resourceBranchId)` 
- Need: for `assigned` scope, check staff_assignments/lead_assignments

## 5. Response Field Masking

| Missing permission | Masked fields | Behavior |
|---|---|---|
| `MEMBER_CONTACT_READ` | `soDienThoai`, `email` | Return masked: `"0912***456"`, `"n***@example.com"` |
| `MEMBER_FINANCE_READ` | `financialSummary`, amounts in package response | Omit fields entirely (null/absent) |
| `MEMBERSHIP_USAGE_READ` | Usage ledger, balance | Omit usage tab data |
| `MEMBER_AUDIT_READ` | Audit trail | Omit audit tab data |

## 6. Dependencies and Timeline

| Permission group | Can be seeded | Implementation ticket | Blocked by |
|---|---|---|---|
| All codes in `permissions` table | After P06 approval | HV01 | P06 |
| `branchRoles` → permission evaluation | Independent | HV01 | Nothing (refactoring) |
| Legacy mapping migration | After P06 approval | HV01 | P06 |
| Field masking | After `MEMBER_CONTACT_READ` etc. exist | HV03/HV04 | HV01 |
| `hasRole('ADMIN')` bypass removal | After new permissions seeded | HV01 | P06 seed |
