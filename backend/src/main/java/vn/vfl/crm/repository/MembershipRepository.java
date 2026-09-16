package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.Membership;
import java.util.List;
import java.util.Optional;

public interface MembershipRepository extends JpaRepository<Membership, Long> {
    Optional<Membership> findByTenantIdAndId(Long tenantId, Long id);
    Page<Membership> findByTenantId(Long tenantId, Pageable pageable);
    List<Membership> findByOrderItemId(Long orderItemId);
}
