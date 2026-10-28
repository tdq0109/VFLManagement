package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.PaymentInstallment;

public interface PaymentInstallmentRepository extends JpaRepository<PaymentInstallment, Long> {
}
