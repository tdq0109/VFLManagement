package vn.vfl.crm.service.sales.contract;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.GrantRequest;
import vn.vfl.crm.dto.membership.GrantResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.OrderItemParticipant;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.ContractRepository;
import vn.vfl.crm.repository.MembershipRepository;
import vn.vfl.crm.repository.OrderItemRepository;
import vn.vfl.crm.repository.OrderItemParticipantRepository;
import vn.vfl.crm.repository.PaymentRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.LeadService;
import vn.vfl.crm.service.membership.MembershipGrantService;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Nút "Xác nhận đã thanh toán" trên màn hợp đồng.
 *
 * <p>Chủ dự án chốt Sale/PT được chủ động xác nhận. Các ca dưới đây kiểm rằng điều đó KHÔNG
 * kéo theo việc bỏ kiểm quyền hay bỏ kiểm tiền: vẫn phải có quyền tại đúng CLB, vẫn phải có
 * phiếu thu thật, và thu thiếu thì gói không được cấp.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractPaymentConfirmationServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long USER = 55L;
    private static final Long CONTRACT = 600L;
    private static final Long ORDER = 700L;
    private static final Long ITEM = 800L;

    @Mock private ContractRepository contractRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private OrderItemParticipantRepository orderItemParticipantRepository;
    @Mock private PaymentRepository paymentRepository;
    @Mock private MembershipRepository membershipRepository;
    @Mock private MembershipGrantService grantService;
    @Mock private vn.vfl.crm.service.membership.MembershipActivationService activationService;
    @Mock private LeadService leadService;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;

    @InjectMocks private ContractPaymentConfirmationService service;

    private Tenant tenant;
    private Order order;
    private Contract contract;

    @BeforeEach
    void setUp() {
        TenantUserPrincipal principal = new TenantUserPrincipal(
                USER, "sale@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of("PAYMENT_CONFIRM"),
                Map.of(BRANCH, Set.of("STAFF")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));

        tenant = new Tenant();
        tenant.setId(TENANT);
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Customer customer = new Customer();
        customer.setId(900L);

        order = new Order();
        order.setId(ORDER);
        order.setTenant(tenant);
        order.setBranch(branch);
        order.setCustomer(customer);
        order.setStatus("draft");

        contract = Contract.builder()
                .id(CONTRACT).tenant(tenant).order(order)
                .contractNo("HD-00001").contractType("new")
                .status("draft").workflowStatus(ContractWorkflow.DRAFT)
                .build();

        /* Lệnh nạp hợp đồng KÈM khoá ghi, không phải findById: chống lặp của nó dựa vào việc
           đọc workflow_status, và phép đọc ấy chỉ đúng khi hai lời gọi không chạy song song. */
        given(contractRepository.khoaDeGhi(TENANT, CONTRACT)).willReturn(Optional.of(contract));
        given(contractRepository.save(any())).willAnswer(i -> i.getArgument(0));
        given(paymentRepository.save(any())).willAnswer(i -> i.getArgument(0));
        given(grantService.grantAfterPayment(any())).willReturn(
                GrantResponse.builder().memberships(List.of()).instanceCount(1)
                        .idempotentReplay(false).build());
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(anyLong(), anyLong()))
                .willReturn(List.of());
    }

    private OrderItem item(String gross) {
        OrderItem i = new OrderItem();
        i.setId(ITEM);
        i.setGrossAmount(new BigDecimal(gross));
        return i;
    }

    private Payment receipt(String status, String amount) {
        Payment p = new Payment();
        p.setId(801L);
        p.setTenant(tenant);
        p.setOrder(order);
        p.setStatus(status);
        p.setDirection("receipt");
        p.setAmount(new BigDecimal(amount));
        return p;
    }

    /** Hợp đồng đã ký từ trước (ký trên màn) — nút xác nhận tiền đi tiếp tới cấp + kích hoạt. */
    private void daKy() {
        contract.setSignedAt(java.time.OffsetDateTime.now().minusMinutes(5));
        contract.setSignatureMode("on_screen");
    }

    private void donHang(String grossTong, List<Payment> payments) {
        given(orderItemRepository.findByOrderId(ORDER)).willReturn(List.of(item(grossTong)));
        given(paymentRepository.findByOrderId(ORDER)).willReturn(payments);
    }

    // ════════════════════════════════════════════════════════════════════
    // Quyền
    // ════════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("quyền kiểm TẠI CLB bán, không phải 'có quyền ở đâu đó'")
    void quyenKiemTaiClbBan() {
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        willThrow(new InsufficientScopeException("PAYMENT_CONFIRM", BRANCH))
                .given(permissionEvaluator).requirePermission(any(), eq("PAYMENT_CONFIRM"), eq(BRANCH));

        assertThatThrownBy(() -> service.xacNhanDaThanhToan(CONTRACT, "k1"))
                .isInstanceOf(InsufficientScopeException.class);

        verify(grantService, never()).grantAfterPayment(any());
        verify(paymentRepository, never()).save(any());
    }

    // ════════════════════════════════════════════════════════════════════
    // Tiền
    // ════════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("chưa có phiếu thu nào thì không bấm 'đã thanh toán' được")
    void chuaCoPhieuThuThiKhongXacNhanDuoc() {
        // Bấm nút khi sổ chưa có đồng nào sẽ tạo ra tiền không tồn tại.
        donHang("10000000.00", List.of());

        assertThatThrownBy(() -> service.xacNhanDaThanhToan(CONTRACT, "k1"))
                .isInstanceOf(FieldValidationException.class);

        verify(grantService, never()).grantAfterPayment(any());
    }

    /** Gói vừa cấp, ở trạng thái pending — thứ luồng mới sẽ cố kích hoạt ngay. */
    private vn.vfl.crm.entity.membership.Membership goiVuaCap(long id) {
        var m = new vn.vfl.crm.entity.membership.Membership();
        m.setId(id);
        m.setMembershipNo("MEM-%06d".formatted(id));
        m.setStatus("pending");
        return m;
    }

    private void capGoiTraVe(long membershipId) {
        given(grantService.grantAfterPayment(any())).willReturn(GrantResponse.builder()
                .memberships(List.of(vn.vfl.crm.dto.membership.MembershipResponse.builder()
                        .id(String.valueOf(membershipId)).build()))
                .instanceCount(1).idempotentReplay(false).build());
        given(membershipRepository.findById(membershipId))
                .willReturn(Optional.of(goiVuaCap(membershipId)));
    }

    // ═══════════════════════════════════════════════════════════════════
    // outcome — một giá trị thay cho việc FE tự ghép ba cờ
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("thu đủ, gói sống ngay → ACTIVATED")
    void ketCucActivated() {
        daKy();
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        capGoiTraVe(511L);
        given(activationService.kichHoatSauThanhToan(any(), any())).willReturn(null);

        assertThat(service.xacNhanDaThanhToan(CONTRACT, "k1").outcome())
                .isEqualTo(ContractPaymentConfirmationService.KetCuc.ACTIVATED);
    }

    @Test
    @DisplayName("thu một phần → PARTIAL, KHÔNG phải AWAITING_ACTIVATION")
    void ketCucPartial() {
        /* Hai tình huống này cùng cho daHoanTat = false, nên chúng trông giống hệt nhau với
           bất cứ ai chỉ đọc cờ đó — chính là lý do outcome tồn tại. */
        donHang("10000000.00", List.of(receipt("pending", "4000000.00")));

        assertThat(service.xacNhanDaThanhToan(CONTRACT, "k1").outcome())
                .isEqualTo(ContractPaymentConfirmationService.KetCuc.PARTIAL);
    }

    @Test
    @DisplayName("thu đủ nhưng gói chưa kích hoạt được → AWAITING_ACTIVATION")
    void ketCucAwaitingActivation() {
        daKy();
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        capGoiTraVe(512L);
        given(activationService.kichHoatSauThanhToan(any(), any()))
                .willReturn("Gói chưa có quyền lợi nào.");

        assertThat(service.xacNhanDaThanhToan(CONTRACT, "k1").outcome())
                .isEqualTo(ContractPaymentConfirmationService.KetCuc.AWAITING_ACTIVATION);
    }

    @Test
    @DisplayName("gói hẹn ngày sau → SCHEDULED, không phải ACTIVATED")
    void ketCucScheduled() {
        daKy();
        /* Khách chưa vào cửa được hôm nay, nên màn không được nói "Đang hiệu lực" trống không.
        
           Đọc TRẠNG THÁI thật của gói. Bản đầu của ca này dựng `status = "active"` kèm
           validFrom tương lai — đó là hình dạng TRƯỚC V12, và chính hình dạng ấy là lý do V12
           ra đời: mọi chỗ hỏi "gói sống chưa" bằng status = 'active' đều trả lời sai. Từ V12
           gói hẹn trước mang hẳn status `scheduled`. */
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        var goi = goiVuaCap(513L);
        goi.setStatus("scheduled");
        goi.setValidFrom(java.time.OffsetDateTime.now().plusDays(30));
        goi.setScheduledActivationAt(goi.getValidFrom());
        given(grantService.grantAfterPayment(any())).willReturn(GrantResponse.builder()
                .memberships(List.of(vn.vfl.crm.dto.membership.MembershipResponse.builder()
                        .id("513").build()))
                .instanceCount(1).idempotentReplay(false).build());
        given(membershipRepository.findById(513L)).willReturn(Optional.of(goi));
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(anyLong(), anyLong()))
                .willReturn(List.of(goi));
        given(activationService.kichHoatSauThanhToan(any(), any())).willReturn(null);

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");
        assertThat(res.outcome()).isEqualTo(ContractPaymentConfirmationService.KetCuc.SCHEDULED);
        /* QĐ10 (đợt C): gói hẹn ngày ⇒ hợp đồng LƯU "Chờ kích hoạt", KHÔNG completed. Trước V35
           nó ra completed + completed_at — màn báo "Đang hiệu lực" cho khách chưa vào cửa được. */
        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.AWAITING_ACTIVATION);
        assertThat(contract.getStatus()).isEqualTo("signed");
        assertThat(contract.getCompletedAt()).isNull();
    }

    @Test
    @DisplayName("bấm lại trên hợp đồng đã hoàn tất → REPLAY, đứng trước mọi kết cục khác")
    void ketCucReplay() {
        donHang("10000000.00", List.of());
        contract.setWorkflowStatus(ContractWorkflow.COMPLETED);

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.outcome()).isEqualTo(ContractPaymentConfirmationService.KetCuc.REPLAY);
        assertThat(res.idempotentReplay()).isTrue();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Chống chạy song song
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("lệnh nạp hợp đồng KÈM khoá ghi, không phải findById")
    void napKemKhoaGhi() {
        /* Nếu nạp bằng findById thì hai lần bấm song song cùng đọc `signed`, cùng kết luận
           "chưa hoàn tất", và cùng đi tiếp: hai mốc Won, hai dòng audit. */
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));

        service.xacNhanDaThanhToan(CONTRACT, "k1");

        verify(contractRepository).khoaDeGhi(TENANT, CONTRACT);
        verify(contractRepository, org.mockito.Mockito.never()).findById(any());
    }

    @Test
    @DisplayName("expectedVersion cũ thì từ chối — hợp đồng đã đổi từ lần client đọc")
    void expectedVersionCu() {
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        contract.setUpdatedAt(java.time.OffsetDateTime.parse("2026-09-24T10:00:00+07:00"));

        assertThatThrownBy(() -> service.xacNhanDaThanhToan(CONTRACT, "k1",
                java.time.OffsetDateTime.parse("2026-09-24T09:00:00+07:00")))
                .isInstanceOf(vn.vfl.crm.exception.StaleVersionException.class);
        verify(paymentRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("expectedVersion khớp thì chạy bình thường")
    void expectedVersionKhop() {
        daKy();
        var luc = java.time.OffsetDateTime.parse("2026-09-24T10:00:00+07:00");
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        contract.setUpdatedAt(luc);

        assertThat(service.xacNhanDaThanhToan(CONTRACT, "k1", luc).daHoanTat()).isTrue();
    }

    @Test
    @DisplayName("không truyền expectedVersion thì bỏ kiểm — quy ước first-writer-wins")
    void khongTruyenExpectedVersion() {
        daKy();
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        contract.setUpdatedAt(java.time.OffsetDateTime.now().minusDays(1));

        assertThat(service.xacNhanDaThanhToan(CONTRACT, "k1", null).daHoanTat()).isTrue();
    }

    @Test
    @DisplayName("thu đủ + kích hoạt được: gói SỐNG ngay, hợp đồng mới completed")
    void thuDuThiKichHoatLuon() {
        daKy();
        /* Quyết định nghiệp vụ 24/09: "Done hợp đồng = kích hoạt gói luôn". Trước đó gói ra
           đời ở pending và chờ người dùng sang màn Hội viên bấm nút thứ hai. */
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        capGoiTraVe(501L);
        given(activationService.kichHoatSauThanhToan(any(), any())).willReturn(null);

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        verify(activationService).kichHoatSauThanhToan(any(), any());
        assertThat(res.daHoanTat()).isTrue();
        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.COMPLETED);
        assertThat(res.vuongMacKichHoat()).isEmpty();
    }

    @Test
    @DisplayName("thu đủ nhưng P02 chặn: hợp đồng LƯU awaiting_activation, KHÔNG báo hoàn tất")
    void chuaKichHoatDuocThiKhongHoanTat() {
        daKy();
        /* Chỗ gây hiểu nhầm đang phải sửa: hợp đồng báo "Đang hiệu lực" trong khi gói vẫn
           "Chờ kích hoạt". `completed` phải đồng nghĩa với "gói đã sống". */
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        capGoiTraVe(502L);
        given(activationService.kichHoatSauThanhToan(any(), any()))
                .willReturn("Chưa kích hoạt được: chính sách P02 chưa được cấu hình.");

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.daHoanTat()).isFalse();
        // G13: gói vướng điều kiện cũng là "Chờ kích hoạt" — trạng thái lưu từ V35.
        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.AWAITING_ACTIVATION);
        assertThat(contract.getCompletedAt()).isNull();
        assertThat(res.vuongMacKichHoat()).hasSize(1);
        assertThat(res.vuongMacKichHoat().get(0)).contains("P02");
    }

    @Test
    @DisplayName("P02 chặn KHÔNG cuộn lại tiền: phiếu vẫn confirmed, gói vẫn được cấp")
    void chanKichHoatKhongCuonLaiTien() {
        daKy();
        /* Tiền là có thật. Huỷ một khoản đã thu vì gói chưa kích hoạt được thì sai hơn nhiều
           so với việc để hợp đồng chờ. */
        var phieu = receipt("pending", "10000000.00");
        donHang("10000000.00", List.of(phieu));
        capGoiTraVe(503L);
        given(activationService.kichHoatSauThanhToan(any(), any())).willReturn("Chưa đủ điều kiện");

        service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(phieu.getStatus()).isEqualTo("confirmed");
        verify(grantService).grantAfterPayment(any());
        // Chữ ký khách giữ nguyên — nút xác nhận tiền không ghi đè bằng "ký giấy".
        assertThat(contract.getSignedAt()).isNotNull();
        assertThat(contract.getSignatureMode()).isEqualTo("on_screen");
    }

    @Test
    @DisplayName("thu đủ: phiếu chuyển confirmed, gói được cấp, hợp đồng đóng")
    void thuDuThiHoanTat() {
        daKy();
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.daHoanTat()).isTrue();
        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.COMPLETED);
        assertThat(contract.getStatus()).isEqualTo("signed");
        assertThat(contract.getCompletedAt()).isNotNull();
        assertThat(contract.getCompletedBy()).isEqualTo(USER);
        verify(grantService).grantAfterPayment(any());
    }

    @Test
    @DisplayName("thu THIẾU: tiền vào sổ nhưng gói KHÔNG được cấp")
    void thuThieuThiKhongCapGoi() {
        // Cấp quyền lợi khi mới thu một phần là trao hàng trước khi có tiền.
        donHang("10000000.00", List.of(receipt("pending", "4000000.00")));

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.daHoanTat()).isFalse();
        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.AWAITING_PAYMENT);
        assertThat(res.conPhaiThu()).isEqualByComparingTo(new BigDecimal("6000000.00"));
        verify(grantService, never()).grantAfterPayment(any());
    }

    @Test
    @DisplayName("hoàn tiền đã xác minh bị trừ khỏi số đã thu")
    void hoanTienBiTru() {
        Payment thu = receipt("confirmed", "10000000.00");
        Payment hoan = receipt("confirmed", "3000000.00");
        hoan.setId(802L);
        hoan.setDirection("refund");
        donHang("10000000.00", List.of(thu, hoan));

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.daThu()).isEqualByComparingTo(new BigDecimal("7000000.00"));
        assertThat(res.daHoanTat()).isFalse();
        verify(grantService, never()).grantAfterPayment(any());
    }

    @Test
    @DisplayName("phiếu đang chờ KHÔNG tính là đã thu cho tới khi nút này xác nhận")
    void phieuChoKhongTinhLaDaThu() {
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        // Sau khi bấm thì phiếu mới thành confirmed và mới được cộng.
        assertThat(res.daThu()).isEqualByComparingTo(new BigDecimal("10000000.00"));
    }

    // ════════════════════════════════════════════════════════════════════
    // Mốc Won và bấm lại
    // ════════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("khoản thu xác minh dương đầu tiên đặt lead sang won")
    void datMocWon() {
        Lead lead = new Lead();
        lead.setId(300L);
        lead.setStage("contacted");
        order.setLead(lead);
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));

        service.xacNhanDaThanhToan(CONTRACT, "k1");

        verify(leadService).markWon(eq(lead), eq(ORDER), anyLong());
    }

    @Test
    @DisplayName("lead đã won thì không đặt mốc lần hai")
    void leadDaWonKhongDatLai() {
        Lead lead = new Lead();
        lead.setId(300L);
        lead.setStage("won");
        order.setLead(lead);
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));

        service.xacNhanDaThanhToan(CONTRACT, "k1");

        verify(leadService, never()).markWon(any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("bấm lại nút trên hợp đồng đã hoàn tất KHÔNG cấp gói lần hai")
    void bamLaiKhongCapGoiLanHai() {
        contract.setWorkflowStatus(ContractWorkflow.COMPLETED);
        contract.setStatus("signed");
        donHang("10000000.00", List.of(receipt("confirmed", "10000000.00")));

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.idempotentReplay()).isTrue();
        assertThat(res.daHoanTat()).isTrue();
        verify(grantService, never()).grantAfterPayment(any());
        verify(paymentRepository, never()).save(any());
    }

    @Test
    @DisplayName("hợp đồng đã huỷ thì không xác nhận được")
    void hopDongDaHuy() {
        contract.setWorkflowStatus(ContractWorkflow.VOID);
        contract.setStatus("void");

        assertThatThrownBy(() -> service.xacNhanDaThanhToan(CONTRACT, "k1"))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("INVALID_TRANSITION");
    }

    @Test
    @DisplayName("khoá cấp gói gắn với dòng đơn nên retry cùng khoá không cấp lần hai")
    void khoaCapGoiGanVoiDongDon() {
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));

        service.xacNhanDaThanhToan(CONTRACT, "nut-xac-nhan-abc");

        ArgumentCaptor<GrantRequest> req = ArgumentCaptor.forClass(GrantRequest.class);
        verify(grantService).grantAfterPayment(req.capture());
        assertThat(req.getValue().getIdempotencyKey())
                .isEqualTo("nut-xac-nhan-abc:item:" + ITEM);
        assertThat(req.getValue().getOrderItemId()).isEqualTo(ITEM);
    }

    @Test
    @DisplayName("Family: danh sách trên dòng hợp đồng được chuyển nguyên vẹn sang một gói")
    void familyChuyenDanhSachNguoiSangCapGoi() {
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        Customer payer = order.getCustomer();
        Customer child = new Customer();
        child.setId(901L);
        given(orderItemParticipantRepository.findByTenantIdAndOrderItemIdOrderBySeatNoAsc(TENANT, ITEM))
                .willReturn(List.of(
                        OrderItemParticipant.builder().customer(payer).seatNo(1).build(),
                        OrderItemParticipant.builder().customer(child).seatNo(2)
                                .relationshipLabel("Con").build()));

        service.xacNhanDaThanhToan(CONTRACT, "family-1");

        ArgumentCaptor<GrantRequest> req = ArgumentCaptor.forClass(GrantRequest.class);
        verify(grantService).grantAfterPayment(req.capture());
        assertThat(req.getValue().getParticipants())
                .extracting(GrantRequest.Participant::getCustomerId)
                .containsExactly(900L, 901L);
        assertThat(req.getValue().getParticipants().get(1).getRelationshipLabel()).isEqualTo("Con");
    }

    @Test
    @DisplayName("TC-18: thu đủ mà khách chưa ký → chỉ phát hành, cấp gói chờ; không ký thay, không kích hoạt")
    void thuDuChuaKyThiChiPhatHanh() {
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));
        capGoiTraVe(501L);

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.outcome()).isEqualTo(ContractPaymentConfirmationService.KetCuc.AWAITING_SIGNATURE);
        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.ISSUED);
        assertThat(res.daHoanTat()).isFalse();
        assertThat(contract.getIssuedAt()).isNotNull();
        assertThat(contract.getContentHash()).isNotBlank();
        // Không ghi chữ ký thay khách — ký là bước riêng (trên màn hoặc ký giấy).
        assertThat(contract.getSignedAt()).isNull();
        assertThat(contract.getSignatureMode()).isNull();
        verify(activationService, never()).kichHoatSauThanhToan(any(), any());
    }

    @Test
    @DisplayName("đơn được chuyển sang confirmed trước khi cấp gói")
    void donChuyenSangConfirmed() {
        // MembershipGrantService từ chối cấp từ đơn chưa xác nhận.
        donHang("10000000.00", List.of(receipt("pending", "10000000.00")));

        service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(order.getStatus()).isEqualTo("confirmed");
        assertThat(order.getSoldAt()).isNotNull();
    }
    // ════════════════════════════════════════════════════════════════════
    // Đợt C — 8 trạng thái (QĐ10): Chờ kích hoạt / Đã chấm dứt, cấp gói lúc phát hành, chốt sau ký
    // ════════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("hợp đồng đã chấm dứt thì không xác nhận được")
    void hopDongDaChamDut() {
        contract.setWorkflowStatus(ContractWorkflow.TERMINATED);
        contract.setStatus("terminated");

        assertThatThrownBy(() -> service.xacNhanDaThanhToan(CONTRACT, "k1"))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("INVALID_TRANSITION");
    }

    @Test
    @DisplayName("bấm lại khi Chờ kích hoạt KHÔNG phải replay: gói đã sống thì hợp đồng đóng")
    void bamLaiKhiChoKichHoatThiDong() {
        daKy();
        contract.setWorkflowStatus(ContractWorkflow.AWAITING_ACTIVATION);
        contract.setStatus("signed");
        donHang("10000000.00", List.of(receipt("confirmed", "10000000.00")));
        var goi = goiVuaCap(520L);
        goi.setStatus("active");
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(anyLong(), anyLong()))
                .willReturn(List.of(goi));

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.idempotentReplay()).isFalse();
        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.COMPLETED);
        assertThat(contract.getCompletedAt()).isNotNull();
    }

    @Test
    @DisplayName("thu thiếu trên hợp đồng đã qua ký KHÔNG kéo tiến trình lùi về Chờ thu tiền")
    void thuThieuKhongLuiTienTrinh() {
        contract.setWorkflowStatus(ContractWorkflow.AWAITING_ACTIVATION);
        contract.setStatus("signed");
        Payment thu = receipt("confirmed", "10000000.00");
        Payment hoan = receipt("confirmed", "3000000.00");
        hoan.setId(802L);
        hoan.setDirection("refund");
        donHang("10000000.00", List.of(thu, hoan));

        var res = service.xacNhanDaThanhToan(CONTRACT, "k1");

        assertThat(res.workflowStatus()).isEqualTo(ContractWorkflow.AWAITING_ACTIVATION);
    }

    @Test
    @DisplayName("AC-023: phát hành cấp gói (chưa kích hoạt), khoá cấp gói theo dòng đơn")
    void phatHanhCapGoiKhongKichHoat() {
        order.setStatus("confirmed");
        given(orderItemRepository.findByOrderId(ORDER)).willReturn(List.of(item("10000000.00")));
        capGoiTraVe(530L);

        var ids = service.capGoiKhiPhatHanh(contract, "ph-1");

        assertThat(ids).containsExactly(530L);
        ArgumentCaptor<GrantRequest> req = ArgumentCaptor.forClass(GrantRequest.class);
        verify(grantService).grantAfterPayment(req.capture());
        assertThat(req.getValue().getIdempotencyKey()).isEqualTo("ph-1:item:" + ITEM);
        // MEM-02 đòi hợp đồng Đã ký — kích hoạt chạy ở bước ký, không ở phát hành.
        verify(activationService, never()).kichHoatSauThanhToan(any(), any());
    }

    @Test
    @DisplayName("phát hành bỏ qua dòng không cấp thành gói (phí dịch vụ) thay vì làm hỏng lệnh")
    void phatHanhBoQuaDongKhongCapGoi() {
        order.setStatus("confirmed");
        OrderItem phi = item("500000.00");
        var product = new vn.vfl.crm.entity.product.Product();
        product.setProductType("service_fee");
        var pv = new vn.vfl.crm.entity.product.ProductVersion();
        pv.setProduct(product);
        phi.setProductVersion(pv);
        given(orderItemRepository.findByOrderId(ORDER)).willReturn(List.of(phi));

        assertThat(service.capGoiKhiPhatHanh(contract, "ph-2")).isEmpty();
        verify(grantService, never()).grantAfterPayment(any());
    }

    @Test
    @DisplayName("AC-106: ký xong mà gói hẹn ngày sau ⇒ awaiting_activation, completed_at rỗng")
    void kyXongGoiHenNgayThiChoKichHoat() {
        contract.setWorkflowStatus(ContractWorkflow.SIGNED);
        contract.setStatus("signed");
        given(orderItemRepository.findByOrderId(ORDER)).willReturn(List.of(item("10000000.00")));
        var goi = goiVuaCap(540L);
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(anyLong(), anyLong()))
                .willReturn(List.of(goi));
        given(membershipRepository.findById(540L)).willReturn(Optional.of(goi));
        // Kích hoạt với ngày hẹn tương lai → gói `scheduled` (MembershipActivationService làm thật).
        given(activationService.kichHoatSauThanhToan(any(), any())).willAnswer(i -> {
            goi.setStatus("scheduled");
            return null;
        });

        String sau = service.chotSauKy(contract, (TenantUserPrincipal) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal());

        assertThat(sau).isEqualTo(ContractWorkflow.AWAITING_ACTIVATION);
        assertThat(contract.getWorkflowStatus()).isEqualTo(ContractWorkflow.AWAITING_ACTIVATION);
        assertThat(contract.getCompletedAt()).isNull();
    }

    @Test
    @DisplayName("6.12: ký xong mà gói bắt đầu hôm nay ⇒ completed NGAY trong lệnh ký")
    void kyXongGoiHomNayThiDaKichHoat() {
        contract.setWorkflowStatus(ContractWorkflow.SIGNED);
        contract.setStatus("signed");
        given(orderItemRepository.findByOrderId(ORDER)).willReturn(List.of(item("10000000.00")));
        var goi = goiVuaCap(541L);
        given(membershipRepository.findByTenantIdAndOrderItemIdOrderByInstanceNoAsc(anyLong(), anyLong()))
                .willReturn(List.of(goi));
        given(membershipRepository.findById(541L)).willReturn(Optional.of(goi));
        given(activationService.kichHoatSauThanhToan(any(), any())).willAnswer(i -> {
            goi.setStatus("active");
            return null;
        });

        String sau = service.chotSauKy(contract, (TenantUserPrincipal) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal());

        assertThat(sau).isEqualTo(ContractWorkflow.COMPLETED);
        assertThat(contract.getCompletedAt()).isNotNull();
        assertThat(contract.getCompletedBy()).isEqualTo(USER);
    }

    @Test
    @DisplayName("ký khi chưa cấp gói nào (dữ liệu cũ) ⇒ giữ signed")
    void kyKhiChuaCapGoiThiGiuSigned() {
        contract.setWorkflowStatus(ContractWorkflow.SIGNED);
        contract.setStatus("signed");
        given(orderItemRepository.findByOrderId(ORDER)).willReturn(List.of(item("10000000.00")));

        String sau = service.chotSauKy(contract, (TenantUserPrincipal) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal());

        assertThat(sau).isEqualTo(ContractWorkflow.SIGNED);
        verify(activationService, never()).kichHoatSauThanhToan(any(), any());
    }
}
