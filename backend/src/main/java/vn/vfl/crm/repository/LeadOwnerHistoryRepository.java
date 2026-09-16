package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.LeadOwnerHistory;

public interface LeadOwnerHistoryRepository extends JpaRepository<LeadOwnerHistory, Long> {
}
