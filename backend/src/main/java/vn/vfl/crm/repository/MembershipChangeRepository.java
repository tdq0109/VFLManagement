package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipChange;

import java.util.List;
import java.util.Optional;

public interface MembershipChangeRepository extends JpaRepository<MembershipChange, Long> {

    /**
     * Whether this freeze has already been compensated (BE-08).
     *
     * <p>{@code (tenant_id, freeze_id)} is unique in the schema, so at most one compensating
     * change can ever exist per freeze — this check stops a retried approval before it hits
     * the constraint.
     */
    boolean existsByTenantIdAndFreezeId(Long tenantId, Long freezeId);

    Optional<MembershipChange> findByTenantIdAndFreezeId(Long tenantId, Long freezeId);

    List<MembershipChange> findByTenantIdAndMembershipIdOrderByAppliedAtDesc(
            Long tenantId, Long membershipId);

    Optional<MembershipChange> findByTenantIdAndIdempotencyKey(Long tenantId, String idempotencyKey);
}
