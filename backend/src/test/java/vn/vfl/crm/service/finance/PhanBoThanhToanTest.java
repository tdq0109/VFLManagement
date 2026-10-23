package vn.vfl.crm.service.finance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.sales.PaymentAllocation;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.repository.PaymentAllocationRepository;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Chia phiếu thu xuống dòng đơn.
 *
 * <h2>Vì sao bài test này tồn tại</h2>
 *
 * {@code payment_allocations} được ĐỌC ở {@code MembershipEligibilityService} nhưng cho tới
 * 24/09 không một dòng mã nào GHI vào đó. Các bài test của module hội viên mock
 * {@code PaymentAllocationRepository} và trả về danh sách dựng sẵn, nên chúng mô tả một thế
 * giới có ai đó ghi allocation — thế giới ấy không tồn tại, và hợp đồng đã thu đủ tiền vẫn để
 * gói nằm ở "Chờ kích hoạt" với dòng chữ "Đã thu 0/16000000.00".
 *
 * <p>Nên ở đây KHÔNG mock phía ghi: bài test bắt lấy chính các thực thể được lưu và kiểm số
 * tiền trên chúng.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Phân bổ phiếu thu xuống dòng đơn")
class PhanBoThanhToanTest {

    private static final long TENANT = 7L;

    @Mock private OrderItemRepository orderItemRepository;
    @Mock private PaymentAllocationRepository paymentAllocationRepository;
    @InjectMocks private PhanBoThanhToan service;

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Order order(Long id) {
        Order o = new Order();
        o.setId(id);
        o.setTenant(tenant());
        return o;
    }

    private OrderItem dong(Long id, String gross, String taxRate) {
        BigDecimal g = new BigDecimal(gross);
        BigDecimal r = new BigDecimal(taxRate);
        // Thuế chứa trong gross của dòng (gross = net + tax) — cách nào lập dòng cũng thoả.
        return dong(id, gross, taxRate, g.multiply(r).divide(BigDecimal.ONE.add(r), 2, java.math.RoundingMode.HALF_UP)
                .toPlainString());
    }

    private OrderItem dong(Long id, String gross, String taxRate, String tax) {
        OrderItem d = new OrderItem();
        d.setId(id);
        d.setGrossAmount(new BigDecimal(gross));
        d.setTaxRate(new BigDecimal(taxRate));
        d.setTaxAmount(new BigDecimal(tax));
        d.setNetAmount(d.getGrossAmount().subtract(d.getTaxAmount()));
        return d;
    }

    private Payment phieu(String soTien, String huong) {
        return Payment.builder()
                .id(99L).tenant(tenant()).direction(huong)
                .status("pending").amount(new BigDecimal(soTien))
                .build();
    }

    private List<PaymentAllocation> batLay() {
        ArgumentCaptor<PaymentAllocation> pa = ArgumentCaptor.forClass(PaymentAllocation.class);
        verify(paymentAllocationRepository, org.mockito.Mockito.atLeastOnce()).save(pa.capture());
        return pa.getAllValues();
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("thu đủ một dòng: allocation bằng đúng số tiền phiếu, thuế TÁCH khỏi gross")
    void motDongThuDu() {
        Order o = order(1L);
        given(paymentAllocationRepository.findByPaymentId(99L)).willReturn(List.of());
        given(orderItemRepository.findByOrderId(1L))
                .willReturn(List.of(dong(10L, "16000000.00", "0.08")));

        service.phanBo(phieu("16000000.00", "receipt"), o);

        List<PaymentAllocation> ra = batLay();
        assertThat(ra).hasSize(1);
        PaymentAllocation a = ra.get(0);
        assertThat(a.getGrossAmount()).isEqualByComparingTo("16000000.00");
        // Thuế nằm TRONG gross: 16.000.000 × 0,08 / 1,08
        assertThat(a.getTaxAmount()).isEqualByComparingTo("1185185.19");
        // ck_payment_allocations_2: gross = net + tax, đúng tuyệt đối.
        assertThat(a.getNetAmount().add(a.getTaxAmount())).isEqualByComparingTo(a.getGrossAmount());
    }

    @Test
    @DisplayName("QĐ1: thu đủ dòng 1.333.332 (thuế làm tròn 98.765) — thuế phân bổ khớp đúng thuế dòng")
    void thueTheoTyLeCuaDong() {
        Order o = order(1L);
        given(paymentAllocationRepository.findByPaymentId(99L)).willReturn(List.of());
        // 1.234.567 chưa VAT, thuế 8% làm tròn tới đồng = 98.765 (không phải 98.765,33 tách ngược).
        given(orderItemRepository.findByOrderId(1L))
                .willReturn(List.of(dong(10L, "1333332.00", "0.08", "98765.00")));

        service.phanBo(phieu("1333332.00", "receipt"), o);

        PaymentAllocation a = batLay().get(0);
        assertThat(a.getTaxAmount()).isEqualByComparingTo("98765.00");
        assertThat(a.getNetAmount()).isEqualByComparingTo("1234567.00");
    }

    @Test
    @DisplayName("thu một phần: allocation đúng phần đã thu, không phải giá trị dòng")
    void thuMotPhan() {
        Order o = order(1L);
        given(paymentAllocationRepository.findByPaymentId(99L)).willReturn(List.of());
        given(orderItemRepository.findByOrderId(1L))
                .willReturn(List.of(dong(10L, "16000000.00", "0.08")));

        service.phanBo(phieu("4000000.00", "receipt"), o);

        assertThat(batLay().get(0).getGrossAmount()).isEqualByComparingTo("4000000.00");
    }

    @Test
    @DisplayName("nhiều dòng: chia theo tỷ trọng, và Σ allocation ≡ số tiền phiếu")
    void nhieuDongChiaTheoTyTrong() {
        Order o = order(1L);
        given(paymentAllocationRepository.findByPaymentId(99L)).willReturn(List.of());
        given(orderItemRepository.findByOrderId(1L)).willReturn(List.of(
                dong(10L, "10000000.00", "0.08"),
                dong(11L, "20000000.00", "0.08")));

        service.phanBo(phieu("9000000.00", "receipt"), o);

        List<PaymentAllocation> ra = batLay();
        assertThat(ra).hasSize(2);
        assertThat(ra.get(0).getGrossAmount()).isEqualByComparingTo("3000000.00");
        assertThat(ra.get(1).getGrossAmount()).isEqualByComparingTo("6000000.00");
        BigDecimal tong = ra.stream().map(PaymentAllocation::getGrossAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(tong).isEqualByComparingTo("9000000.00");
    }

    @Test
    @DisplayName("phần dư làm tròn dồn vào dòng cuối — tổng khớp tuyệt đối, không xấp xỉ")
    void phanDuDonVaoDongCuoi() {
        Order o = order(1L);
        given(paymentAllocationRepository.findByPaymentId(99L)).willReturn(List.of());
        given(orderItemRepository.findByOrderId(1L)).willReturn(List.of(
                dong(10L, "1.00", "0"), dong(11L, "1.00", "0"), dong(12L, "1.00", "0")));

        service.phanBo(phieu("10.00", "receipt"), o);

        BigDecimal tong = batLay().stream().map(PaymentAllocation::getGrossAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(tong).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("phiếu CHI không phân bổ — tác động của hoàn tiền lên ngưỡng chưa ai chốt")
    void phieuChiKhongPhanBo() {
        service.phanBo(phieu("1000000.00", "refund"), order(1L));
        verify(paymentAllocationRepository, never()).save(any());
    }

    @Test
    @DisplayName("bấm lại lệnh đã ghi phiếu không nhân đôi allocation")
    void khongPhanBoHaiLan() {
        given(paymentAllocationRepository.findByPaymentId(99L))
                .willReturn(List.of(PaymentAllocation.builder().id(1L).build()));

        service.phanBo(phieu("16000000.00", "receipt"), order(1L));

        verify(paymentAllocationRepository, never()).save(any());
    }

    @Test
    @DisplayName("đơn không có giá trị phải thu thì không ghi dòng nào (ck đòi gross > 0)")
    void donGiaTriKhongThiBoQua() {
        given(paymentAllocationRepository.findByPaymentId(99L)).willReturn(List.of());
        given(orderItemRepository.findByOrderId(1L))
                .willReturn(List.of(dong(10L, "0.00", "0")));

        service.phanBo(phieu("1000000.00", "receipt"), order(1L));

        verify(paymentAllocationRepository, never()).save(any());
    }
}
