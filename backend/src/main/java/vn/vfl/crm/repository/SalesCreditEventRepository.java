package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.SalesCreditEvent;

public interface SalesCreditEventRepository extends JpaRepository<SalesCreditEvent, Long> {
}
