package vn.vfl.crm.service.membership.apply;

import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.time.OffsetDateTime;

/**
 * Everything a handler needs, already loaded, locked and checked (BE-10A).
 *
 * <p>By the time a handler runs, the dispatcher has: verified the APPLY permission at the
 * package's branch, taken row locks on the request and the membership, confirmed the request
 * is {@code approved}, confirmed {@code effectiveAt} has passed, and confirmed the package has
 * not moved since the request was raised. A handler must not re-take locks or re-check those.
 *
 * @param principal   the authenticated actor
 * @param request     the approved request, locked
 * @param membership  the package the request targets, locked
 * @param appliedAt   the single timestamp for this application; handlers must use it rather
 *                    than calling {@code now()} again, so the change row, the request and any
 *                    ledger entry all agree
 */
public record ApplyContext(
        TenantUserPrincipal principal,
        MembershipChangeRequest request,
        Membership membership,
        OffsetDateTime appliedAt) {

    public Long tenantId() {
        return principal.getActiveTenantId();
    }
}
