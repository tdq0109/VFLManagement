# Membership Contract Decisions

**Version:** 1.0.0  
**Status:** Locked by BE-00  
**Date:** 2026-09-17

## 1. Profile vs Package (Hồ sơ vs Gói)

### Domain Distinction

| Concept | DB Table | Route | Java DTO prefix | FE Type prefix | Notes |
|---|---|---|---|---|---|
| Member profile (hồ sơ hội viên) | `members` + `customers` | `/api/v1/memberships` | `HoiVien*` (legacy) | `HoiVien` | 1:1 with customer; statuses: active/blocked/archived |
| Membership package (gói đã cấp) | `memberships` + children | `/api/v1/membership-plans` | `Membership*` | `GoiHoiVien` | One member → many packages; statuses: pending/active/frozen/expired/cancelled/exhausted |
| Change request (yêu cầu thay đổi) | `membership_change_requests` | `/api/v1/membership-change-requests` | `ChangeRequest*` | `YeuCauGoiHoiVien` | statuses: requested/approved/rejected/cancelled/applied |

### Key Rules

- **Route `/api/v1/memberships`** is member profile, NOT membership package. Do NOT rename.
- **Route `/api/v1/membership-plans`** is granted package. Do NOT rename to `/members` or `/memberships/{id}/packages`.
- A member profile is created when a membership package is granted (via order), not independently by default (see P01 below).
- `memberId` refers to the `members` table row; `membershipId` refers to the `memberships` table row; `customerId` refers to the `customers` table row. These are distinct and MUST NOT be used interchangeably.

## 2. Enum Values (locked to DBML checks)

### Member Status (profile)
```
active | blocked | archived
```
- FE uses slugified Vietnamese: `dang-hoat-dong` / `bi-khoa` / `luu-tru`
- Current FE has `tam-dung` (frozen), `het-han` (expired), `huy` (cancelled) — these are PACKAGE states leaked into profile. Must be corrected in HV03/HV04.
- HoiVienService currently maps `tam-dung → frozen`, `het-han → expired`, `huy → cancelled` which will fail DB check constraint `ck_members_1`.

### Membership Status (package)
```
pending | active | frozen | expired | cancelled | exhausted
```

### Change Request Type
```
extension | transfer | upgrade | cancellation | free_activation
```
- Note: current ChangeRequestDTO comment says "cancel" but DBML uses "cancellation".

### Change Request Status
```
requested | approved | rejected | cancelled | applied
```
- `approved ≠ applied`: approval does not change package rights. Apply is a separate action.

### Freeze Status
```
requested | approved | rejected | cancelled
```
- Current MembershipFreeze entity uses `requested` as default — correct.

### Membership Change Type (applied changes log)
```
activation | freeze_extension | extension | transfer | upgrade | cancellation | correction
```

### Usage Ledger Entry Type
```
grant | bonus | consume | reversal | adjustment
```

### Access Token Type
```
qr | rfid | barcode
```

### Access Attempt Result
```
allowed | denied
```

### Staff Assignment Role
```
care_sale | trainer
```

### Usage Kind (entitlement)
```
access | class | pt
```

## 3. ID Strategy for DTOs

| Context | Wire format | Java internal | Notes |
|---|---|---|---|
| Profile (HoiVien*) existing | `"id": "123"` (string) | Long | Already string in HoiVienResponse |
| Package (Membership*) planned | `"id": "456"` (string) | Long | Currently numeric Long in MembershipResponse — **breaking change**, migrate in HV02 |
| Change Request planned | `"id": "789"` (string) | Long | Currently returns entity directly — must use DTO |
| All new module DTOs | String decimal representation | Long | BigInt safety; JS Number max 2^53 |
| Auth IDs (userId, tenantId) | Number (legacy) | Long | Do NOT change in this phase; validate separately in HV01 |

### Breaking Change: Membership ID format
- **Current:** `MembershipResponse.id` is `Long` → serialized as JSON number
- **Target:** string decimal like profile IDs
- **Migration:** HV02 adapter handles both; FE must not use `===` on numeric IDs

## 4. Money Convention

| Rule | Detail |
|---|---|
| Java type | `BigDecimal` always; never `double`/`float` |
| Wire format | `"amount": "150000.00"` — JSON string with decimal notation + `"currency": "VND"` |
| Rounding | VND has 0 decimal places; use `HALF_UP` for intermediate calculations |
| FE display | Use `Intl.NumberFormat` or dedicated formatter; never JS floating-point arithmetic for money |
| Financial visibility | `MEMBER_FINANCE_READ` required to see amounts; response excludes money fields if permission absent |
| Collect/refund | Separate permissions from viewing; seeing a balance does not authorize collection |

## 5. Time Convention

| Rule | Detail |
|---|---|
| Timestamps | ISO-8601 with offset: `"2026-09-17T10:30:00+07:00"` |
| Date of birth | `YYYY-MM-DD` string; never converted to UTC datetime |
| Validity intervals | `[validFrom, validUntil)` — half-open; expired exactly at `validUntil` |
| Branch timezone | Configured per branch; display conversion is FE responsibility using branch config |
| Java types | `OffsetDateTime` for timestamps; `LocalDate` for dates; `LocalTime` for time-of-day |

## 6. Version / Concurrency

| Rule | Detail |
|---|---|
| Optimistic locking | Package DTO returns `"version"` or `"updatedAt"` from the actual record |
| Command payload | Client sends `"expectedVersion"` matching the last-known value |
| Conflict response | HTTP 409 with `code: "STALE_VERSION"` |
| **Anti-pattern** | Do NOT use `OffsetDateTime.now()` as `expectedMembershipUpdatedAt` (current ChangeRequestService does this — must fix in HV09) |

## 7. Idempotency Key

| Rule | Detail |
|---|---|
| Source | Client generates per-operation; keeps same key on retry/refresh |
| Format | Max 150 chars; suggested: `{action}:{entityId}:{clientGeneratedUUID}` |
| BE validation | Lookup `tenant_id + idempotency_key`; if found and payload matches → return same result; if found and payload differs → 409 `IDEMPOTENCY_CONFLICT` |
| **Anti-pattern** | Do NOT generate `UUID.randomUUID()` per server call (current ChangeRequestService does this — must fix in HV09) |

## 8. Response Envelope

| API group | Envelope | Pagination |
|---|---|---|
| Profile (`/memberships`) | Flat JSON `{ items, page, pageSize, total, totalPages }` | `page` from 1 (UI convention) |
| Package (`/membership-plans`) | `ApiResponse<T>` `{ success, data, message, timestamp }` | `PageResponse` inside `data`: `page` from 0 (Spring convention); FE adapter maps `page+1` |
| Change requests | `ApiResponse<T>` | Same as package |
| Access | `ApiResponse<T>` | Same as package |

### FE Adapter Requirement (HV02)
- Profile API: direct response
- Package/Request/Access API: unwrap `.data` from `ApiResponse`
- Page number: `page+1` for display
- Do NOT change the global HTTP client to auto-unwrap — it would break profile API

## 9. Error Response Target Format

```json
{
  "status": 400,
  "title": "Bad Request",
  "detail": "Customer not found in this tenant",
  "code": "CUSTOMER_NOT_FOUND",
  "errors": {
    "customerId": ["Customer does not exist or is not accessible"]
  },
  "traceId": "abc-123-def"
}
```

| Status | Usage |
|---|---|
| 400 | Invalid input, validation errors |
| 401 | Not authenticated |
| 403 | Authenticated but action forbidden (wrong permission/scope/branch) |
| 404 | Entity not found or outside tenant/scope |
| 409 | State conflict, stale version, idempotency conflict |
| 422 | Policy violation (business rule prevents action) |
| 500 | Unexpected server error (no sensitive details) |

### Current Gap
GlobalExceptionHandler returns `Map<String, Object>` with `{ timestamp, status, error, message }`. Target ProblemDetails format is different. HV02 migrates the error handler; during transition both shapes must be parseable by FE `ApiError.fromResponse`.

## 10. Identity Lookup for Grant

- **Grant command** takes `orderItemId` (confirmed order item) + `customers` to identify participants.
- Customer is **selected from existing** records, NOT created inline during grant.
- Member profile creation is a side-effect of grant: if customer has no member record, grant creates one.
- Payer ≠ user: `customerId` on the order is the payer; participant `customerId` on `membership_participants` is the user.
- **No memberId in grant request**: the member record is an output, not an input.

## 11. allowedActions Pattern

Package detail response includes:
```json
{
  "id": "456",
  "status": "active",
  "allowedActions": {
    "activate": { "allowed": false, "reason": "ALREADY_ACTIVE" },
    "freeze": { "allowed": true },
    "requestExtension": { "allowed": true },
    "requestTransfer": { "allowed": true },
    "requestUpgrade": { "allowed": true },
    "requestCancellation": { "allowed": true },
    "adjustUsage": { "allowed": false, "reason": "NO_PERMISSION" }
  }
}
```

- `allowed: false` MUST include a `reason` code.
- FE uses `allowedActions` to show/hide buttons; FE does NOT compute eligibility.
- BE always rechecks on command submission regardless of what `allowedActions` said at read time.

## 12. Breaking Changes Register

| Change | Current | Target | Affected | Migration |
|---|---|---|---|---|
| Member status enum | frozen/expired/cancelled in FE/service | blocked/archived only | FE types, HoiVienService mapping | HV03: new mapping; HV04: FE update |
| Package ID type | JSON number | JSON string | FE consumption | HV02: adapter handles both |
| Error format | `{ message, status, error }` | ProblemDetails | FE ApiError | HV02: parse both |
| Entity in response | ChangeRequest/Freeze/AccessToken/Visit as JPA entity | DTO only | All consumers | Each ticket converts |
| Idempotency key | Server-generated UUID | Client-provided | FE command forms | HV02/HV05/HV09 |
| Expected version | `OffsetDateTime.now()` | Actual record version | ChangeRequestService | HV09 |

## 13. Policy Decision Register

| Code | Decision | Status | Default if unresolved | Deciding party | Affected tickets |
|---|---|---|---|---|---|
| P01 | Manual member creation allowed? | **OPEN** | Deny; member created only via grant | Project owner | HV03, HV05 |
| P02 | Activation start date, payment ratio threshold, contract signing, debt tolerance | **OPEN** | Deny activation; return `NOT_READY` with reasons | Project owner | HV06, HV11 |
| P03 | Family/shared/per-person/bearer: participant rules | **OPEN** | Single participant per instance; bearer disabled | Project owner | HV05, HV07 |
| P04 | Freeze: max days/count, day calculation, extension, fee, schedule impact | **OPEN** | Freeze submission accepted; approve/apply blocked | Project owner | HV08 |
| P05 | Extension/renew/upgrade/transfer/cancel: financial formulas | **OPEN** | Request submission accepted; apply blocked | Project owner | HV10 |
| P06 | Permission matrix: who approves what, limits, self-approval, exceptions | **OPEN** | Reject approve/apply unless explicitly granted | Project owner | HV01, HV09, HV10 |
| P07 | Privacy: contact visibility, PT scope, financial data, export | **OPEN** | Mask contacts; deny finance; deny export | Project owner | HV01, HV04, HV12 |
| P08 | Access: multi-package selection, re-entry, open visit, debt/freeze check, usage deduction | **OPEN** | Deny check-in; return reason | Project owner | HV06, HV11 |
| P09 | UI scope: which screens in this phase, export toggle, role admin location | **OPEN** | All UI except export; role admin uses existing area | Project owner | HV04, HV09, HV12 |

> **Rule:** Code that depends on an OPEN policy MUST refuse the action with a clear error code (e.g., `POLICY_NOT_CONFIGURED`) rather than defaulting to allow or silently succeeding.
