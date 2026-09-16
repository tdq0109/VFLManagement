package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.platform.User;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * Find all users with a given login across all tenants.
     * Used during login (user logs in with login+password, may belong to multiple tenants).
     */
    @Query("SELECT u FROM User u JOIN FETCH u.tenant WHERE u.login = :login")
    List<User> findAllByLoginWithTenant(@Param("login") String login);

    /**
     * Find user by tenant and login.
     */
    Optional<User> findByTenantIdAndLogin(Long tenantId, String login);

    /**
     * Find user by tenant and id.
     */
    Optional<User> findByTenantIdAndId(Long tenantId, Long id);
}
