package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.platform.Permission;

public interface PermissionRepository extends JpaRepository<Permission, Long> {
}
