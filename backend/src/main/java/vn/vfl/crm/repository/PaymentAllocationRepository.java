package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.vfl.crm.entity.sales.PaymentAllocation;

import java.time.OffsetDateTime;
import java.util.List;

public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, Long> {

    /** Allocation đã ghi cho một phiếu — dùng để không phân bổ hai lần khi lệnh bị bấm lại. */
    List<PaymentAllocation> findByPaymentId(Long paymentId);

    /**
     * Allocations that actually count as collected for an order item (BE-06).
     *
     * <p>Only {@code direction = 'receipt'} payments in status {@code confirmed}. A pending
     * receipt is money someone says they took; a failed or void one is money that never
     * arrived; a refund moves the other way. None of them may push a package over the
     * activation threshold.
     */
    @Query("""
            SELECT a FROM PaymentAllocation a
              JOIN a.payment p
            WHERE a.tenant.id = :tenantId
              AND a.orderItem.id = :orderItemId
              AND p.direction = 'receipt'
              AND p.status = 'confirmed'
            """)
    List<PaymentAllocation> findConfirmedReceiptAllocations(@Param("tenantId") Long tenantId,
                                                            @Param("orderItemId") Long orderItemId);

    /**
     * Installments of an order that are due and not fully covered by confirmed receipts.
     * Used only when policy says debt blocks the action.
     */
    @Query("""
            SELECT COUNT(i) FROM PaymentInstallment i
            WHERE i.tenant.id = :tenantId
              AND i.order.id = :orderId
              AND i.dueAt < :now
              AND i.amountDue > COALESCE((
                    SELECT SUM(a.grossAmount) FROM PaymentAllocation a
                      JOIN a.payment p
                      JOIN a.orderItem oi
                    WHERE a.tenant.id = i.tenant.id
                      AND oi.order.id = i.order.id
                      AND p.direction = 'receipt'
                      AND p.status = 'confirmed'), 0)
            """)
    long countOverdueInstallments(@Param("tenantId") Long tenantId,
                                  @Param("orderId") Long orderId,
                                  @Param("now") OffsetDateTime now);
}
