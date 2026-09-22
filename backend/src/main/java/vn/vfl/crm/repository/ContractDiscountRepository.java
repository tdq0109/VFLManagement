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
}
