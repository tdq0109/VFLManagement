# BE-10C Handoff — Upgrade and cancellation: validation and preview only

**Ticket:** BE-10C (branch HV10c)
**Status:** Validation/preview framework complete. **Apply is blocked** and no handler is registered.
**Date:** 2026-09-18
**Depends on:** BE-10A (dispatcher), policy P05

---

## 1. Why apply is not implemented

This ticket's own brief says: *"Nếu P05 chưa chốt, hoàn thiện validation/preview framework và
ghi rõ apply còn blocked."* P05 is open, so that is what was delivered.

Two independent reasons, both recorded rather than worked around:

1. **No approved formula.** An upgrade needs a price-difference rule; a cancellation needs a
   refund/credit rule, a cancellation fee, and a settlement against the order's instalments.
   P05 has decided none of them, and the ticket explicitly forbids inventing them
   ("Không tự đặt công thức quy đổi tiền/lượt hoặc phí hủy").
2. **Nothing to integrate with.** The codebase has `PaymentService` and `OrderService`; there
   is **no credit-note or refund service**. The ticket also forbids standing up a second
   finance service with its own formulas ("Không tạo finance service thứ hai với công thức
   khác"). Writing one here would be inventing both the rule and the accounting.

**Consequence:** `ChangeRequestApplyDispatcher` has no handler for `upgrade` or
`cancellation`, so applying either returns **422 `APPLY_NOT_IMPLEMENTED`** naming the supported
types. No fake `applied` is possible — `ck_membership_change_requests_5` also ties `applied` to
a real `membership_changes` row.

---

## 2. What was delivered — `ChangeImpactPreviewService`

Read-only. It validates the request and describes what applying it would do, so the framework
is ready and the blocker is visible instead of silent.

### Upgrade
- Resolves the target product version **inside the tenant**; a foreign one is a blocker.
- Flags the target being the same as the current version.
- Flags a target with **fewer seats** than the package currently allows.
- Describes the duration change.
- Reports **already-consumed units** as needing a conversion rule — exactly what P05 owes.
- Always adds `P05_REQUIRED` for the price difference. No number is computed.

### Cancellation
- Flags an already-cancelled package.
- Reports token revocation and how many participants are affected.
- Flags outstanding **future bookings**.
- States plainly that **stopping the service is not a refund**, and that "giảm nghĩa vụ"
  (reducing what is still owed) and "hoàn khoản đã thu" (returning money already taken) are
  different acts needing different rules.

`ChangeImpact.blockedOnlyByPolicy()` distinguishes "the data is fine, the decision is missing"
from "the data is wrong" — so when P05 lands it is clear which requests become applicable
immediately.

---

## 3. Files changed

```
New:
  service/membership/apply/ChangeImpactPreviewService.java
  test/service/membership/apply/ChangeImpactPreviewServiceTest.java   (12 tests)
  docs/contracts/examples/error-apply-not-implemented.json
  docs/handoffs/BE-10C.md
```

No contract change and no schema change. **No apply handler component exists for these types —
that absence is the deliverable.**

---

## 4. Tests

```
./mvnw -o test    ->  Tests run: 331, Failures: 0, Errors: 0
```

| Ticket case | Test |
|---|---|
| Rights already used | `consumedRightsAreABlocker` |
| P05 undecided → apply blocked | `upgradeBlockedOnP05`, `cancellationSeparatesRightsFromMoney` |
| Partial refund vs reduction | `cancellationSeparatesRightsFromMoney` |
| Wrong tenant target | `upgradeTargetFromAnotherTenant` |
| Old/new rights | `fewerSeatsIsABlocker` (the seat check only) |
| Read-only | `previewIsReadOnly` |

### Not done — the honest list

Everything the ticket lists for **apply** is absent, because apply is absent:

- No credit/refund integration, no instalment settlement, no debt reconciliation.
- **No test for "failure after the finance step"** — there is no finance step to fail after.
- No test for retry/race on upgrade or cancellation apply, for the same reason. The
  dispatcher-level retry and race behaviour they would inherit is covered by BE-10A.
- Old-rights/new-rights coexistence during an upgrade is described in the preview but enforced
  nowhere, since nothing grants the new rights yet.

---

## 5. What unblocks this

1. **P05 decides**: upgrade price difference, conversion of consumed units, cancellation fee,
   and the rule separating "reduce remaining obligation" from "refund money already collected".
2. **A finance service exists** owning credit notes and refunds, with the formulas from (1).
   BE-10C must call it, not reimplement it.
3. Then add `UpgradeApplyHandler` and `CancellationApplyHandler` implementing
   `ChangeRequestApplyHandler` (BE-10A § 1). The dispatcher picks them up with no other change,
   and this preview service becomes their validation front end.
