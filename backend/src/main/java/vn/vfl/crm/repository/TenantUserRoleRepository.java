package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.tenant.TenantUserRole;

import java.util.List;

public interface TenantUserRoleRepository extends JpaRepository<TenantUserRole, Long> {

    @Query("""
        SELECT tur FROM TenantUserRole tur
        JOIN FETCH tur.role r
        WHERE tur.tenant.id = :tenantId AND tur.user.id = :userId
    """)
    List<TenantUserRole> findByTenantIdAndUserIdWithRole(
            @Param("tenantId") Long tenantId,
            @Param("userId") Long userId);

    /** Vai trò tenant của NHIỀU tài khoản — một truy vấn cho cả trang, không N+1. */
    @Query("""
        SELECT tur FROM TenantUserRole tur
        JOIN FETCH tur.role r
        WHERE tur.tenant.id = :tenantId AND tur.user.id IN :userIds
    """)
    List<TenantUserRole> findByTenantIdAndUserIdInWithRole(
            @Param("tenantId") Long tenantId,
            @Param("userIds") List<Long> userIds);

    void deleteByTenantIdAndUserId(Long tenantId, Long userId);
}
