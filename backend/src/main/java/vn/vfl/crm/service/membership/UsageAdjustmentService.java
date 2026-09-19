package vn.vfl.crm.service.membership;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.membership.UsageAdjustmentRequest;
import vn.vfl.crm.dto.membership.UsageLedgerEntryResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.UsageLedger;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.util.VersionCheck;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * Manual usage adjustment (BE-07).
 *
 * <p>The ledger is <strong>append-only</strong>. This service only ever inserts. It never
 * updates or deletes an existing row, so a balance can always be re-derived by replaying the
 * history, and a mistake is corrected by a further entry that says so rather than by quietly
 * rewriting the past.
 *
 * <p>Adjusting usage needs its own grant — reading a balance is not permission to change it.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UsageAdjustmentService {

    /** Its own permission, deliberately not shared with read or with package management. */
    public static final String PERM_USAGE_ADJUST = "MEMBERSHIP_USAGE_ADJUST";

    /** Advisory-lock namespace for usage writes on one entitlement. */
    private static final int LOCK_NAMESPACE = 0x55534147; // "USAG"

    private final MembershipRepository membershipRepository;
    private final MembershipEntitlementRepository entitlementRepository;
    private final UsageLedgerRepository usageLedgerRepository;
    private final BookingRepository bookingRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;

    @Transactional
    public UsageLedgerEntryResponse adjust(Long membershipId, UsageAdjustmentRequest req) {
        TenantUserPrincipal principal = requirePrincipal();
        Long tenantId = principal.getActiveTenantId();

        Membership membership = membershipRepository.findByTenantIdAndId(tenantId, membershipId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));
        Long branchId = MembershipPackageService.sellingBranchId(membership);

        permissionEvaluator.requirePermission(principal, PERM_USAGE_ADJUST, branchId);

        if (req.getDeltaUnits() == null || req.getDeltaUnits() == 0) {
            // ck_usage_ledger_1 forbids a zero delta, and a no-op entry says nothing.
            throw new FieldValidationException("deltaUnits", "deltaUnits phải khác 0");
        }

        // The entitlement must belong to THIS package: scoping the parent and then trusting a
        // child id from the request would let one package's command touch another's ledger.
        MembershipEntitlement entitlement = entitlementRepository
                .findById(req.getEntitlementId())
                .filter(e -> e.getTenant().getId().equals(tenantId))
                .filter(e -> e.getMembership().getId().equals(membershipId))
                .orElseThrow(() -> new ResourceNotFoundException("Entitlement", req.getEntitlementId()));

        if (Boolean.TRUE.equals(entitlement.getIsUnlimited())) {
            throw new StateConflictException("ENTITLEMENT_UNLIMITED",
                    "Quyền lợi không giới hạn không có số dư để điều chỉnh");
        }

        VersionCheck.assertNotStale(entitlement.getUpdatedAt(), req.getExpectedVersion());

        // Replay: the same key returns the row it already wrote, rather than a second one.
        Optional<UsageLedger> existing = usageLedgerRepository
                .findByTenantIdAndIdempotencyKey(tenantId, req.getIdempotencyKey());
        if (existing.isPresent()) {
            UsageLedger entry = existing.get();
            if (!entry.getEntitlement().getId().equals(entitlement.getId())
                    || !entry.getDeltaUnits().equals(req.getDeltaUnits())) {
                throw new IdempotencyConflictException(
                        "idempotencyKey đã dùng cho một điều chỉnh khác");
            }
            return toResponse(entry);
        }

        // Serialize writes on this entitlement so two concurrent adjustments cannot both read
        // the same balance and both decide they fit.
        usageLedgerRepository.lockEntitlementUsage(LOCK_NAMESPACE, entitlement.getId());

        UsageLedger reverses = resolveReversed(tenantId, entitlement, req);
        String entryType = reverses != null ? "reversal" : "adjustment";

        // A negative adjustment may not push the usable balance below zero: units already held
        // by open bookings are spoken for, so the floor is the reserved amount, not zero.
        if (req.getDeltaUnits() < 0) {
            int balance = usageLedgerRepository.balanceForEntitlement(tenantId, entitlement.getId());
            int reserved = bookingRepository.reservedUnitsForEntitlement(tenantId, entitlement.getId());
            int availableAfter = balance + req.getDeltaUnits() - reserved;
            if (availableAfter < 0) {
                throw new PolicyViolationException("INSUFFICIENT_UNITS",
                        "Điều chỉnh làm số lượt khả dụng âm (còn " + (balance - reserved)
                                + ", trừ " + Math.abs(req.getDeltaUnits()) + ")");
            }
        }

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        User actor = new User();
        actor.setId(principal.getUserId());

        String reason = req.getSource() != null && !req.getSource().isBlank()
                ? req.getReason() + " [nguồn: " + req.getSource() + "]"
                : req.getReason();

        UsageLedger entry = usageLedgerRepository.save(UsageLedger.builder()
                .tenant(tenant)
                .entitlement(entitlement)
                .entryType(entryType)
                .deltaUnits(req.getDeltaUnits())
                .reversesEntry(reverses)
                .occurredAt(OffsetDateTime.now())
                .createdBy(actor)
                .reason(reason)
                .idempotencyKey(req.getIdempotencyKey())
                .build());

        auditService.log("UsageLedger", entry.getId(), "ADJUST_USAGE", null,
                Map.of("membershipId", String.valueOf(membershipId),
                        "entitlementId", String.valueOf(entitlement.getId()),
                        "deltaUnits", String.valueOf(req.getDeltaUnits()),
                        "entryType", entryType,
                        "reason", String.valueOf(req.getReason()),
                        "source", String.valueOf(req.getSource())),
                branchId);

        return toResponse(entry);
    }

    /**
     * When the command names an entry to reverse, that entry must belong to the same
     * entitlement and must not already have been reversed — {@code uq_v2} makes
     * {@code (tenant_id, reverses_entry_id)} unique, so a double reversal is a conflict.
     */
    private UsageLedger resolveReversed(Long tenantId, MembershipEntitlement entitlement,
                                        UsageAdjustmentRequest req) {
        if (req.getReversesEntryId() == null) {
            return null;
        }
        UsageLedger target = usageLedgerRepository.findById(req.getReversesEntryId())
                .filter(l -> l.getTenant().getId().equals(tenantId))
                .filter(l -> l.getEntitlement().getId().equals(entitlement.getId()))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "UsageLedgerEntry", req.getReversesEntryId()));

        if (usageLedgerRepository.existsByTenantIdAndReversesEntryId(tenantId, target.getId())) {
            throw new StateConflictException("ALREADY_REVERSED",
                    "Bút toán này đã được đảo trước đó");
        }
        if (req.getDeltaUnits() + target.getDeltaUnits() != 0) {
            throw new FieldValidationException("deltaUnits",
                    "Bút toán đảo phải có giá trị ngược dấu và bằng bút toán gốc ("
                            + (-target.getDeltaUnits()) + ")");
        }
        return target;
    }

    private UsageLedgerEntryResponse toResponse(UsageLedger entry) {
        return UsageLedgerEntryResponse.builder()
                .id(String.valueOf(entry.getId()))
                .entitlementId(entry.getEntitlement() != null
                        ? String.valueOf(entry.getEntitlement().getId()) : null)
                .entryType(entry.getEntryType())
                .deltaUnits(entry.getDeltaUnits())
                .occurredAt(entry.getOccurredAt())
                .reason(entry.getReason())
                .idempotencyKey(entry.getIdempotencyKey())
                .reversesEntryId(entry.getReversesEntry() != null
                        ? String.valueOf(entry.getReversesEntry().getId()) : null)
                .build();
    }

    private static TenantUserPrincipal requirePrincipal() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) {
            throw new IllegalStateException("No authenticated principal in context");
        }
        return principal;
    }
}
