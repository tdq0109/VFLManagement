package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.InstallmentCreditAllocation;

public interface InstallmentCreditAllocationRepository extends JpaRepository<InstallmentCreditAllocation, Long> {
}
