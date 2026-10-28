package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.platform.UserBranchRole;

import java.util.List;

public interface UserBranchRoleRepository extends JpaRepository<UserBranchRole, Long> {

    @Query("""
        SELECT ubr FROM UserBranchRole ubr
        JOIN FETCH ubr.role r
        JOIN FETCH ubr.branch b
        WHERE ubr.tenant.id = :tenantId AND ubr.user.id = :userId
    """)
    List<UserBranchRole> findByTenantIdAndUserIdWithRoleAndBranch(
            @Param("tenantId") Long tenantId,
            @Param("userId") Long userId);

    /** Vai trò theo CLB của NHIỀU tài khoản — một truy vấn cho cả trang, không N+1. */
    @Query("""
        SELECT ubr FROM UserBranchRole ubr
        JOIN FETCH ubr.role r
        JOIN FETCH ubr.branch b
        WHERE ubr.tenant.id = :tenantId AND ubr.user.id IN :userIds
    """)
    List<UserBranchRole> findByTenantIdAndUserIdInWithRoleAndBranch(
            @Param("tenantId") Long tenantId,
            @Param("userIds") List<Long> userIds);

    void deleteByTenantIdAndUserId(Long tenantId, Long userId);
}
