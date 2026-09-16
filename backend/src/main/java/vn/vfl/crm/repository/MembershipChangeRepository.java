package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipChange;

public interface MembershipChangeRepository extends JpaRepository<MembershipChange, Long> {
}
