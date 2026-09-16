package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.AuditLog;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
}
