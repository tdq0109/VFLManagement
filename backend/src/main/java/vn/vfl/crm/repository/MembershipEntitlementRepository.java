package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipEntitlement;

public interface MembershipEntitlementRepository extends JpaRepository<MembershipEntitlement, Long> {
}
