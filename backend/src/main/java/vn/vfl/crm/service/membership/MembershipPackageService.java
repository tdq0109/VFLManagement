package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.*;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.hoivien.MemberContactMasker;

import java.util.List;
import java.util.Optional;

/**
 * Read side of a membership package: participants, entitlements, branch access and the usage
 * ledger (BE-07).
 *
 * <p><strong>Scope is applied to children, not only to the parent.</strong> Every child query
 * is filtered by tenant <em>and</em> by the parent membership id, and the parent is checked
 * before any of them runs. Authorizing the package row and then reading its children with a
 * bare {@code findAll} would be a hole exactly where the interesting data is.
 *
 * <p>There is no participant create/update/delete here on purpose: moving a package to
 * another person is a transfer, and transfers go through the change-request workflow (HV10).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MembershipPackageService {

    /** Contract code {@code MEMBERSHIP_READ}; unseeded (P06). Seeded stand-in, as in BE-03. */
    private static final String PERM_READ = "MEMBER_VIEW";

    /** Contract code {@code MEMBERSHIP_USAGE_READ}; unseeded (P06). */
    public static final String PERM_USAGE_READ = "MEMBERSHIP_USAGE_READ";

    private final MembershipRepository membershipRepository;
    private final MembershipParticipantRepository participantRepository;
    private final MembershipEntitlementRepository entitlementRepository;
    private final MembershipBranchAccessRepository branchAccessRepository;
    private final MembershipStaffAssignmentRepository staffAssignmentRepository;
    private final UsageLedgerRepository usageLedgerRepository;
    private final BookingRepository bookingRepository;
    private final MemberRepository memberRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final MemberContactMasker contactMasker;
    private final MembershipDtoMapper mapper;

    // ═══════════════════════════════════════════════════════════════
    // Package lists
    // ═══════════════════════════════════════════════════════════════

    /**
     * Packages of one member: those bought by their customer plus those they participate in.
     *
     * <p>A shared package appears <strong>once</strong>, not once per participant — the query
     * is DISTINCT in both the page and the count.
     */
    @Transactional(readOnly = true)
    public Page<MembershipResponse> listForMember(Long memberId, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        var member = memberRepository.findByTenantIdAndId(tenantId, memberId)
                .orElseThrow(() -> new ResourceNotFoundException("Member", memberId));
        requireRead(principal, member.getHomeBranch() != null ? member.getHomeBranch().getId() : null);

        return membershipRepository
                .findForCustomer(tenantId, member.getCustomer().getId(), pageable)
                .map(mapper::toResponse);
    }

    @Transactional(readOnly = true)
    public MembershipResponse getDetail(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        return mapper.toResponse(loadInScope(principal, membershipId));
    }

    // ═══════════════════════════════════════════════════════════════
    // Children
    // ═══════════════════════════════════════════════════════════════

    @Transactional(readOnly = true)
    public List<ParticipantResponse> listParticipants(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = loadInScope(principal, membershipId);
        Long branchId = sellingBranchId(membership);

        boolean showNames = contactMasker.canReadContacts(principal,
                branchId != null ? java.util.Set.of(branchId) : java.util.Set.of());

        return participantRepository
                .findByTenantIdAndMembershipId(principal.getActiveTenantId(), membershipId)
                .stream()
                .map(p -> toResponse(p, showNames))
                .toList();
    }

    private ParticipantResponse toResponse(MembershipParticipant participant, boolean showNames) {
        Customer customer = participant.getCustomer();
        String name = customer != null ? customer.getFullName() : null;
        if (name != null && !showNames) {
            // Same rule as the member profile: a caller without contact permission sees that
            // someone holds the package, not who.
            name = maskName(name);
        }
        return ParticipantResponse.builder()
                .id(id(participant.getId()))
                .customerId(customer != null ? id(customer.getId()) : null)
                .customerName(name)
                .isBearer(participant.getIsBearer())
                .validFrom(participant.getValidFrom())
                .validUntil(participant.getValidUntil())
                .relationshipLabel(participant.getRelationshipLabel())
                .contactMasked(showNames ? null : Boolean.TRUE)
                .build();
    }

    /** {@code "Nguyễn Văn An"} → {@code "Nguyễn V. A."} — recognisable, not identifying. */
    private static String maskName(String fullName) {
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].charAt(0) + "***";
        }
        StringBuilder masked = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            masked.append(' ').append(parts[i].charAt(0)).append('.');
        }
        return masked.toString();
    }

    @Transactional(readOnly = true)
    public List<EntitlementResponse> listEntitlements(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = loadInScope(principal, membershipId);
        Long tenantId = principal.getActiveTenantId();

        // Usage figures are a separate grant from reading the package itself.
        boolean showUsage = permissionEvaluator.hasPermission(
                principal, PERM_USAGE_READ, sellingBranchId(membership))
                || isAssignedTrainer(principal, tenantId, membershipId);

        return entitlementRepository.findByTenantIdAndMembershipId(tenantId, membershipId).stream()
                .map(e -> toResponse(tenantId, e, showUsage))
                .toList();
    }

    private EntitlementResponse toResponse(Long tenantId, MembershipEntitlement entitlement,
                                           boolean showUsage) {
        boolean unlimited = Boolean.TRUE.equals(entitlement.getIsUnlimited());

        Integer balance = null;
        Integer reserved = null;
        Integer available = null;
        Integer used = null;
        if (showUsage && !unlimited) {
            // Derived from the append-only ledger every time; never a stored counter.
            balance = usageLedgerRepository.balanceForEntitlement(tenantId, entitlement.getId());
            reserved = bookingRepository.reservedUnitsForEntitlement(tenantId, entitlement.getId());
            available = balance - reserved;
            used = usageLedgerRepository.consumedForEntitlement(tenantId, entitlement.getId());
        }

        return EntitlementResponse.builder()
                .id(id(entitlement.getId()))
                .participantId(entitlement.getParticipant() != null
                        ? id(entitlement.getParticipant().getId()) : null)
                .serviceTypeName(entitlement.getServiceType() != null
                        ? entitlement.getServiceType().getName() : null)
                .usageKind(entitlement.getUsageKind())
                .isUnlimited(unlimited)
                .initialUnits(showUsage ? entitlement.getInitialUnitsSnapshot() : null)
                .usedUnits(used)
                .balanceUnits(balance)
                .reservedUnits(reserved)
                .availableUnits(available)
                .unitsPerUse(entitlement.getUnitsPerUse())
                .dailyLimit(entitlement.getDailyLimit())
                .allowedWeekdays(entitlement.getAllowedWeekdays())
                .allowedStartTime(entitlement.getAllowedStartTime())
                .allowedEndTime(entitlement.getAllowedEndTime())
                .build();
    }

    @Transactional(readOnly = true)
    public List<String> listBranchAccess(Long membershipId) {
        TenantUserPrincipal principal = requirePrincipal();
        loadInScope(principal, membershipId);
        return branchAccessRepository
                .findByTenantIdAndMembershipId(principal.getActiveTenantId(), membershipId)
                .stream()
                .filter(a -> a.getBranch() != null)
                .map(a -> id(a.getBranch().getId()))
                .toList();
    }

    /**
     * Ledger history, newest first and paginated: a package that has run for a year has an
     * unbounded history, so it is never returned whole.
     */
    @Transactional(readOnly = true)
    public Page<UsageLedgerEntryResponse> listUsageHistory(Long membershipId, Pageable pageable) {
        TenantUserPrincipal principal = requirePrincipal();
        Membership membership = loadInScope(principal, membershipId);
        Long tenantId = principal.getActiveTenantId();

        if (!permissionEvaluator.hasPermission(principal, PERM_USAGE_READ, sellingBranchId(membership))
                && !isAssignedTrainer(principal, tenantId, membershipId)) {
            throw new vn.vfl.crm.exception.InsufficientScopeException(
                    PERM_USAGE_READ, sellingBranchId(membership));
        }

        return usageLedgerRepository.findHistoryForMembership(tenantId, membershipId, pageable)
                .map(this::toResponse);
    }

    private UsageLedgerEntryResponse toResponse(UsageLedger entry) {
        return UsageLedgerEntryResponse.builder()
                .id(id(entry.getId()))
                .entitlementId(entry.getEntitlement() != null ? id(entry.getEntitlement().getId()) : null)
                .entryType(entry.getEntryType())
                .deltaUnits(entry.getDeltaUnits())
                .occurredAt(entry.getOccurredAt())
                .reason(entry.getReason())
                .createdByName(displayName(entry.getCreatedBy()))
                .idempotencyKey(entry.getIdempotencyKey())
                .reversesEntryId(entry.getReversesEntry() != null
                        ? id(entry.getReversesEntry().getId()) : null)
                .build();
    }

    // ═══════════════════════════════════════════════════════════════
    // Scope
    // ═══════════════════════════════════════════════════════════════

    /**
     * A PT may read the packages they are actually assigned to, and only those — the
     * "assigned" scope level of membership-permissions.md § 4.
     */
    private boolean isAssignedTrainer(TenantUserPrincipal principal, Long tenantId, Long membershipId) {
        return staffAssignmentRepository
                .existsCurrentAssignment(tenantId, membershipId, principal.getUserId());
    }

    Membership loadInScope(TenantUserPrincipal principal, Long membershipId) {
        Long tenantId = principal.getActiveTenantId();
        Membership membership = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));

        Long branchId = sellingBranchId(membership);
        if (permissionEvaluator.hasPermission(principal, PERM_READ, branchId)
                || isAssignedTrainer(principal, tenantId, membershipId)) {
            return membership;
        }
        // Out of scope reads as "not found" so the endpoint does not confirm it exists.
        throw new ResourceNotFoundException("Membership", membershipId);
    }

    private void requireRead(TenantUserPrincipal principal, Long branchId) {
        permissionEvaluator.requirePermission(principal, PERM_READ, branchId);
    }

    static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership.getOrderItem())
                .map(OrderItem::getOrder)
                .map(order -> order.getBranch() != null ? order.getBranch().getId() : null)
                .orElse(null);
    }

    private static String displayName(User user) {
        if (user == null) {
            return null;
        }
        Employee employee = user.getEmployee();
        if (employee == null) {
            return null;
        }
        return employee.getDisplayName() != null ? employee.getDisplayName() : employee.getFullName();
    }

    private static String id(Long value) {
        return value != null ? String.valueOf(value) : null;
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
