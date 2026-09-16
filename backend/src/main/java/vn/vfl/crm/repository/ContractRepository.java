package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.Contract;

public interface ContractRepository extends JpaRepository<Contract, Long> {
}
