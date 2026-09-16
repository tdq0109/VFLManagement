package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.hr.PayrollSlip;

public interface PayrollSlipRepository extends JpaRepository<PayrollSlip, Long> {
}
