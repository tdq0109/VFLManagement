package vn.vfl.crm.service.hoivien.policy;

/**
 * The P01 decision: may a member profile be created by hand, outside a grant?
 *
 * @param allowed           manual creation is open at all
 * @param allowNewCustomer  a manual creation may also create the customer it needs. When false,
 *                          the caller must name an existing customer — which is the safer half
 *                          of P01, because it removes any chance of minting a duplicate person.
 */
public record MemberCreationPolicy(boolean allowed, boolean allowNewCustomer) {
}
