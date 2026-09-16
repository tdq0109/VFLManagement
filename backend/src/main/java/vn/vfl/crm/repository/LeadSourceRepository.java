package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.customer.LeadSource;

public interface LeadSourceRepository extends JpaRepository<LeadSource, Long> {
}
