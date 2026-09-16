package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.platform.AppRolePermission;

import java.util.List;

public interface AppRolePermissionRepository extends JpaRepository<AppRolePermission, Long> {

    @Query("""
        SELECT arp FROM AppRolePermission arp
        JOIN FETCH arp.permission p
        WHERE arp.tenant.id = :tenantId AND arp.role.id IN :roleIds
    """)
    List<AppRolePermission> findByTenantIdAndRoleIdInWithPermission(
            @Param("tenantId") Long tenantId,
            @Param("roleIds") List<Long> roleIds);
}
