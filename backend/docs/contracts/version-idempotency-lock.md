# Version, Idempotency, and Lock Convention

**Ticket:** BE-01  
**Status:** Active  
**Applies to:** All command (write) operations across membership, order, lead, and related aggregates.

## 1. Optimistic Version Check

### Strategy
- All mutable entities use `updated_at` (OffsetDateTime) as the optimistic lock sentinel.
- **No JPA `@Version` annotation** — we use manual check to avoid auto-increment behavior and maintain control over versioning semantics.

### Flow
1. Client reads entity → response includes `updatedAt` (ISO-8601).
2. Client sends command → payload includes `expectedUpdatedAt` matching the last read value.
3. Service loads entity, calls `VersionCheck.assertNotStale(entity.getUpdatedAt(), command.getExpectedUpdatedAt())`.
4. If stale → `StaleVersionException` → 409 `STALE_VERSION`.
5. If match → proceed with mutation. `@PreUpdate` sets `updated_at = now()`.

### DTO convention
```java
// Command DTOs that mutate state MUST include:
private OffsetDateTime expectedUpdatedAt;  // null = skip version check (first-writer-wins)
```

### Edge cases
- `expectedUpdatedAt = null` → skip version check. Use for operations where first-writer-wins is acceptable (e.g., status transitions with their own idempotency).
- Clock skew: `updated_at` is set by PostgreSQL `now()` in `@PreUpdate`. Client timestamps are never trusted for versioning — only the server-provided `updatedAt` from the previous read.

## 2. Idempotency

### Strategy
- Client generates `idempotencyKey` per operation.
- Format: `{action}:{entityId}:{uuid}` (max 150 chars).
- Stored in the entity table (e.g., `membership_change_requests.idempotency_key`).
- DB enforces uniqueness via `UNIQUE (tenant_id, idempotency_key)` per table.

### Flow
1. Client generates key: `ext:1001:b2c3d4e5-f6a7-8901-bcde-f12345678901`.
2. Client sends command with key.
3. Service checks: does a row with this key already exist for this tenant?
   - **Yes, same result** → return the existing result (HTTP 200, not 201).
   - **Yes, different payload** → `IdempotencyConflictException` → 409 `IDEMPOTENCY_CONFLICT`.
   - **No** → proceed with creation, store key.

### Anti-patterns to avoid
- ❌ Server generates `UUID.randomUUID()` — not idempotent, every retry creates a new record.
- ❌ Using request timestamp as key — not unique enough.
- ❌ Omitting the key for any create/submit operation.

### Tables with idempotency_key
| Table | Column | Index |
|---|---|---|
| `memberships` | `idempotency_key` | `UNIQUE (tenant_id, idempotency_key)` |
| `membership_change_requests` | `idempotency_key` | `UNIQUE (tenant_id, idempotency_key)` |
| `payments` | `idempotency_key` | `UNIQUE (tenant_id, idempotency_key)` |

## 3. Lock Ordering

### Purpose
Prevent deadlocks when cross-aggregate operations acquire row locks.

### Global lock order (by table)
Operations MUST acquire `SELECT ... FOR UPDATE` locks in this order:

| Priority | Table | Lock by |
|---|---|---|
| 1 | `tenants` | Implicit via RLS (no explicit lock needed) |
| 2 | `members` | `member_id` ascending |
| 3 | `memberships` | `membership_id` ascending |
| 4 | `membership_entitlements` | `entitlement_id` ascending |
| 5 | `orders` | `order_id` ascending |
| 6 | `leads` | `lead_id` ascending |
| 7 | `membership_change_requests` | `request_id` ascending |

### Rules
- **Within aggregate:** Lock parent first, then children (e.g., lock membership before entitlements).
- **Cross aggregate:** Follow the global order (e.g., lock member before membership before order).
- **Multiple rows in same table:** Lock by ascending ID to prevent AB/BA deadlocks.
- **Read-only operations:** No `FOR UPDATE` needed; use snapshot isolation.

### Example: Grant membership
```
1. SELECT member FOR UPDATE WHERE id = :memberId
2. INSERT membership (sets updated_at, idempotency_key)
3. INSERT membership_entitlements
4. INSERT usage_ledger (grant entries)
```

### Example: Approve change request + apply
```
1. SELECT membership FOR UPDATE WHERE id = :membershipId
2. SELECT membership_change_request FOR UPDATE WHERE id = :requestId
3. UPDATE membership (extend/transfer/etc.)
4. UPDATE request status = 'applied'
```

## 4. Utility Classes

### `VersionCheck`
```java
VersionCheck.assertNotStale(entity.getUpdatedAt(), command.getExpectedUpdatedAt());
// Throws StaleVersionException → 409 STALE_VERSION
```

### Exception mapping
| Exception | HTTP | Code |
|---|---|---|
| `StaleVersionException` | 409 | `STALE_VERSION` |
| `IdempotencyConflictException` | 409 | `IDEMPOTENCY_CONFLICT` |
| `InsufficientScopeException` | 403 | `INSUFFICIENT_PERMISSION` |
