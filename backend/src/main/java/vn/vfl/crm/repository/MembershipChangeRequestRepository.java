package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import java.util.Optional;

public interface MembershipChangeRequestRepository extends JpaRepository<MembershipChangeRequest, Long> {
    Page<MembershipChangeRequest> findByTenantId(Long tenantId, Pageable pageable);
    Page<MembershipChangeRequest> findByTenantIdAndStatus(Long tenantId, String status, Pageable pageable);
    Optional<MembershipChangeRequest> findByTenantIdAndId(Long tenantId, Long id);
}
