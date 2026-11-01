package vn.vfl.crm.service.sales.contract;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.product.Promotion;
import vn.vfl.crm.entity.sales.ContractDiscount;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.ContractDiscountRepository;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;

import java.util.Optional;

/**
 * Chốt nguồn giảm giá của một hợp đồng tại bước {@code confirm-sale}.
 *
 * <h2>Chụp lại, không trỏ tới</h2>
 *
 * Mã, tên, kiểu và giá trị chương trình được ghi thẳng vào bản ghi giảm giá. {@code promotion}
 * chỉ để truy vết. §4.1 quy tắc 8: "sau khi xác nhận bán, sửa chương trình gốc không thay đổi
 * hợp đồng đã ký" — và nếu chỉ giữ khoá ngoại thì mỗi lần in lại hợp đồng cũ sẽ ra một con số
 * khác, tùy chương trình lúc đó đang được cấu hình thế nào.
 *
 * <h2>Preview cũ không được dùng để chốt</h2>
 *
 * Bên gọi đưa vào {@code quoteDigest} mà FE nhận từ preview, cùng với {@link Breakdown} vừa
 * được <strong>tính lại</strong>. Hai giá trị khác nhau nghĩa là có gì đó đã đổi giữa hai
 * thời điểm — bỏ một dòng, sửa số lượng, hoặc chính chương trình bị sửa — và số tiền cũ không
 * còn hiệu lực. Trả {@code QUOTE_CHANGED} (TK04) để người dùng xem lại rồi xác nhận, thay vì
 * ghi một con số không ai còn nhìn thấy.
 *
 * <p>Lưu ý thứ tự: bên gọi phải tính lại TRƯỚC rồi mới so. So bằng chính giá trị FE gửi lên
 * là không so gì cả.
 *
 * <h2>Một dòng mỗi NGUỒN (đợt C)</h2>
 *
 * D09 (một nguồn mỗi hợp đồng) đã thay bằng cộng dồn KM + giảm tay (PAY-02, ORD-01): V35 bỏ
 * {@code ux_contract_discounts_order}, thay bằng {@code ux_contract_discounts_order_source}. Một
 * đơn có tối đa hai dòng ({@code program}, {@code manual}); mỗi lần gọi {@link #chot} ghi đúng
 * một dòng theo {@code breakdown.source()}. Gọi lại cùng nguồn vẫn là replay như trước.
 */
@Service
@RequiredArgsConstructor
public class ContractDiscountService {

    private final ContractDiscountRepository repository;

    /**
     * Ghi nguồn giảm cho đơn, hoặc trả lại bản đã ghi nếu số tiền không đổi.
     *
     * @param order        đơn của hợp đồng đang chốt
     * @param breakdown    kết quả vừa TÍNH LẠI ở BE, không phải kết quả FE gửi lên
     * @param digestFromFe {@code quoteDigest} nhận từ preview; null = FE chưa preview
     * @param promotion    chương trình đã qua kiểm điều kiện, null khi không dùng chương trình
     * @param actorUserId  người chốt bán
     * @return bản ghi giảm giá, hoặc {@link Optional#empty()} khi hợp đồng không có khoản giảm
     *         cấp hợp đồng nào (giảm từng dòng đã nằm ở {@code order_items})
     * @throws StateConflictException {@code QUOTE_CHANGED} khi preview đã cũ,
     *         {@code IDEMPOTENCY_CONFLICT} khi đơn đã có nguồn giảm khác nội dung
     */
    @Transactional
    public Optional<ContractDiscount> chot(Order order, Breakdown breakdown, String digestFromFe,
                                           Promotion promotion, Long actorUserId) {
        if (digestFromFe != null && !digestFromFe.equals(breakdown.fingerprint())) {
            throw new StateConflictException("QUOTE_CHANGED",
                    "Giá đã thay đổi so với lần xem trước. Xem lại bảng giá rồi xác nhận.");
        }

        Long tenantId = order.getTenant().getId();
        String nguon = breakdown.source() == DiscountSource.PROGRAM ? "program" : "manual";
        /* Đọc DANH SÁCH rồi lọc theo nguồn: findByTenantIdAndOrderId kiểu Optional ném lỗi khi
           đơn đã có dòng của nguồn kia (KM + giảm tay). */
        /* 31/10: một hợp đồng có thể có NHIỀU dòng `program` — mỗi chương trình một dòng (V52). Dòng
           "đã có" của một chương trình là dòng cùng nguồn VÀ cùng chương trình. */
        Long kmId = breakdown.source() == DiscountSource.PROGRAM ? breakdown.promotionId() : null;
        Optional<ContractDiscount> daCo = repository.findAllByTenantIdAndOrderIdOrderByIdAsc(tenantId, order.getId())
                .stream().filter(d -> nguon.equals(d.getSource()))
                .filter(d -> kmId == null || (d.getPromotion() != null && kmId.equals(d.getPromotion().getId())))
                .findFirst();
        if (daCo.isPresent()) {
            ContractDiscount cu = daCo.get();
            /* Gọi lại cùng một lệnh: nếu ra đúng con số cũ thì đây là retry, trả lại bản cũ.
               Ra con số khác thì có hai sự thật về tiền của cùng một hợp đồng, và đoán bừa cái
               nào đúng là cách tạo ra tiền không có thật. */
            if (cu.getDiscountAmount().compareTo(breakdown.discountAmount()) == 0
                    && cu.getBaseAmount().compareTo(breakdown.baseAmount()) == 0) {
                return daCo;
            }
            throw new StateConflictException("IDEMPOTENCY_CONFLICT",
                    "Hợp đồng đã có nguồn giảm giá khác: đã ghi "
                            + cu.getDiscountAmount().toPlainString() + ", lần này tính ra "
                            + breakdown.discountAmount().toPlainString() + ".");
        }

        /* Không có khoản giảm cấp hợp đồng thì không tạo bản ghi rỗng. Phần giảm do hạ đơn giá
           từng dòng đã nằm ở order_items.discount_amount; một dòng contract_discounts toàn số 0
           chỉ làm báo cáo phải lọc thêm một điều kiện. */
        if (breakdown.source() == DiscountSource.NONE
                && breakdown.sourceDiscount().signum() == 0) {
            return Optional.empty();
        }

        Tenant tenant = order.getTenant();
        ContractDiscount moi = ContractDiscount.builder()
                .tenant(tenant)
                .order(order)
                .source(nguon)
                .promotion(promotion)
                // Snapshot: các giá trị này phải sống sót qua mọi lần sửa chương trình gốc.
                .promotionCodeSnapshot(breakdown.promotionCode())
                .promotionNameSnapshot(breakdown.promotionName())
                .promotionKindSnapshot(breakdown.promotionKind())
                .promotionValueSnapshot(breakdown.promotionValue())
                .manualReason(breakdown.manualReason())
                .baseAmount(breakdown.baseAmount())
                .lineDiscount(breakdown.lineDiscount())
                .sourceDiscount(breakdown.sourceDiscount())
                .discountAmount(breakdown.discountAmount())
                .capAmount(breakdown.capAmount())
                .effectiveRate(breakdown.effectiveRate())
                .pricingFingerprint(breakdown.fingerprint())
                .createdBy(actorUserId)
                .build();
        return Optional.of(repository.save(moi));
    }

    /**
     * Chương trình này đã được dùng trên hợp đồng nào chưa.
     *
     * <p>§4.3: "chỉ cho xóa bản nháp chưa từng được sử dụng. API vẫn phải kiểm tra tham chiếu
     * trước khi xóa." Khoá ngoại {@code fk_contract_discounts_promotion} (không CASCADE) đã
     * chặn ở tầng DB; hàm này để tầng ứng dụng trả lời bằng một thông điệp đọc được thay vì
     * một lỗi ràng buộc.
     */
    @Transactional(readOnly = true)
    public boolean daDuocDung(Long tenantId, Long promotionId) {
        return repository.existsByTenantIdAndPromotionId(tenantId, promotionId);
    }

    /** Dòng giảm tay của đơn (nếu có) — nguồn của ORD-01 duyệt vượt hạn mức. */
    @Transactional(readOnly = true)
    public Optional<ContractDiscount> giamTayCuaDon(Long tenantId, Long orderId) {
        return repository.findAllByTenantIdAndOrderIdOrderByIdAsc(tenantId, orderId).stream()
                .filter(d -> "manual".equals(d.getSource())).findFirst();
    }

    /** Mọi dòng giảm của đơn, theo thứ tự ghi: mỗi chương trình một dòng program, rồi dòng manual. */
    @Transactional(readOnly = true)
    public java.util.List<ContractDiscount> cuaDon(Long tenantId, Long orderId) {
        return repository.findAllByTenantIdAndOrderIdOrderByIdAsc(tenantId, orderId);
    }
}
