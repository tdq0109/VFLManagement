# BE-10B Handoff — Transfer

**Ticket:** BE-10B (branch HV10b)
**Status:** Complete. Apply refuses until the transfer policy is configured — see § 2.
**Date:** 2026-09-18
**Depends on:** BE-10A (dispatcher), BE-09 (typed request), BE-03 (`ensureMemberForCustomer`)

---

## 1. What a transfer does

Hands **one seat** on a package to another customer. Added to the existing dispatcher as a
`ChangeRequestApplyHandler`; nothing in BE-10A changed.

1. Closes the outgoing participant's relationship at the transfer instant (`valid_until = appliedAt`).
2. Opens a new relationship for the recipient from the same instant, carrying the label over.
3. Ensures the recipient has a member profile, reusing one if they already have it.
4. Revokes the outgoing participant's active access tokens.
5. Writes a `membership_changes` row of type `transfer` linking `old_participant_id` →
   `new_participant_id`.

### History is not rewritten

The old `membership_participants` row **stays**, with an end date. `usage_ledger` and
`access_visits` keep pointing at it. Rewriting their `customer_id` would move one person's
attendance and consumption onto another person's name — the ticket forbids it, and it would be
false (`historyIsPreserved`).

### Only the named seat moves

On a family package the other participants are never written (`onlyTheNamedSeatMoves`). The
seat is named by `oldParticipantId`, which BE-09 stores in `proposal` because the table has no
column for it.

---

## 2. Policy — P05

`TransferPolicy` is read from `tenants.settings -> membership.transfer`:

```json
{ "membership": { "transfer": {
    "configured": true,
    "requireRecipientAtSameBranch": false,
    "futureBookingHandling": "BLOCK_TRANSFER",
    "feeApplies": false
} } }
```

Unconfigured → **422 `POLICY_NOT_CONFIGURED`**, which is P05's registered default
("request submission accepted; apply blocked").

**A fee-charging tenant still cannot apply.** `feeApplies: true` is refused, because charging
needs a formula P05 has not supplied and this ticket must not invent one. Better to block than
to bill wrongly (`feePolicyRefusedWithoutFormula`).

---

## 3. Future bookings — the honest limit

There is **no booking service** in this codebase. So the handler offers only the two options
that need no booking engine:

| `futureBookingHandling` | Behaviour |
|---|---|
| `BLOCK_TRANSFER` | Refuse while the outgoing participant holds future bookings, naming the count |
| `LEAVE_WITH_OUTGOING` | Transfer anyway; report the bookings as a follow-up |

Reassigning a booking to the new participant would mean moving a held unit between
entitlements, which is booking logic and is deliberately not invented here. **Nothing is
silently cancelled and no held unit is silently released** — `futureBookingsReportedWhenLeft`
asserts the booking repository is never written.

---

## 4. Files changed

```
New:
  service/membership/apply/TransferApplyHandler.java
  service/membership/transfer/TransferPolicy.java
  service/membership/transfer/TransferPolicyProvider.java
  test/service/membership/apply/TransferApplyHandlerTest.java   (17 tests)
  docs/handoffs/BE-10B.md

Modified:
  M repository/AccessTokenRepository.java  (active tokens by participant)
  M repository/BookingRepository.java      (future bookings by participant)
```

No contract change: `transfer` was already a declared request type and apply was already a
declared endpoint. `supportedTypes()` now reports it.

---

## 5. Tests

```
./mvnw -o test    ->  Tests run: 331, Failures: 0, Errors: 0
```

| Ticket case | Test |
|---|---|
| Retry / concurrency / rollback | inherited from BE-10A (`replayIsNoOp`, `raceIsCaughtUnderTheLock`, `handlerFailureRollsBack`) |
| Old token | `tokensAreRevoked` |
| Future bookings | `futureBookingsBlock`, `futureBookingsReportedWhenLeft` |
| Usage history | `historyIsPreserved` |
| Transfer one participant | `onlyTheNamedSeatMoves` |
| Wrong tenant | `recipientMustExistInTenant` |
| Financial impact per policy | `feePolicyRefusedWithoutFormula` |

### Not done

- **No PostgreSQL test.** The unique index
  `(tenant_id, membership_id, customer_id, valid_from)` — which is what makes a retried apply
  collide instead of opening a second seat — and `ck_membership_participants_2` are unverified
  against a real database.
- **Booking reassignment** is not implemented (§ 3).
- **No transfer fee** is charged or recorded.
