package vn.vfl.crm.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.customer.Customer;

import java.util.List;
import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Page<Customer> findByTenantIdAndArchivedAtIsNull(Long tenantId, Pageable pageable);

    Optional<Customer> findByTenantIdAndId(Long tenantId, Long id);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tid AND c.phone = :phone AND c.archivedAt IS NULL")
    List<Customer> findByTenantIdAndPhone(@Param("tid") Long tenantId, @Param("phone") String phone);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tid " +
           "AND (LOWER(c.fullName) LIKE LOWER(CONCAT('%',:q,'%')) " +
           "OR c.phone LIKE CONCAT('%',:q,'%') " +
           "OR LOWER(c.email) LIKE LOWER(CONCAT('%',:q,'%')) " +
           "OR c.customerCode LIKE CONCAT('%',:q,'%')) " +
           "AND c.archivedAt IS NULL")
    Page<Customer> search(@Param("tid") Long tenantId, @Param("q") String query, Pageable pageable);

    @Query("SELECT MAX(CAST(SUBSTRING(c.customerCode, 5) AS int)) FROM Customer c WHERE c.tenant.id = :tid")
    Integer findMaxCustomerCodeSequence(@Param("tid") Long tenantId);
}
