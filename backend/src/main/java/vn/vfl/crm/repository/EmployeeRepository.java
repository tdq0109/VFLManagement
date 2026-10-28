package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.platform.Employee;

import java.util.Optional;

public interface EmployeeRepository extends JpaRepository<Employee, Long> {

    Page<Employee> findByTenantId(Long tenantId, Pageable pageable);

    Page<Employee> findByTenantIdAndHomeBranchId(Long tenantId, Long branchId, Pageable pageable);

    Optional<Employee> findByTenantIdAndId(Long tenantId, Long id);

    @Query("SELECT MAX(CAST(SUBSTRING(e.employeeCode, 5) AS int)) FROM Employee e WHERE e.tenant.id = :tid")
    Integer findMaxEmployeeCodeSequence(@Param("tid") Long tenantId);
}
