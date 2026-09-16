package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.JobRole;

public interface JobRoleRepository extends JpaRepository<JobRole, Long> {
}
