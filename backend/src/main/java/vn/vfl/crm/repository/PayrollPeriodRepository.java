package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.hr.PayrollPeriod;

public interface PayrollPeriodRepository extends JpaRepository<PayrollPeriod, Long> {
}
