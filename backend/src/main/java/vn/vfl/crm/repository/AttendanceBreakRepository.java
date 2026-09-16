package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.hr.AttendanceBreak;

public interface AttendanceBreakRepository extends JpaRepository<AttendanceBreak, Long> {
}
