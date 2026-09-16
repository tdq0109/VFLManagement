package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.booking.SessionStaff;

public interface SessionStaffRepository extends JpaRepository<SessionStaff, Long> {
}
