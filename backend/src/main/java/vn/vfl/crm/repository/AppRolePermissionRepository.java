package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.platform.AppRolePermission;

import java.util.List;
import java.util.Set;

public interface AppRolePermissionRepository extends JpaRepository<AppRolePermission, Long> {

    @Query("""
        SELECT arp FROM AppRolePermission arp
        JOIN FETCH arp.permission p
        WHERE arp.tenant.id = :tenantId AND arp.role.id IN :roleIds
    """)
    List<AppRolePermission> findByTenantIdAndRoleIdInWithPermission(
            @Param("tenantId") Long tenantId,
            @Param("roleIds") List<Long> roleIds);

    @Query("""
        SELECT arp FROM AppRolePermission arp
        JOIN FETCH arp.permission p
        JOIN FETCH arp.role r
        WHERE arp.tenant.id = :tenantId AND r.code IN :roleCodes
    """)
    List<AppRolePermission> findByTenantIdAndRoleCodesWithPermission(
            @Param("tenantId") Long tenantId,
            @Param("roleCodes") Set<String> roleCodes);
}
