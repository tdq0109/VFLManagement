package vn.vfl.crm.service.hoivien;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.hoivien.MemberStatus;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.repository.CustomerRepository;
import vn.vfl.crm.repository.MemberRepository;
import vn.vfl.crm.service.AuditService;

import java.time.OffsetDateTime;

/**
 * Creates member profiles as a side effect of granting a package (BE-03, for BE-05).
 *
 * <p>Per membership-decisions.md § 10 a member record is an <em>output</em> of the grant, not
 * an input: the customer is selected from existing records, and the member profile is created
 * only if that customer does not already have one. This service is the single place allowed to
 * create a member, which is why the manual create endpoint stays closed while policy P01 is
 * open — the grant path does not depend on that policy.
 *
 * <p>Deliberately no permission check here: the caller (grant) has already authorized the
 * business action at the branch it is granting for. Adding a second, different permission
 * check would make granting depend on a member-management grant the seller need not hold.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MemberProvisioningService {

    /**
     * Advisory-lock namespace for member provisioning. Any arbitrary constant works as long as
     * it is not reused by another lock in this schema.
     */
    private static final int LOCK_NAMESPACE = 0x4D454D42; // "MEMB"

    private final MemberRepository memberRepository;
    private final CustomerRepository customerRepository;
    private final BranchRepository branchRepository;
    private final AuditService auditService;

    /**
     * Return the member profile for {@code customerId}, creating it if absent.
     *
     * <p>Must run inside the caller's transaction ({@code MANDATORY}) so that a failure later
     * in the grant rolls the new member back with it — a half-created member with no package
     * is exactly the dangling state BE-05 must not leave behind.
     *
     * <p>Concurrency: the advisory lock serializes provisioning per tenant, so two grants for
     * the same customer cannot both pass the existence check. The unique index
     * {@code (tenant_id, customer_id)} remains the backstop.
     *
     * @param customerId an existing customer in the current tenant
     * @param homeBranchId branch to record as home branch when the profile has to be created
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Member ensureMemberForCustomer(Long customerId, Long homeBranchId) {
        Long tenantId = TenantContext.getCurrentTenantId();

        Customer customer = customerRepository.findByTenantIdAndId(tenantId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));

        // Fast path: already provisioned, no lock needed.
        var existing = memberRepository.findByTenantIdAndCustomerId(tenantId, customerId);
        if (existing.isPresent()) {
            return existing.get();
        }

        memberRepository.lockMemberProvisioning(LOCK_NAMESPACE, tenantId);

        // Re-check under the lock: a concurrent grant may have created it in between.
        var afterLock = memberRepository.findByTenantIdAndCustomerId(tenantId, customerId);
        if (afterLock.isPresent()) {
            return afterLock.get();
        }

        Branch homeBranch = branchRepository.findById(homeBranchId)
                .filter(b -> b.getTenant().getId().equals(tenantId))
                .orElseThrow(() -> new ResourceNotFoundException("Branch", homeBranchId));

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Member member = Member.builder()
                .tenant(tenant)
                .customer(customer)
                .memberCode(nextMemberCode(tenantId))
                .homeBranch(homeBranch)
                .joinedAt(OffsetDateTime.now())
                .status(MemberStatus.ACTIVE.dbValue())
                .build();

        member = memberRepository.save(member);
        auditService.log("Member", member.getId(), "ENSURE_FOR_GRANT", null,
                java.util.Map.of("customerId", String.valueOf(customerId),
                        "homeBranchId", String.valueOf(homeBranchId)),
                homeBranchId);

        log.debug("Provisioned member {} for customer {}", member.getId(), customerId);
        return member;
    }

    /**
     * Next {@code HV-nnnn} code for the tenant.
     *
     * <p>Reads the current maximum suffix rather than {@code MAX(id)}: ids are global, so the
     * old {@code MAX(id)+1} produced collisions across tenants as well as under concurrency.
     * Must be called while holding {@link MemberRepository#lockMemberProvisioning}.
     */
    String nextMemberCode(Long tenantId) {
        long next = memberRepository.findMaxMemberCodeSuffix(tenantId) + 1;
        String code = String.format("HV-%04d", next);
        // Defensive: codes that predate this format may collide with the generated one.
        while (memberRepository.existsByTenantIdAndMemberCode(tenantId, code)) {
            next++;
            code = String.format("HV-%04d", next);
        }
        return code;
    }
}
