package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.hr.PayrollPayment;

public interface PayrollPaymentRepository extends JpaRepository<PayrollPayment, Long> {
}
