package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import vn.vfl.crm.entity.platform.EmployeeJobRole;

public interface EmployeeJobRoleRepository extends JpaRepository<EmployeeJobRole, Long> {

    /**
     * Job roles an employee actually holds on a given day, with the branch (BE-12).
     *
     * <p>Used to check that a trainer really is a coach at the club the package belongs to
     * before they are put on it.
     */
    @EntityGraph(attributePaths = {"jobRole", "branch"})
    @Query("""
            SELECT r FROM EmployeeJobRole r
            WHERE r.tenant.id = :tenantId
              AND r.employee.id = :employeeId
              AND r.validFrom <= :on
              AND (r.validTo IS NULL OR r.validTo >= :on)
            """)
    List<EmployeeJobRole> findActiveRoles(@Param("tenantId") Long tenantId,
                                          @Param("employeeId") Long employeeId,
                                          @Param("on") LocalDate on);
}
