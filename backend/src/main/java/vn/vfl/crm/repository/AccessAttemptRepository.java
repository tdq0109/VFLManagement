package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.access.AccessAttempt;

public interface AccessAttemptRepository extends JpaRepository<AccessAttempt, Long> {
}
