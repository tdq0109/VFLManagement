package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.hr.LeaveRequest;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {
}
