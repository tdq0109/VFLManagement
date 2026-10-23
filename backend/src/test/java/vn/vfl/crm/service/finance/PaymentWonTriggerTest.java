package vn.vfl.crm.service.finance;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.OrderRepository;
import vn.vfl.crm.repository.PaymentRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.LeadService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Mốc Won: khoản thu đã xác minh, dương, đầu tiên của đơn.
 *
 * <p>Đây là mốc mà yêu cầu Phase 1 nêu trực tiếp. Hai tài liệu khác đặt Won ở chỗ khác — D17
 * của bản phân tích v2 đặt sau complete, D01 của bộ thiết kế hợp đồng đặt ở "Done sau ký + đủ
 * tiền". Mâu thuẫn đã ghi trong decision log; các ca dưới đây kiểm đúng bản đang được giữ và
 * sẽ phải viết lại nếu PO chốt mốc khác.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentWonTriggerTest {

    private static final Long TENANT = 1L;
    private static final Long USER = 55L;
    private static final Long ORDER = 700L;
    private static final Long PAYMENT = 800L;

    @Mock private PaymentRepository paymentRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private LeadService leadService;
    @Mock private AuditService auditService;
    @Mock private vn.vfl.crm.service.sales.DonKhongHopDongService donKhongHopDong;
    @Mock private org.springframework.context.ApplicationEventPublisher events;

    @InjectMocks private PaymentService service;

    @BeforeEach
    void auth() {
        TenantUserPrincipal principal = new TenantUserPrincipal(
                USER, "nv.test", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of(), Set.of("PAYMENT_CONFIRM"),
                java.util.Map.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    private Payment pendingReceipt(Lead lead, String amount) {
        Tenant t = new Tenant();
        t.setId(TENANT);
        Order order = new Order();
        order.setId(ORDER);
        order.setTenant(t);
        order.setLead(lead);

        Payment p = new Payment();
        p.setId(PAYMENT);
        p.setTenant(t);
        p.setOrder(order);
        p.setStatus("pending");
        p.setDirection("receipt");
        p.setAmount(new BigDecimal(amount));
        p.setPaidAt(OffsetDateTime.now());
        return p;
    }

    private Lead lead(String stage) {
        Lead l = new Lead();
        l.setId(300L);
        l.setStage(stage);
        return l;
    }

    private void wire(Payment p) {
        given(paymentRepository.findByTenantIdAndId(TENANT, PAYMENT)).willReturn(Optional.of(p));
        given(paymentRepository.save(any(Payment.class))).willAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("khoản thu xác minh dương đầu tiên đặt lead sang won")
    void khoanThuXacMinhDauTienDatWon() {
        Lead lead = lead("contacted");
        Payment p = pendingReceipt(lead, "5000000.00");
        wire(p);

        service.confirmPayment(PAYMENT);

        verify(leadService).markWon(eq(lead), eq(ORDER), eq(PAYMENT));
    }

    @Test
    @DisplayName("lead đã won thì không đặt mốc lần hai")
    void daWonThiKhongDatLanHai() {
        Lead lead = lead("won");
        Payment p = pendingReceipt(lead, "5000000.00");
        wire(p);

        service.confirmPayment(PAYMENT);

        verify(leadService, never()).markWon(any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("đơn không gắn lead thì không có mốc nào để đặt")
    void donKhongGanLead() {
        Payment p = pendingReceipt(null, "5000000.00");
        wire(p);

        service.confirmPayment(PAYMENT);

        verify(leadService, never()).markWon(any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("phiếu hoàn tiền không đặt won")
    void phieuHoanKhongDatWon() {
        Lead lead = lead("contacted");
        Payment p = pendingReceipt(lead, "5000000.00");
        p.setDirection("refund");
        wire(p);

        service.confirmPayment(PAYMENT);

        verify(leadService, never()).markWon(any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("phiếu thứ hai của cùng đơn không tạo mốc won thứ hai")
    void phieuThuHaiKhongTaoMocThuHai() {
        // Lần xác minh đầu đã đổi stage sang 'won'; lần thứ hai nhìn thấy điều đó và dừng.
        Lead lead = lead("contacted");
        Payment first = pendingReceipt(lead, "3000000.00");
        wire(first);
        service.confirmPayment(PAYMENT);
        lead.setStage("won");

        Payment second = pendingReceipt(lead, "2000000.00");
        second.setId(PAYMENT + 1);
        given(paymentRepository.findByTenantIdAndId(TENANT, PAYMENT + 1))
                .willReturn(Optional.of(second));
        service.confirmPayment(PAYMENT + 1);

        verify(leadService, times(1)).markWon(any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("lần xác minh đầu lỡ mốc thì lần sau vẫn đặt được — không kẹt vĩnh viễn")
    void loMocLanDauVanDatDuocLanSau() {
        /* Bản cũ đòi "đếm được đúng một phiếu đã xác minh". Nếu lần đầu không kích hoạt được
           (đơn chưa gắn lead lúc đó), đến phiếu thứ hai con số đã là 2 và điều kiện không bao
           giờ đúng nữa — khách trả tiền mà lead ở lại trạng thái cũ vĩnh viễn. */
        Lead lead = lead("contacted");
        Payment second = pendingReceipt(lead, "2000000.00");
        // Đơn đã có một phiếu xác minh trước đó nhưng lead vẫn chưa won.
        given(paymentRepository.findByOrderId(ORDER)).willReturn(List.of(
                pendingReceipt(lead, "3000000.00"), second));
        wire(second);

        service.confirmPayment(PAYMENT);

        verify(leadService).markWon(eq(lead), eq(ORDER), eq(PAYMENT));
    }

    @Test
    @DisplayName("khoản thu bằng 0 không đặt won")
    void khoanThuBangKhongKhongDatWon() {
        Lead lead = lead("contacted");
        Payment p = pendingReceipt(lead, "0.00");
        wire(p);

        service.confirmPayment(PAYMENT);

        verify(leadService, never()).markWon(any(), anyLong(), anyLong());
    }
}
