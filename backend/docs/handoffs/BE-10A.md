# BE-10A Handoff — Apply dispatcher, extension and free activation

**Ticket:** BE-10A (branch HV10a)
**Status:** Complete. Apply refuses in production until P06 seeds `MEMBERSHIP_CHANGE_APPLY` — see § 6.
**Date:** 2026-09-18
**Depends on:** BE-09 (requests), BE-06 (eligibility), BE-07 (packages)

---

## 1. The interface BE-10B/C/D reuse

Adding a request type means adding one `@Component`. The dispatcher discovers it, and nothing
else changes.

```java
@Component
@RequiredArgsConstructor
public class TransferApplyHandler implements ChangeRequestApplyHandler {

    @Override public String requestType() { return "transfer"; }

    @Override public ApplyResult apply(ApplyContext context) {
        // context.request(), context.membership() — both already row-locked
        // context.appliedAt()                    — the one instant for this application
        MembershipChange change = ...;           // write the source record
        return ApplyResult.of(change);
    }
}
```

**The dispatcher owns, and a handler must not repeat:**
permission (`MEMBERSHIP_CHANGE_APPLY` at the package's branch) · row locks on request and
package · request is `approved` · `effective_at` has passed · package unchanged since the
request · the single transition to `applied` · `applied_change_id` + `applied_at` · the audit
entry · the idempotent replay.

**A handler owns:** type-specific validation, the mutation, and the `membership_changes` row.

**A handler must not:** open a transaction, set the request's status, call `now()` (use
`context.appliedAt()`), or return without a change row — `ck_membership_change_requests_5` ties
`applied` to a real change, so a handler that produces none cannot mark anything applied
(`noChangeMeansNotApplied`).

`ApplyResult.followUps()` carries work the handler deliberately did **not** do because it
belongs to another owner. It is audited and logged rather than silently skipped.

---

## 2. Java vs SQL — the split the ticket asks for

The design SQL (SECTION B of `CRM_Phase_1_v2_migration.sql`) defines three relevant objects.
**None of them exists at runtime**: SECTION B has never been applied, because Flyway is not
wired (BE-03 § 1.1). Verified by reading the file, not assumed.

| Object | Owner | Behaviour now |
|---|---|---|
| `crm_assert_request_applicable(request_id)` | **SQL when present, Java when not** | `RequestApplicabilityGuard` probes `pg_proc` once. Present → delegate. Absent → run the identical checks in Java with the same `FOR UPDATE` locks. |
| `crm_record_free_activation_win(request_id, actor_id)` | **SQL, always** | The application never writes `lead_stage_history` or `leads.won_*`. When the helper is absent the win is simply not recorded, and that is reported as a follow-up. |
| `membership_request_lifecycle` trigger | **SQL, always** | Java's transitions are a subset of what it allows, so adopting it later changes nothing. |

**Nothing is owned by both.** The guard only asserts and locks — it never mutates, never
extends validity, never writes an event — so turning the SQL layer on later cannot produce a
double application. The mutation is always Java's; the lead win is always SQL's.

`delegatesToSqlWhenPresent` and `assertsInJavaWhenAbsent` pin both paths.

### The free-activation win: an ordering note

`crm_record_free_activation_win` requires the request to be `status = 'applied'`. The
dispatcher sets that **after** the handler returns, so within one transaction the row is not
yet updated and calling the helper mid-transaction would fail its own check. The handler
therefore always reports the win as a follow-up rather than attempting it.

Closing this properly needs an after-commit hook (`TransactionSynchronization.afterCommit`)
that calls the helper once it exists. That is **not implemented** — it would be dead code
against a schema where the function is absent, and guessing at the hook's failure semantics
without the function to test against is worse than reporting the gap. Recorded for whoever
adopts SECTION B.

---

## 3. Extension

Moves `valid_until` out to the approved date, on the **existing** package.

- Refuses a date that is not after the current one (`EXTENSION_NOT_FORWARD`) — shortening a
  package is a different act with different consequences.
- Refuses a package that was never activated (no validity to extend).
- **Never creates a second package.** No new membership row, no `previous_membership_id`, no
  order. That is renewal (BE-10D), which is a new sale with its own money; conflating them
  would give a customer a new cycle nobody sold (`extensionDoesNotCreateANewPackage`).
- The change row carries the request's **client** idempotency key, so a retried apply collides
  on `(tenant_id, idempotency_key)` rather than writing a second change.

## 4. Free activation

The only legitimate way to activate a zero-price package — BE-06 refuses the direct route
precisely so that this approval is the control.

- **No fake receipt.** No payment, no allocation, nothing marked confirmed. The handler has no
  payment repository; there is nothing it could write.
- **The sale must be genuinely free**: `gross_amount = 0` (or a gift line) on a `confirmed`
  order — the same condition `crm_record_free_activation_win` enforces. A paid package cannot
  be smuggled through this path (`paidPackageCannotBeFreeActivated`).
- **Approval waives the money and nothing else.** The activation conditions are re-evaluated
  and anything outside `{PAYMENT_RATIO, FREE_APPROVAL, CONTRACT_SIGNED, NO_DEBT_BLOCK,
  START_DATE}` still blocks — a blocked member profile stops it (`approvalWaivesOnlyMoney`).
- Zero-duration is refused rather than activated to expire immediately.

---

## 5. Files changed

```
New:
  service/membership/apply/ChangeRequestApplyHandler.java    (the extension point)
  service/membership/apply/ApplyContext.java
  service/membership/apply/ApplyResult.java
  service/membership/apply/ChangeRequestApplyDispatcher.java
  service/membership/apply/RequestApplicabilityGuard.java
  service/membership/apply/ExtensionApplyHandler.java
  service/membership/apply/FreeActivationApplyHandler.java
  repository/SqlHelperRepository.java                        (pg_proc probe + helper calls)
  test/service/membership/apply/ChangeRequestApplyDispatcherTest.java  (18 tests)
  test/service/membership/apply/ApplyHandlersTest.java                 (14 tests)
  docs/handoffs/BE-10A.md

Modified:
  M controller/membership/ChangeRequestController.java   (POST /{id}/apply)
  M repository/MembershipChangeRequestRepository.java    (lockByTenantIdAndId)
  M repository/MembershipRepository.java                 (lockByTenantIdAndId)
  M test/controller/membership/ChangeRequestContractTest.java (dispatcher mocked in the slice)
```

**Contract:** `POST /membership-change-requests/{id}/apply` was already declared by BE-00; it
now has an implementation. No schema or envelope change.

---

## 6. Tests

```
./mvnw -o test
Tests run: 285, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

| Ticket case | Test |
|---|---|
| Stale | `staleMembershipRefused` |
| Not yet effective | `notYetEffective` |
| Apply without approval | `unapprovedCannotBeApplied` |
| Missing permission | `applyNeedsItsOwnPermission` |
| Repeated key / race | `replayIsNoOp`, `raceIsCaughtUnderTheLock`, `lockPrecedesDecisiveRead` |
| Rollback mid-way | `handlerFailureRollsBack` |
| Extension ≠ renewal | `extensionDoesNotCreateANewPackage` |
| No fake applied | `noChangeMeansNotApplied`, `unsupportedTypeIsRefused` |
| SQL/Java split | `delegatesToSqlWhenPresent`, `assertsInJavaWhenAbsent` |

**A bug the tests caught:** the loser of a concurrent apply originally got
`CHANGE_REQUEST_NOT_APPROVED` — true but useless to a client that simply retried. The
dispatcher now locks and re-reads the status *before* asserting, so a race is an idempotent
replay (`raceIsCaughtUnderTheLock`).

### Not done

- **No PostgreSQL test.** The `FOR UPDATE` locks, the `pg_proc` probe, and the
  `(tenant_id, idempotency_key)` unique index on `membership_changes` are all unverified
  against a real database. `handlerFailureRollsBack` proves the dispatcher does not *write* the
  applied status on failure; it does **not** prove transactional rollback, which needs a real
  transaction manager.
- **The after-commit free-activation win is not implemented** (§ 2).

---

## 7. Open policy and blockers

| Item | Status |
|---|---|
| **P06** | **OPEN and blocking.** `MEMBERSHIP_CHANGE_APPLY` is deliberately **not** aliased to a seeded code, for the same reason BE-09 did not alias `MEMBERSHIP_CHANGE_APPROVE`: who may apply a change is exactly what P06 decides, and self-granting it in code would be taking that decision. **Apply therefore refuses for everyone in a running system today.** The tests grant it to a mock. |
| SECTION B adoption | The guard, the free-activation win and the lifecycle trigger all behave correctly either way, but none of the SQL path has been executed. |
| Flyway runner | Still not wired; blocks SECTION B and every migration. |

---

## 8. Remaining BE-10 branches

**BE-10B (transfer), BE-10C (upgrade/cancellation) and BE-10D (renewal) are not implemented.**
The dispatcher refuses those types with `APPLY_NOT_IMPLEMENTED` rather than reporting a fake
`applied` (`unsupportedTypeIsRefused`), and `supportedTypes()` reports exactly
`["extension", "free_activation"]` so the FE can avoid offering a dead button.

What each still needs, from reading their tickets against this codebase:

- **10B (transfer)** — needs `membership_participants` close/open semantics, `ensureMemberForCustomer`
  (exists, BE-03), access-token revocation (`AccessToken.revokedAt`, exists) and a decision on
  future bookings inside the transferred window. The booking side has no service yet, so the
  handler would have to either leave bookings alone or block; that is a policy call.
- **10C (upgrade/cancellation)** — blocked on **P05**. Its own ticket says so: "Nếu P05 chưa
  chốt, hoàn thiện validation/preview framework và ghi rõ apply còn blocked." The preview
  framework exists (BE-09 § 6) and already reports `impactPolicyBlocked: true`. There is no
  credit/refund service in the codebase to integrate with, so the finance half cannot be built
  against anything real.
- **10D (renewal)** — needs order creation through the sales contract, then the existing grant.
  `OrderService` exists but renewal orchestration and the renewal policy (start date, overlap)
  do not.

None of these was started, so none is half-built. Each is a clean next ticket on top of the
interface in § 1.
