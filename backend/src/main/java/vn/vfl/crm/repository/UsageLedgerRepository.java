package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.membership.UsageLedger;

public interface UsageLedgerRepository extends JpaRepository<UsageLedger, Long> {
}
