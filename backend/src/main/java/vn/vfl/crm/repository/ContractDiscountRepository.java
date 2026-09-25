package vn.vfl.crm.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.vfl.crm.entity.sales.ContractDiscount;

import java.util.Optional;

public interface ContractDiscountRepository extends JpaRepository<ContractDiscount, Long> {

    /**
     * Nguồn giảm của một đơn — tối đa MỘT (D09, thi hành bằng
     * {@code ux_contract_discounts_order}).
     *
     * <p>Trả {@link Optional} chứ không phải {@code List}: kiểu trả về nói ra luật, nên không
     * chỗ gọi nào phải tự nhớ rằng danh sách này chỉ có thể dài 0 hoặc 1.
     */
    Optional<ContractDiscount> findByTenantIdAndOrderId(Long tenantId, Long orderId);

    /** Chương trình này đã được dùng trên hợp đồng nào chưa — để chặn xoá. */
    boolean existsByTenantIdAndPromotionId(Long tenantId, Long promotionId);

    /** Gỡ nguồn giảm của một đơn — chỉ khi sửa hợp đồng nháp, trước khi tính lại. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query(
            "DELETE FROM ContractDiscount d WHERE d.tenant.id = :tenantId AND d.order.id = :orderId")
    int deleteByTenantIdAndOrderId(@org.springframework.data.repository.query.Param("tenantId") Long tenantId,
                                   @org.springframework.data.repository.query.Param("orderId") Long orderId);
}
