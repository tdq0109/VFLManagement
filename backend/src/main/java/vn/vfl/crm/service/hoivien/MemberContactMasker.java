package vn.vfl.crm.service.hoivien;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.util.Set;

/**
 * Contact field masking for member profiles (BE-03, membership-permissions.md § 5).
 *
 * <p>Masking happens in the backend, on the value that leaves the service — the FE is never
 * sent the real phone or email and told to hide it.
 *
 * <h2>Interim permission mapping (P06)</h2>
 * The contract names {@code MEMBER_CONTACT_READ} for this, but that code is not seeded and
 * seeding it is blocked on policy P06. Until then this class also accepts
 * {@code MEMBER_MANAGE}, which is the seeded code that already authorizes editing those very
 * fields — masking a value the same caller is allowed to overwrite would be incoherent, and
 * this grants nobody anything they do not already hold.
 *
 * <p>This is an interim bridge, not a policy decision: it is a single constant, it only ever
 * <em>narrows</em> relative to today (before BE-03 nothing was masked for anyone), and it must
 * be removed in favour of {@code MEMBER_CONTACT_READ} alone once P06 is approved. See
 * docs/handoffs/BE-03.md § "Open policy".
 */
@Component
@RequiredArgsConstructor
public class MemberContactMasker {

    /** Target code from the contract catalog. Not seeded yet — blocked on P06. */
    public static final String PERM_CONTACT_READ = "MEMBER_CONTACT_READ";

    /** Interim bridge; remove when P06 seeds {@link #PERM_CONTACT_READ}. */
    private static final Set<String> CONTACT_READ_CODES =
            Set.of(PERM_CONTACT_READ, MemberScopeResolver.PERM_MANAGE);

    private final PermissionEvaluator permissionEvaluator;

    /**
     * Whether the caller may see unmasked contacts for a member at the given branches.
     * Permission is required at one of the member's own branches — holding it at some other
     * branch does not unmask this member.
     */
    public boolean canReadContacts(TenantUserPrincipal principal, Set<Long> memberBranchIds) {
        for (String code : CONTACT_READ_CODES) {
            if (memberBranchIds.isEmpty() && permissionEvaluator.hasPermission(principal, code, null)) {
                return true;
            }
            for (Long branchId : memberBranchIds) {
                if (permissionEvaluator.hasPermission(principal, code, branchId)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * {@code "0912345456"} → {@code "0912***456"}: keep enough to recognise a known number,
     * never enough to dial or to enumerate one.
     */
    public String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return phone;
        }
        String trimmed = phone.trim();
        if (trimmed.length() <= 4) {
            return "***";
        }
        int keepTail = Math.min(3, trimmed.length() - 4);
        return trimmed.substring(0, 4) + "***" + trimmed.substring(trimmed.length() - keepTail);
    }

    /** {@code "nam@example.com"} → {@code "n***@example.com"}. */
    public String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return email;
        }
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return trimmed.charAt(0) + "***" + trimmed.substring(at);
    }
}
