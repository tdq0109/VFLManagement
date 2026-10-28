package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.LeadStageHistory;

public interface LeadStageHistoryRepository extends JpaRepository<LeadStageHistory, Long> {
}
