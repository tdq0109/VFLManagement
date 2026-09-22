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
     * Find all users whose linked employee has this email (case-insensitive).
     * Frontend vfl-web logs in with the employee email.
     */
    @Query("SELECT u FROM User u JOIN FETCH u.tenant JOIN u.employee e WHERE lower(e.email) = lower(:email)")
    List<User> findAllByEmployeeEmailWithTenant(@Param("email") String email);

    /**
     * Find user by tenant and login.
     */
    Optional<User> findByTenantIdAndLogin(Long tenantId, String login);

    /**
     * Find user by tenant and id.
     */
    Optional<User> findByTenantIdAndId(Long tenantId, Long id);

    /**
     * The employee behind a login, or empty when the account is not tied to one.
     *
     * <p>Assignments are held by employees, not by users, so an assigned-only permission needs
     * this hop. An account with no employee reaches no assigned customer at all — which is the
     * safe direction.
     */
    @Query("SELECT u.employee.id FROM User u WHERE u.id = :userId AND u.employee IS NOT NULL")
    Optional<Long> findEmployeeIdByUserId(@Param("userId") Long userId);
}
