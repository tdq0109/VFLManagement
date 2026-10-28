# BE-10D Handoff — Renewal

**Ticket:** BE-10D (branch HV10d)
**Status:** Complete. Refuses until the renewal policy is configured — see § 3.
**Date:** 2026-09-18
**Depends on:** BE-05 (grant), BE-06 (activation), existing `OrderService`

---

## 1. Renewal is a sale, not a change request

`ck_membership_change_requests_1` lists exactly `extension`, `transfer`, `upgrade`,
`cancellation`, `free_activation` — there is deliberately **no `renewal` type**. A renewal
creates a new package that has to be sold and paid for; an extension lengthens the one that
exists.

So renewal does not go through the change-request workflow at all. It is its own orchestration
at `POST /api/v1/membership-plans/{id}/renewals`, and `RenewalOrchestrationService` is not a
`ChangeRequestApplyHandler`.

**The rule the ticket is most emphatic about** — *"Không cộng hạn gói cũ và đồng thời cấp gói
mới cho cùng yêu cầu"* — is structural here: the service never writes the source membership at
all (`doesNotExtendTheSource` asserts `membershipRepository.save` is never called). Billing once
and delivering twice is not reachable.

---

## 2. What it does, in the schema's own terms

1. Validates the source package (same tenant, not cancelled) and the target product version
   (same tenant).
2. Opens or **reuses** a renewal opportunity: a `leads` row with
   `opportunity_type = 'renewal'` and `source_membership_id`. `ck_v2_lead_source` requires that
   link for any non-`new_sale` opportunity, so the source is recorded by the schema, not by a
   side table.
3. Creates a **draft** order through the existing `OrderService`, linked to that lead.

It stops there. It does **not** confirm the order, record a payment, or grant
(`doesNotConfirmMoney`). The response tells the caller what happens next.

### Traceability of the new cycle

When the order is later confirmed and granted, `MembershipGrantService` reads
`order → lead`, and if the lead is a renewal it sets the new membership's
`previous_membership_id` to the lead's `source_membership_id`. So the new cycle points back at
the one it renews without a second mechanism, and `ck_memberships_6` (a package cannot point at
itself) is satisfied because the source is always an older package.

This is the one change BE-10D made outside its own package: `MembershipGrantService` gained a
`renewalSource(order)` helper, and `OrderItemRepository`'s fetch graph now loads
`order.lead.sourceMembership`.

---

## 3. Policy

`RenewalPolicy` is read from `tenants.settings -> membership.renewal`:

```json
{ "membership": { "renewal": {
    "configured": true,
    "startRule": "AFTER_SOURCE_ENDS",
    "allowOverlap": false,
    "openWindowDays": 60
} } }
```

Unconfigured → **422 `POLICY_NOT_CONFIGURED`**. Guessing would either give the member free days
or take paid days away.

| Setting | Effect |
|---|---|
| `startRule: AFTER_SOURCE_ENDS` | The new cycle is projected to start when the source ends; the member keeps every day they paid for and the cycles do not overlap |
| `startRule: ON_ACTIVATION` | Starts whenever the new package is activated. With `allowOverlap: false` this is refused while the source still runs (`RENEWAL_WOULD_OVERLAP`) |
| `openWindowDays` | How early a renewal may be started; beyond it, `RENEWAL_TOO_EARLY` |

`projectedStartAt` in the response is a **projection**, not a commitment: the actual
`validFrom` is set by activation (BE-06), which is where the window is finally computed.

---

## 4. Duplicate prevention

Two layers, both tested:

1. An **open renewal opportunity** for the source package is reused rather than a second one
   created (`reusesOpenOpportunity`).
2. An existing **draft order** on that opportunity is returned with
   `reusedExistingDraft: true` rather than a second order being raised
   (`reusesExistingDraftOrder`).

An advisory lock on the source package is taken **before** the duplicate check
(`lockPrecedesDuplicateCheck`), so two clerks renewing the same membership at once cannot both
pass it.

The ticket's "không refactor toàn bộ lead pipeline" was respected: the only lead work is
creating or reusing one `renewal` row. Nothing in `LeadService` was touched.

---

## 5. Files changed

```
New:
  service/membership/renewal/RenewalOrchestrationService.java
  service/membership/renewal/RenewalPolicy.java
  service/membership/renewal/RenewalPolicyProvider.java
  dto/membership/RenewalRequest.java
  dto/membership/RenewalResponse.java
  test/service/membership/renewal/RenewalOrchestrationServiceTest.java   (17 tests)
  docs/contracts/examples/renewal-response.json
  docs/handoffs/BE-10D.md

Modified:
  M controller/membership/MembershipController.java   (POST /{id}/renewals)
  M service/membership/MembershipGrantService.java    (previous_membership_id from the renewal lead)
  M repository/OrderItemRepository.java               (fetch graph loads order.lead.sourceMembership)
  M repository/LeadRepository.java                    (open renewal opportunity lookup)
  M repository/OrderRepository.java                   (existing draft for a lead)
```

### Contract change (additive)

`POST /membership-plans/{id}/renewals` added, with `RenewalRequest` / `RenewalResponse`. New
endpoint, no existing caller, nothing else changed.

---

## 6. Tests

```
./mvnw -o test    ->  Tests run: 331, Failures: 0, Errors: 0
```

| Ticket case | Test |
|---|---|
| Renewal differs from extension | `doesNotExtendTheSource`, plus BE-10A's `extensionDoesNotCreateANewPackage` from the other side |
| Source membership same tenant | `sourceFromAnotherTenantNotFound`, `targetFromAnotherTenantRejected` |
| Repeated request | `reusesOpenOpportunity`, `reusesExistingDraftOrder`, `lockPrecedesDuplicateCheck` |
| New package not yet activatable | `createsOpportunityAndDraftOrder` — the order is `draft` and nothing is granted, so the new package does not exist yet, let alone active |
| Money flow and traceable source | `doesNotConfirmMoney`, `tellsTheCallerWhatIsNext`, and the `previous_membership_id` link in § 2 |
| Start date / overlap | `startsAfterSourceEnds`, `overlapRefusedWhenPolicyForbids`, `overlapAllowedByPolicy`, `tooEarlyRefused`, `insideWindowAllowed` |

### Not done

- **No PostgreSQL test.** The `LIMIT 1` JPQL for the open opportunity, the advisory lock, and
  `ck_v2_lead_source` are unverified against a real database.
- **The `previous_membership_id` linkage is not covered end-to-end.** The helper is unit-tested
  in isolation but no test drives renewal → order confirm → grant, because confirming an order
  and granting need a database. This is the single most valuable end-to-end test to add.
- **No renewal pricing.** The order is created at the plan's list price through the normal
  sales path; any renewal discount is P05's and is not applied here.

---

## 7. For the FE

1. `POST /membership-plans/{id}/renewals` returns an **opportunity and a draft order**, not a
   membership. Do not show the member as renewed at this point.
2. `reusedExistingDraft: true` means the renewal was already started — open that order rather
   than telling the user it failed.
3. Follow `nextStep`: confirm the order and collect payment through the existing sales screens,
   then call `/membership-plans/grant` with the order item.
4. `projectedStartAt` is an estimate for the conversation with the customer; the real
   `validFrom` appears after activation.
5. Expect 422 `POLICY_NOT_CONFIGURED` until the renewal rules are configured, and
   `RENEWAL_TOO_EARLY` / `RENEWAL_WOULD_OVERLAP` as normal business refusals with a readable
   `detail`.
