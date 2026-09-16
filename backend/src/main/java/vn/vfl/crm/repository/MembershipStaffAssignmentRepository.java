package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.MembershipStaffAssignment;

public interface MembershipStaffAssignmentRepository extends JpaRepository<MembershipStaffAssignment, Long> {
}
