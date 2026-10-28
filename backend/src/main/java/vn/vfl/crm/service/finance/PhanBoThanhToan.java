package vn.vfl.crm.service.finance;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.sales.PaymentAllocation;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.repository.PaymentAllocationRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Chia một phiếu thu xuống các dòng của đơn hàng ({@code payment_allocations}).
 *
 * <h2>Vì sao phải có, và vì sao tới 24/09 mới có</h2>
 *
 * {@code MembershipEligibilityService.collectedFor()} tính tỷ lệ đã thu của một gói HOÀN TOÀN
 * từ {@code payment_allocations} — không đọc {@code payments}. Nhưng trước thay đổi này
 * <strong>không một dòng mã nào trong toàn hệ thống ghi vào bảng đó</strong>: nó chỉ được đọc.
 *
 * <p>Hệ quả đo được (kiểm thử 24/09): HD-00022 đã {@code Đang hiệu lực}, phiếu thu 16.000.000
 * ở trạng thái {@code confirmed}, còn phải thu 0 ₫ — nhưng gói MEM-000004 vẫn
 * {@code Chờ kích hoạt} và màn Hội viên báo <em>"Đã thu 0/16000000.00 (0%, yêu cầu 100%)"</em>.
 * Không phải luồng hợp đồng quên phân bổ; chưa từng có luồng nào phân bổ.
 *
 * <p>Test không bắt được vì các bài test của module hội viên <em>mock</em>
 * {@code PaymentAllocationRepository} và trả về danh sách dựng sẵn. Mock cho phép bài test
 * mô tả một thế giới mà ở đó có ai đó ghi allocation — thế giới ấy không tồn tại.
 *
 * <h2>Ghi lúc TẠO phiếu, không phải lúc xác minh</h2>
 *
 * Truy vấn đọc đã lọc {@code p.status = 'confirmed'}, nên allocation của một phiếu còn
 * {@code pending} tồn tại mà không được tính; phiếu bị huỷ chuyển sang {@code void} và rơi ra
 * khỏi truy vấn. Một chỗ ghi duy nhất, và trạng thái phiếu tự quyết định nó có giá trị hay
 * chưa — không cần bước đồng bộ thứ hai lúc xác minh, tức không có chỗ cho hai bảng lệch nhau.
 */
@Service
@RequiredArgsConstructor
public class PhanBoThanhToan {

    private final OrderItemRepository orderItemRepository;
    private final PaymentAllocationRepository paymentAllocationRepository;

    /**
     * Chia {@code payment} xuống các dòng của {@code order} theo tỷ trọng giá trị dòng.
     *
     * <p>Chỉ áp cho phiếu THU. Phiếu chi ({@code direction = 'refund'}) cố ý chưa phân bổ:
     * truy vấn của phần kích hoạt đã lọc {@code direction = 'receipt'} nên một allocation của
     * phiếu chi không được tính vào đâu cả, và việc hoàn tiền tác động thế nào tới ngưỡng kích
     * hoạt là một quyết định nghiệp vụ chưa ai chốt. Ghi bừa một dòng vào đây sẽ là tự đặt ra
     * quy tắc đó.
     */
    public void phanBo(Payment payment, Order order) {
        if (payment == null || order == null) return;
        if (!"receipt".equals(payment.getDirection())) return;

        BigDecimal soTien = payment.getAmount();
        if (soTien == null || soTien.signum() <= 0) return;

        // Bấm lại một lệnh đã ghi phiếu không được nhân đôi allocation.
        if (!paymentAllocationRepository.findByPaymentId(payment.getId()).isEmpty()) return;

        List<OrderItem> dong = orderItemRepository.findByOrderId(order.getId());
        if (dong.isEmpty()) return;

        BigDecimal tong = BigDecimal.ZERO;
        for (OrderItem d : dong) {
            tong = tong.add(giaTriDong(d));
        }
        /* Đơn không có giá trị phải thu thì không có gì để chia. Điều kiện kích hoạt cho gói
           miễn phí đi đường riêng (free-activation), không đi qua tỷ lệ thanh toán. */
        if (tong.signum() <= 0) return;

        BigDecimal daChia = BigDecimal.ZERO;
        for (int i = 0; i < dong.size(); i++) {
            OrderItem d = dong.get(i);
            BigDecimal phan;
            if (i == dong.size() - 1) {
                /* Dồn phần dư vào dòng cuối để Σ allocation ≡ số tiền phiếu, bằng nhau tuyệt
                   đối. Cùng quy ước với ContractPricingCalculator.phanBo(). */
                phan = soTien.subtract(daChia);
            } else {
                phan = soTien.multiply(giaTriDong(d))
                        .divide(tong, 2, RoundingMode.HALF_UP);
            }
            daChia = daChia.add(phan);

            // ck_payment_allocations_1 đòi gross > 0: dòng không nhận được đồng nào thì bỏ qua.
            if (phan.signum() <= 0) continue;

            /* Tiền thu là tiền khách trả, ĐÃ GỒM thuế của dòng (gross = net + tax, ck_order_items_6),
               nên phần thuế của khoản thu được tách theo đúng tỷ lệ thuế / gross CỦA DÒNG — thu đủ thì
               Σ thuế phân bổ ≡ thuế dòng, kể cả khi thuế dòng được làm tròn theo QĐ1 (cộng thêm,
               ThueVat). Dòng chưa có gross (không thể với ck_5, nhưng phòng hờ) thì tách theo thuế suất.
               net suy bằng phép trừ để ck_payment_allocations_2 (gross = net + tax) đúng tuyệt đối. */
            BigDecimal thueSuat = d.getTaxRate() == null ? BigDecimal.ZERO : d.getTaxRate();
            BigDecimal grossDong = d.getGrossAmount() == null ? BigDecimal.ZERO : d.getGrossAmount();
            BigDecimal thueDong = d.getTaxAmount() == null ? BigDecimal.ZERO : d.getTaxAmount();
            BigDecimal thue = thueSuat.signum() == 0
                    ? BigDecimal.ZERO.setScale(2)
                    : grossDong.signum() > 0
                            ? phan.multiply(thueDong).divide(grossDong, 2, RoundingMode.HALF_UP)
                            : phan.multiply(thueSuat).divide(BigDecimal.ONE.add(thueSuat), 2, RoundingMode.HALF_UP);
            if (thue.compareTo(phan) > 0) thue = phan;
            BigDecimal net = phan.subtract(thue);

            paymentAllocationRepository.save(PaymentAllocation.builder()
                    .tenant(payment.getTenant())
                    .payment(payment)
                    .orderItem(d)
                    .grossAmount(phan)
                    .taxAmount(thue)
                    .netAmount(net)
                    .allocatedPosFee(BigDecimal.ZERO)
                    .build());
        }
    }

    private static BigDecimal giaTriDong(OrderItem d) {
        BigDecimal v = d.getGrossAmount() != null ? d.getGrossAmount() : d.getNetAmount();
        return v == null ? BigDecimal.ZERO : v;
    }
}
