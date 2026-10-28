package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipParticipant;

import java.util.List;

public interface MembershipParticipantRepository extends JpaRepository<MembershipParticipant, Long> {

    @EntityGraph(attributePaths = {"customer"})
    List<MembershipParticipant> findByTenantIdAndMembershipId(Long tenantId, Long membershipId);
}
