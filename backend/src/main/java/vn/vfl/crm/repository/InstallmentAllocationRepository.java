package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.InstallmentAllocation;

public interface InstallmentAllocationRepository extends JpaRepository<InstallmentAllocation, Long> {
}
