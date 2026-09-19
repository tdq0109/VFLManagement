package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipBranchAccess;

import java.util.List;

public interface MembershipBranchAccessRepository extends JpaRepository<MembershipBranchAccess, Long> {

    List<MembershipBranchAccess> findByTenantIdAndMembershipId(Long tenantId, Long membershipId);
}
