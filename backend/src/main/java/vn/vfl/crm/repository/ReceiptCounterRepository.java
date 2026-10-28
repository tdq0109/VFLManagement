package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.tien.ReceiptCounter;

import java.util.Optional;

/** V35 — bộ đếm số biên nhận theo CLB. Giám sát tạo; c_tien được THÊM phương thức. */
public interface ReceiptCounterRepository extends JpaRepository<ReceiptCounter, Long> {

    Optional<ReceiptCounter> findByTenantIdAndBranchId(Long tenantId, Long branchId);
}
