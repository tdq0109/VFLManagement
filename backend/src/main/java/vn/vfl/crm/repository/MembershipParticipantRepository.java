package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipParticipant;

public interface MembershipParticipantRepository extends JpaRepository<MembershipParticipant, Long> {
}
