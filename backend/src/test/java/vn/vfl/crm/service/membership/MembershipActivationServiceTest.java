package vn.vfl.crm.service.membership;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.ActivateRequest;
import vn.vfl.crm.dto.membership.EligibilityResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Member;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.sales.PaymentAllocation;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.eligibility.ActivationPolicy;
import vn.vfl.crm.service.membership.eligibility.ActivationPolicyProvider;
import vn.vfl.crm.service.membership.eligibility.ConditionCode;
import vn.vfl.crm.service.membership.eligibility.MembershipEligibilityService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * BE-06: activation and the shared eligibility evaluator.
 *
 * <p>Policy P02 is open, so the production default is "refuse". These tests exercise both:
 * the refusal when the tenant has not configured P02, and the full activation path once a
 * tenant has — which is what makes the logic real rather than a stub.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MembershipActivationServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final OffsetDateTime VERSION =
            OffsetDateTime.of(2026, 9, 18, 10, 0, 0, 0, ZoneOffset.ofHours(7));

    @Mock private MembershipRepository membershipRepository;
    @Mock private PaymentAllocationRepository paymentAllocationRepository;
    @Mock private ContractRepository contractRepository;
    @Mock private MemberRepository memberRepository;
    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private MembershipBranchAccessRepository branchAccessRepository;
    @Mock private MembershipFreezeRepository freezeRepository;
    @Mock private MembershipEntitlementRepository entitlementRepository;
    @Mock private UsageLedgerRepository usageLedgerRepository;
    @Mock private ActivationPolicyProvider activationPolicyProvider;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;
    @Mock private vn.vfl.crm.service.sales.contract.ContractCompletionService contractCompletionService;

    private MembershipEligibilityService eligibilityService;
    private MembershipActivationService service;

    @BeforeEach
    void setUp() {
        eligibilityService = new MembershipEligibilityService(
                paymentAllocationRepository, contractRepository, memberRepository,
                participantRepository, branchAccessRepository, freezeRepository,
                entitlementRepository, usageLedgerRepository, activationPolicyProvider,
                permissionEvaluator);
        service = new MembershipActivationService(membershipRepository, eligibilityService,
                activationPolicyProvider, permissionEvaluator, new MembershipDtoMapper(),
                auditService, contractCompletionService);

        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "leader@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("LEADER"), Set.of(),
                Map.of(BRANCH, Set.of("LEADER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        given(permissionEvaluator.hasPermission(any(), eq("MEMBER_MANAGE"), any())).willReturn(true);
        // Đợt C: nút bảo lưu / huỷ gói kiểm mã SRS PACKAGE_CHANGE_REQUEST.
        given(permissionEvaluator.hasPermission(any(), eq("PACKAGE_CHANGE_REQUEST"), any())).willReturn(true);
        given(membershipRepository.save(any(Membership.class))).willAnswer(i -> i.getArgument(0));
        given(memberRepository.findByTenantIdAndCustomerId(anyLong(), anyLong()))
                .willReturn(Optional.of(Member.builder().id(50L).status("active").build()));
        given(activationPolicyProvider.forTenant(TENANT)).willReturn(Optional.empty()); // P02 open
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Membership membership(String status, BigDecimal netAmount, int durationMonths) {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        branch.setTenant(tenant());

        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch)
                .customer(Customer.builder().id(900L).fullName("Khach").build())
                .status("confirmed").build();

        ProductVersion pv = ProductVersion.builder().id(40L).tenant(tenant())
                .durationMonths(durationMonths).durationDays(0).maxParticipants(1)
                .activationPaymentRatio(new BigDecimal("0.500000")).build();

        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order)
                .productVersion(pv).descriptionSnapshot("Goi Gym")
                .quantity(1).grossAmount(new BigDecimal("10000000"))
                .netAmount(netAmount).isGift(false)
                .bonusMonths(0).bonusDays(0).bonusSessions(0).build();

        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-001042").instanceNo(1).status(status)
                .maxParticipantsSnapshot(1)
                .activationPaymentRatioSnapshot(new BigDecimal("0.500000"))
                .updatedAt(VERSION).build();
    }

    private void collected(String amount) {
        Payment payment = Payment.builder().id(1L).direction("receipt").status("confirmed").build();
        given(paymentAllocationRepository.findConfirmedReceiptAllocations(TENANT, 500L))
                .willReturn(List.of(PaymentAllocation.builder().id(1L).payment(payment)
                        .grossAmount(new BigDecimal(amount)).build()));
    }

    private void p02Configured(boolean contractRequired, boolean debtBlocks,
                               ActivationPolicy.StartDateRule rule) {
        given(activationPolicyProvider.forTenant(TENANT)).willReturn(Optional.of(
                new ActivationPolicy(null, contractRequired, debtBlocks, rule)));
    }

    /**
     * Gói đã có quyền lợi — điều kiện {@code BENEFITS_READY}.
     *
     * <p>Mock đếm mặc định trả 0, tức "gói không cho làm gì", nên mọi ca mô tả một gói BÌNH
     * THƯỜNG phải nói ra điều này. Không đặt mặc định 1 trong {@code setUp}: cái mặc định ấy sẽ
     * khiến ca kiểm chính điều kiện này không bao giờ chạy đúng nhánh của nó.
     */
    private void coQuyenLoi(int soLuong) {
        given(entitlementRepository.countByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(soLuong);
    }

    private void ready() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        collected("5000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);
    }

    /**
     * Gói KHÔNG được kích hoạt.
     *
     * <p>Trước đây các ca này viết {@code verify(membershipRepository, never()).save(any())}.
     * Câu hỏi đó nay sai: một lần kích hoạt bị từ chối VẪN ghi — nó ghi
     * {@code activation_block_code} và {@code last_activation_attempt_at} lên gói, để người mở
     * màn Hội viên hôm sau biết vướng gì và đã thử lúc nào.
     *
     * <p>Điều các ca ấy thật sự muốn nói là "gói không sống", nên kiểm đúng thứ đó — và nó còn
     * chặt hơn việc đếm số lần save.
     */
    private void khongKichHoat() {
        Membership m = membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP).orElseThrow();
        assertThat(m.getStatus()).isEqualTo("pending");
        assertThat(m.getActivatedAt()).isNull();
        assertThat(m.getValidFrom()).isNull();
        assertThat(m.getValidUntil()).isNull();
    }

    private static EligibilityResponse.Condition find(EligibilityResponse response, String code) {
        return response.getConditions().stream()
                .filter(c -> c.getCode().equals(code)).findFirst().orElseThrow();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Eligibility is read-only
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("GET eligibility has no side effects")
    void eligibilityIsReadOnly() {
        ready();

        service.checkEligibility(MEMBERSHIP);

        verify(membershipRepository, never()).save(any());
        verify(auditService, never()).log(anyString(), anyLong(), anyString(), any(), any());
        verify(auditService, never()).log(anyString(), anyLong(), anyString(), any(), any(), any());
    }

    @Test
    @DisplayName("unconfigured P02 reports policyBlocked, not a plain 'not met'")
    void unconfiguredPolicyIsDistinguishable() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        collected("5000000");
        // P02 left unconfigured by setUp.

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);

        assertThat(response.isEligible()).isFalse();
        assertThat(find(response, ConditionCode.CONTRACT_SIGNED).getPolicyBlocked()).isTrue();
        assertThat(find(response, ConditionCode.NO_DEBT_BLOCK).getPolicyBlocked()).isTrue();
        assertThat(find(response, ConditionCode.START_DATE).getPolicyBlocked()).isTrue();
        // The ratio is computable from the sold snapshot, so it is NOT policy-blocked.
        assertThat(find(response, ConditionCode.PAYMENT_RATIO).getPolicyBlocked()).isNull();
        assertThat(find(response, ConditionCode.PAYMENT_RATIO).isMet()).isTrue();
    }

    @Test
    @DisplayName("gói 0 quyền lợi KHÔNG được kích hoạt — nếu không, hợp đồng 'hoàn tất' mà khách "
            + "đến cửa thì không vào được")
    void goiKhongQuyenLoiThiKhongKichHoat() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        collected("10000000");
        coQuyenLoi(0);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);

        assertThat(response.isEligible()).isFalse();
        assertThat(find(response, ConditionCode.BENEFITS_READY).isMet()).isFalse();
        /* Lý do phải chỉ được về nguyên nhân gốc — plan_benefits của phiên bản sản phẩm — chứ
           không dừng ở "gói thiếu quyền lợi", thứ nghe như phải sửa trên chính gói. */
        assertThat(find(response, ConditionCode.BENEFITS_READY).getDetail())
                .contains("plan_benefits");

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class)
                .hasMessageContaining(ConditionCode.BENEFITS_READY);
        khongKichHoat();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Vướng mắc được GHI LẠI trên gói, và nút thử lại
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("kích hoạt hỏng thì ghi mã + lý do + thời điểm lên chính gói")
    void ghiVuongMacLenGoi() {
        /* Trước thay đổi này, lý do chỉ đi về trong kết quả lời gọi rồi biến mất cùng toast.
           Người mở màn Hội viên hôm sau thấy "Chờ kích hoạt" mà không biết vướng gì. */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(0);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class);

        assertThat(m.getActivationBlockCode()).isEqualTo(ConditionCode.BENEFITS_READY);
        assertThat(m.getActivationBlockDetail()).contains(ConditionCode.BENEFITS_READY);
        assertThat(m.getLastActivationAttemptAt()).isNotNull();
    }

    @Test
    @DisplayName("P02 chưa cấu hình ghi mã POLICY_NOT_CONFIGURED, không phải một mã điều kiện")
    void ghiVuongMacChinhSach() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        // P02 để nguyên chưa cấu hình.

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class);

        assertThat(m.getActivationBlockCode()).isEqualTo(ConditionCode.POLICY_NOT_CONFIGURED);
    }

    @Test
    @DisplayName("kích hoạt được thì XOÁ vướng mắc cũ — để lại là tố cáo sai một gói đang sống")
    void kichHoatDuocThiXoaVuongMac() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        m.setActivationBlockCode(ConditionCode.BENEFITS_READY);
        m.setActivationBlockDetail("Gói chưa có quyền lợi nào.");
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        service.activate(MEMBERSHIP, null);

        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(m.getActivationBlockCode()).isNull();
        assertThat(m.getActivationBlockDetail()).isNull();
    }

    @Test
    @DisplayName("thử lại cần quyền RIÊNG, không dùng chung với quyền kích hoạt")
    void thuLaiCanQuyenRieng() {
        /* MEMBER_MANAGE cho phép bán và kích hoạt; thử lại là việc làm sau khi ai đó đã sửa
           danh mục hoặc chính sách, nên nó có mã riêng và chưa cấp cho vai trò nào. */
        ready();
        org.mockito.BDDMockito.willThrow(
                        new InsufficientScopeException("MEMBERSHIP_ACTIVATION_RETRY", BRANCH))
                .given(permissionEvaluator)
                .requirePermission(any(), eq("MEMBERSHIP_ACTIVATION_RETRY"), any());

        assertThatThrownBy(() -> service.thuKichHoatLai(MEMBERSHIP))
                .isInstanceOf(InsufficientScopeException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("thử lại sau khi đã sửa nguyên nhân: gói sống, vướng mắc được xoá")
    void thuLaiThanhCong() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        m.setActivationBlockCode(ConditionCode.BENEFITS_READY);
        m.setActivationBlockDetail("Gói chưa có quyền lợi nào.");
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(3);   // quyền lợi đã được khai từ lần thử trước
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        service.thuKichHoatLai(MEMBERSHIP);

        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(m.getActivationBlockCode()).isNull();
    }

    @Test
    @DisplayName("thử lại mà vẫn vướng KHÔNG ném lỗi — nhưng cập nhật lý do và thời điểm")
    void thuLaiVanVuongThiKhongNem() {
        /* "Vẫn chưa được" là câu trả lời hợp lệ cho câu hỏi "thử lại xem sao". Ném lỗi sẽ
           khiến màn không đọc được trạng thái vướng mắc vừa cập nhật. */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(0);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        var res = service.thuKichHoatLai(MEMBERSHIP);

        assertThat(res.getStatus()).isEqualTo("pending");
        assertThat(res.getActivationBlockCode()).isEqualTo(ConditionCode.BENEFITS_READY);
        assertThat(res.getLastActivationAttemptAt()).isNotNull();
    }

    @Test
    @DisplayName("thử lại trên gói đã sống không cộng thêm thời hạn lần nữa")
    void thuLaiTrenGoiDaSong() {
        Membership m = membership("active", new BigDecimal("10000000"), 12);
        var hanCu = OffsetDateTime.now().plusMonths(12);
        m.setValidUntil(hanCu);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));

        service.thuKichHoatLai(MEMBERSHIP);

        assertThat(m.getValidUntil()).isEqualTo(hanCu);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("allowedActions reflects permission and state, with a reason on every denial")
    void allowedActionsCarryReasons() {
        ready();

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);

        assertThat(response.getAllowedActions().get("activate").isAllowed()).isTrue();
        var freeze = response.getAllowedActions().get("freeze");
        assertThat(freeze.isAllowed()).isFalse();
        assertThat(freeze.getReason()).isEqualTo("NOT_ACTIVE");
        var adjust = response.getAllowedActions().get("adjustUsage");
        assertThat(adjust.isAllowed()).isFalse();
        assertThat(adjust.getReason()).isEqualTo("NO_PERMISSION");
        response.getAllowedActions().values()
                .forEach(a -> assertThat(a.isAllowed() || a.getReason() != null).isTrue());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Money masking
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("without finance permission the ratio detail carries no amounts")
    void amountsHiddenWithoutFinanceRead() {
        ready();

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);

        String detail = find(response, ConditionCode.PAYMENT_RATIO).getDetail();
        assertThat(detail).doesNotContain("5000000").doesNotContain("10000000").doesNotContain("%");
        assertThat(detail).isEqualTo("Đã đạt ngưỡng thanh toán để kích hoạt");
    }

    @Test
    @DisplayName("with finance permission the amounts are shown")
    void amountsShownWithFinanceRead() {
        ready();
        given(permissionEvaluator.hasPermission(any(),
                eq(MembershipEligibilityService.PERM_FINANCE_READ), eq(BRANCH))).willReturn(true);

        String detail = find(service.checkEligibility(MEMBERSHIP), ConditionCode.PAYMENT_RATIO).getDetail();

        assertThat(detail).contains("5000000").contains("10000000");
    }

    // ═══════════════════════════════════════════════════════════════════
    // Activation conditions
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("only confirmed receipts count toward the threshold")
    void pendingPaymentsDoNotCount() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);
        // The repository query filters to confirmed receipts, so an unconfirmed one is absent.
        given(paymentAllocationRepository.findConfirmedReceiptAllocations(TENANT, 500L))
                .willReturn(List.of());

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);

        assertThat(find(response, ConditionCode.PAYMENT_RATIO).isMet()).isFalse();
        assertThat(response.isEligible()).isFalse();
    }

    @Test
    @DisplayName("underpaid package is not eligible and activate refuses with NOT_READY")
    void underpaidIsRefused() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        collected("1000000"); // 10%, needs 50%
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("NOT_READY");
        khongKichHoat();
    }

    @Test
    @DisplayName("an unsigned contract blocks activation when policy requires one")
    void unsignedContractBlocks() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        collected("5000000");
        p02Configured(true, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);
        given(contractRepository.existsByTenantIdAndOrderIdAndStatus(TENANT, 300L, "signed"))
                .willReturn(false);

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);

        assertThat(find(response, ConditionCode.CONTRACT_SIGNED).isMet()).isFalse();
        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class);
        khongKichHoat();
    }

    @Test
    @DisplayName("overdue debt blocks activation when policy says so")
    void overdueDebtBlocks() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        collected("5000000");
        p02Configured(false, true, ActivationPolicy.StartDateRule.ACTIVATION_TIME);
        given(paymentAllocationRepository.countOverdueInstallments(eq(TENANT), eq(300L), any()))
                .willReturn(2L);

        assertThat(find(service.checkEligibility(MEMBERSHIP), ConditionCode.NO_DEBT_BLOCK).isMet())
                .isFalse();
    }

    @Test
    @DisplayName("a blocked member profile blocks activation — active package is not the only question")
    void blockedMemberBlocks() {
        ready();
        given(memberRepository.findByTenantIdAndCustomerId(anyLong(), anyLong()))
                .willReturn(Optional.of(Member.builder().id(50L).status("blocked").build()));

        assertThat(find(service.checkEligibility(MEMBERSHIP), ConditionCode.MEMBER_ACTIVE).isMet())
                .isFalse();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Free packages
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a free package cannot be activated directly — it must go through the approved path")
    void freePackageHasNoActivateBypass() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", BigDecimal.ZERO, 12)));
        collected("0");
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);
        assertThat(find(response, ConditionCode.FREE_APPROVAL).isMet()).isFalse();
        assertThat(find(response, ConditionCode.FREE_APPROVAL).getDetail())
                .contains("free_activation");

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class);
        khongKichHoat();
    }

    @Test
    @DisplayName("a gift line is treated as free even when it carries a price")
    void giftLineIsFree() {
        Membership gift = membership("pending", new BigDecimal("10000000"), 12);
        gift.getOrderItem().setIsGift(true);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(gift));
        collected("10000000");
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        assertThat(find(service.checkEligibility(MEMBERSHIP), ConditionCode.FREE_APPROVAL).isMet())
                .isFalse();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Duration, dates, boundaries
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a plan with no duration is refused, not given a zero-length window")
    void nullDurationIsRefused() {
        Membership zero = membership("pending", new BigDecimal("10000000"), 0);
        zero.getOrderItem().getProductVersion().setDurationMonths(null);
        zero.getOrderItem().getProductVersion().setDurationDays(null);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(zero));
        collected("5000000");
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        assertThat(find(service.checkEligibility(MEMBERSHIP), ConditionCode.DURATION_DEFINED).isMet())
                .isFalse();
        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class);
        khongKichHoat();
    }

    @Test
    @DisplayName("activation sets a half-open window and adds bonus months/days")
    void windowIsHalfOpenAndIncludesBonus() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        m.getOrderItem().setBonusMonths(1);
        m.getOrderItem().setBonusDays(5);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("5000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        service.activate(MEMBERSHIP, null);

        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(m.getValidUntil())
                .isEqualTo(m.getValidFrom().plusMonths(12).plusMonths(1).plusDays(5));
        // Half-open: usable AT validFrom, expired AT validUntil.
        assertThat(m.getValidFrom()).isBefore(m.getValidUntil());
    }

    @Test
    @DisplayName("a requested start date is a field error unless policy allows one")
    void requestedStartRejectedUnlessPolicyAllows() {
        ready();

        ActivateRequest req = ActivateRequest.builder()
                .requestedStartAt(OffsetDateTime.now().plusDays(30)).build();

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, req))
                .isInstanceOf(FieldValidationException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("hiệu lực tương lai cho ra `scheduled`, KHÔNG phải `active`")
    void hieuLucTuongLaiThiScheduled() {
        /* Bản cũ đặt thẳng `active` với valid_from ở tương lai, nên mọi chỗ hỏi "gói sống
           chưa" bằng status = 'active' đều trả lời sai: màn báo "Đang hiệu lực" cho một gói
           khách chưa dùng được, và báo cáo đếm gói đang chạy bị thổi lên. */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("5000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.REQUESTED_DATE);

        OffsetDateTime sau = OffsetDateTime.now().plusDays(30);
        service.activate(MEMBERSHIP, ActivateRequest.builder().requestedStartAt(sau).build());

        assertThat(m.getStatus()).isEqualTo("scheduled");
        assertThat(m.getScheduledActivationAt()).isEqualTo(sau);
        // activated_at vẫn ghi: nó là "lúc quyết định xong", không phải "lúc khách dùng được".
        assertThat(m.getActivatedAt()).isNotNull();
    }

    @Test
    @DisplayName("ngày hẹn CHỤP trên dòng đơn đi vào kích hoạt tự động (F-04)")
    void ngayHenTrenDonDiVaoKichHoat() {
        /* Đường tự động sau khi thu tiền không có ai để hỏi ngày, nên nó phải đọc thứ người bán
           đã hẹn lúc ký. Trước V16 nó truyền một ActivateRequest rỗng, nên ô "Ngày bắt đầu hiệu
           lực" trên form không tới được đây và mọi gói đều sống ngay. */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        OffsetDateTime hen = OffsetDateTime.now().plusDays(7);
        m.getOrderItem().setRequestedStartAt(hen);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.REQUESTED_DATE);

        var principal = (TenantUserPrincipal) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        assertThat(service.kichHoatSauThanhToan(principal, m)).isNull();

        assertThat(m.getStatus()).isEqualTo("scheduled");
        assertThat(m.getValidFrom()).isEqualTo(hen);
        assertThat(m.getScheduledActivationAt()).isEqualTo(hen);
    }

    @Test
    @DisplayName("lệnh gửi ngày thì ngày của LỆNH thắng ngày trên dòng đơn")
    void ngayCuaLenhThangNgayTrenDon() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        m.getOrderItem().setRequestedStartAt(OffsetDateTime.now().plusDays(7));
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.REQUESTED_DATE);

        OffsetDateTime cuaLenh = OffsetDateTime.now().plusDays(30);
        service.activate(MEMBERSHIP, ActivateRequest.builder().requestedStartAt(cuaLenh).build());

        assertThat(m.getValidFrom()).isEqualTo(cuaLenh);
    }

    @Test
    @DisplayName("bán hẹn ngày dưới chính sách KHÔNG cho hẹn: vướng mắc, KHÔNG ném — tiền phải giữ")
    void banHenNgayDuoiChinhSachKhongChoHen() {
        /* Đây là một sự lệch giữa lúc bán và lúc kích hoạt. Ném ngoại lệ ở đường tự động sẽ
           cuộn lại cả khoản tiền đã ghi nhận, mà tiền là có thật. */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        m.getOrderItem().setRequestedStartAt(OffsetDateTime.now().plusDays(7));
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        var principal = (TenantUserPrincipal) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        String vuong = service.kichHoatSauThanhToan(principal, m);

        assertThat(vuong).contains("chính sách P02");
        assertThat(m.getStatus()).isEqualTo("pending");
        assertThat(m.getActivationBlockCode()).isEqualTo(ConditionCode.START_DATE);
    }

    @Test
    @DisplayName("hẹn 'từ hôm nay' dưới chính sách tính từ lúc kích hoạt: kích hoạt ngay, KHÔNG vướng")
    void henHomNayDuoiChinhSachKichHoatThiSongNgay() {
        /* Kiểm thử UI 25/09: form gửi 00:00 hôm nay (2026-09-24T17:00Z) và gói đứng ở `pending`
           với vướng mắc START_DATE. Ngày đã qua không mâu thuẫn gì với "tính từ lúc kích hoạt". */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        m.getOrderItem().setRequestedStartAt(OffsetDateTime.now().minusHours(6));
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        var principal = (TenantUserPrincipal) SecurityContextHolder.getContext()
                .getAuthentication().getPrincipal();
        String vuong = service.kichHoatSauThanhToan(principal, m);

        assertThat(vuong).isNull();
        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(m.getActivationBlockCode()).isNull();
        assertThat(m.getValidFrom()).as("tính từ lúc kích hoạt, không lùi về ngày hẹn")
                .isAfter(m.getOrderItem().getRequestedStartAt());
    }

    @Test
    @DisplayName("thử lại thành công thì ĐÓNG hợp đồng (F-06)")
    void thuLaiThanhCongThiDongHopDong() {
        /* Trước đây bước này không có: gói sang `active` nhưng hợp đồng đứng ở `signed` với
           completed_at rỗng, và nút "Hoàn tất hợp đồng" bị khoá — hợp đồng mắc vĩnh viễn. */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        m.setActivationBlockCode(ConditionCode.MEMBER_ACTIVE);
        m.setActivationBlockDetail("Hồ sơ hội viên đang bị khoá.");
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        given(permissionEvaluator.hasPermission(any(), eq("MEMBERSHIP_ACTIVATION_RETRY"), any()))
                .willReturn(true);
        collected("10000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        service.thuKichHoatLai(MEMBERSHIP);

        assertThat(m.getStatus()).isEqualTo("active");
        verify(contractCompletionService)
                .dongNeuMoiGoiDaQuyetDinh(eq(TENANT), eq(m.getOrderItem()), anyLong());
    }

    @Test
    @DisplayName("kích hoạt TAY thành công cũng ĐÓNG hợp đồng — gói sống ⇔ hợp đồng hoàn tất")
    void kichHoatTayThiDongHopDong() {
        /* Kiểm thử UI 25/09 (HD-00027): kích hoạt ở màn Hội viên để lại gói `active` với hợp
           đồng `signed`, vì chỉ đường thử lại biết đóng hợp đồng. */
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        service.activate(MEMBERSHIP, new ActivateRequest());

        assertThat(m.getStatus()).isEqualTo("active");
        verify(contractCompletionService)
                .dongNeuMoiGoiDaQuyetDinh(eq(TENANT), eq(m.getOrderItem()), anyLong());
    }

    @Test
    @DisplayName("bấm kích hoạt lại gói ĐÃ sống thì gỡ hợp đồng đang kẹt ở `signed`")
    void kichHoatLaiGoiDaSongThiGoHopDongKet() {
        Membership m = membership("active", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));

        service.activate(MEMBERSHIP, new ActivateRequest());

        verify(contractCompletionService)
                .dongNeuMoiGoiDaQuyetDinh(eq(TENANT), eq(m.getOrderItem()), anyLong());
    }

    @Test
    @DisplayName("thử lại VẪN vướng thì KHÔNG đụng tới hợp đồng")
    void thuLaiVanVuongThiKhongDongHopDong() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        given(permissionEvaluator.hasPermission(any(), eq("MEMBERSHIP_ACTIVATION_RETRY"), any()))
                .willReturn(true);
        collected("10000000");
        coQuyenLoi(0);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        service.thuKichHoatLai(MEMBERSHIP);

        verify(contractCompletionService, never())
                .dongNeuMoiGoiDaQuyetDinh(any(), any(), any());
    }

    @Test
    @DisplayName("bắt đầu ĐÚNG lúc này thì sống ngay — nửa mở [validFrom, validUntil)")
    void batDauNgayLucNayThiActive() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("5000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        service.activate(MEMBERSHIP, null);

        assertThat(m.getStatus()).isEqualTo("active");
        // ck_memberships_scheduled_at đòi mốc hẹn vắng mặt khi không phải `scheduled`.
        assertThat(m.getScheduledActivationAt()).isNull();
    }

    @Test
    @DisplayName("bấm lại trên gói đã `scheduled` không chạy lại và không cộng thêm thời hạn")
    void bamLaiTrenGoiDaHen() {
        Membership m = membership("scheduled", new BigDecimal("10000000"), 12);
        var hanCu = OffsetDateTime.now().plusMonths(13);
        m.setValidUntil(hanCu);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));

        service.activate(MEMBERSHIP, null);

        assertThat(m.getValidUntil()).isEqualTo(hanCu);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a future start is honoured when policy allows a requested date")
    void futureStartAllowedByPolicy() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("5000000");
        coQuyenLoi(2);
        p02Configured(false, false, ActivationPolicy.StartDateRule.REQUESTED_DATE);

        OffsetDateTime future = OffsetDateTime.now().plusDays(30);
        service.activate(MEMBERSHIP, ActivateRequest.builder().requestedStartAt(future).build());

        assertThat(m.getValidFrom()).isEqualTo(future);
        assertThat(m.getValidUntil()).isEqualTo(future.plusMonths(12));
        // Activated now, but not yet valid — the two are different instants.
        assertThat(m.getActivatedAt()).isBefore(m.getValidFrom());
    }

    // ═══════════════════════════════════════════════════════════════════
    // Sold snapshot vs current policy
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("a price/ratio change after the sale does not move the bar for a sold package")
    void soldSnapshotWinsOverCurrentProduct() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        // Sold at 50%; the product has since been re-priced to demand 90%.
        m.getOrderItem().getProductVersion().setActivationPaymentRatio(new BigDecimal("0.900000"));
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("5000000"); // 50%
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        EligibilityResponse response = service.checkEligibility(MEMBERSHIP);

        assertThat(find(response, ConditionCode.PAYMENT_RATIO).isMet())
                .as("the snapshot taken at grant governs, not the current product version")
                .isTrue();
    }

    @Test
    @DisplayName("S-15: a minimum amount sold with the package replaces the ratio")
    void minAmountSnapshotReplacesRatio() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        // Sold at 50%, but also with a 3,000,000 minimum amount: the amount is the bar.
        m.setActivationMinAmountSnapshot(new BigDecimal("3000000"));
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        p02Configured(false, false, ActivationPolicy.StartDateRule.ACTIVATION_TIME);

        collected("2999999");
        assertThat(find(service.checkEligibility(MEMBERSHIP), ConditionCode.PAYMENT_RATIO).isMet()).isFalse();

        collected("3000000"); // 30%, below the 50% ratio
        assertThat(find(service.checkEligibility(MEMBERSHIP), ConditionCode.PAYMENT_RATIO).isMet()).isTrue();
    }

    // ═══════════════════════════════════════════════════════════════════
    // Version, idempotency, permission
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("repeated activation returns the same result and does NOT extend validity again")
    void repeatedActivationDoesNotExtendAgain() {
        Membership active = membership("active", new BigDecimal("10000000"), 12);
        OffsetDateTime originalFrom = VERSION;
        OffsetDateTime originalUntil = VERSION.plusMonths(12);
        active.setValidFrom(originalFrom);
        active.setValidUntil(originalUntil);
        active.setActivatedAt(originalFrom);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(active));

        service.activate(MEMBERSHIP, null);
        service.activate(MEMBERSHIP, null);

        assertThat(active.getValidUntil()).isEqualTo(originalUntil);
        assertThat(active.getValidFrom()).isEqualTo(originalFrom);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("a stale expectedVersion is 409 and nothing is activated")
    void staleVersionIsRejected() {
        ready();

        ActivateRequest req = ActivateRequest.builder()
                .expectedVersion(VERSION.minusHours(1)).build();

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, req))
                .isInstanceOf(StaleVersionException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("activation is refused without permission at the selling branch")
    void deniedWithoutPermission() {
        ready();
        given(permissionEvaluator.hasPermission(any(), eq("MEMBER_MANAGE"), any())).willReturn(false);
        org.mockito.BDDMockito.willThrow(new InsufficientScopeException("MEMBER_MANAGE", BRANCH))
                .given(permissionEvaluator).requirePermission(any(), eq("MEMBER_MANAGE"), any());

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(InsufficientScopeException.class);
        verify(membershipRepository, never()).save(any());
    }

    @Test
    @DisplayName("activate rechecks eligibility inside the transaction, not trusting an earlier GET")
    void activateRechecksEligibility() {
        ready();

        service.activate(MEMBERSHIP, null);

        // The evaluator's inputs are read again during the command, so a change between the
        // read-only GET and the write is caught.
        verify(paymentAllocationRepository, atLeastOnce())
                .findConfirmedReceiptAllocations(TENANT, 500L);
        verify(membershipRepository).save(any(Membership.class));
    }

    @Test
    @DisplayName("a package from another tenant is not found")
    void otherTenantIsNotFound() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("with P02 unconfigured, activate refuses with POLICY_NOT_CONFIGURED")
    void unconfiguredPolicyRefusesActivation() {
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP))
                .willReturn(Optional.of(membership("pending", new BigDecimal("10000000"), 12)));
        collected("10000000");
        // P02 left unconfigured.

        assertThatThrownBy(() -> service.activate(MEMBERSHIP, null))
                .isInstanceOf(PolicyViolationException.class)
                .extracting(e -> ((PolicyViolationException) e).getCode())
                .isEqualTo("POLICY_NOT_CONFIGURED");
        khongKichHoat();
    }

    // ── Bug log row 16/17: contract start date rule ─────────────────────

    private TenantUserPrincipal principal() {
        return (TenantUserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    /** Rule on (30 days) and the contract signed {@code daysAgo} days ago. */
    private void ruleOn(ActivationPolicy.StartDateRule rule, OffsetDateTime signedAt) {
        given(activationPolicyProvider.forTenant(TENANT)).willReturn(Optional.of(
                new ActivationPolicy(null, false, false, rule, 30)));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "contractRepository", contractRepository);
        given(contractRepository.findByTenantIdAndOrderId(TENANT, 300L)).willReturn(List.of(
                vn.vfl.crm.entity.sales.Contract.builder().id(70L).signedAt(signedAt).build()));
    }

    private Membership paid() {
        Membership m = membership("pending", new BigDecimal("10000000"), 12);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        collected("10000000");
        coQuyenLoi(2);
        return m;
    }

    @Test
    @DisplayName("no start date: the package starts 30 days after signing, even under ACTIVATION_TIME")
    void emptyStartDateStartsThirtyDaysAfterSigning() {
        Membership m = paid();
        OffsetDateTime signed = OffsetDateTime.now().minusDays(10);
        ruleOn(ActivationPolicy.StartDateRule.ACTIVATION_TIME, signed);

        assertThat(service.kichHoatSauThanhToan(principal(), m)).isNull();

        assertThat(m.getStatus()).isEqualTo("scheduled");
        assertThat(m.getValidFrom()).isEqualTo(signed.plusDays(30));
        assertThat(m.getScheduledActivationAt()).isEqualTo(signed.plusDays(30));
    }

    @Test
    @DisplayName("no start date and signed more than 30 days ago: active at once")
    void emptyStartDateSignedLongAgoIsActive() {
        Membership m = paid();
        ruleOn(ActivationPolicy.StartDateRule.REQUESTED_DATE, OffsetDateTime.now().minusDays(40));

        assertThat(service.kichHoatSauThanhToan(principal(), m)).isNull();

        assertThat(m.getStatus()).isEqualTo("active");
    }

    @Test
    @DisplayName("start date within 30 days of signing: scheduled on that date, no approval")
    void startDateWithinLimitIsScheduled() {
        Membership m = paid();
        OffsetDateTime signed = OffsetDateTime.now().minusDays(1);
        OffsetDateTime start = signed.plusDays(20);
        m.getOrderItem().setRequestedStartAt(start);
        ruleOn(ActivationPolicy.StartDateRule.ACTIVATION_TIME, signed);

        assertThat(service.kichHoatSauThanhToan(principal(), m)).isNull();

        assertThat(m.getStatus()).isEqualTo("scheduled");
        assertThat(m.getValidFrom()).isEqualTo(start);
        assertThat(m.getOrderItem().getStartApprovalStatus()).isNull();
    }

    @Test
    @DisplayName("start date beyond 30 days: waits in pending for a director, line marked pending")
    void farStartDateWaitsForDirector() {
        Membership m = paid();
        OffsetDateTime signed = OffsetDateTime.now().minusDays(1);
        m.getOrderItem().setRequestedStartAt(signed.plusDays(45));
        ruleOn(ActivationPolicy.StartDateRule.REQUESTED_DATE, signed);

        String why = service.kichHoatSauThanhToan(principal(), m);

        assertThat(why).contains("chờ Giám đốc duyệt");
        assertThat(m.getStatus()).isEqualTo("pending");
        assertThat(m.getActivationBlockCode()).isEqualTo("START_DATE_APPROVAL");
        assertThat(m.getOrderItem().getStartApprovalStatus()).isEqualTo(StartApproval.PENDING);
    }

    @Test
    @DisplayName("approved far start date: scheduled on that date")
    void approvedFarStartDateIsScheduled() {
        Membership m = paid();
        OffsetDateTime signed = OffsetDateTime.now().minusDays(1);
        OffsetDateTime start = signed.plusDays(45);
        m.getOrderItem().setRequestedStartAt(start);
        m.getOrderItem().setStartApprovalStatus(StartApproval.APPROVED);
        ruleOn(ActivationPolicy.StartDateRule.REQUESTED_DATE, signed);

        assertThat(service.retryAfterStartDecision(principal(), m)).isNull();

        assertThat(m.getStatus()).isEqualTo("scheduled");
        assertThat(m.getValidFrom()).isEqualTo(start);
    }

    @Test
    @DisplayName("renewal with no date: chained on the live package's end, not 30 days after signing")
    void renewalWithoutDateChainsOnSource() {
        Membership m = paid();
        OffsetDateTime sourceEnd = OffsetDateTime.now().plusDays(60);
        m.setPreviousMembership(Membership.builder().id(1L).status("active").validUntil(sourceEnd).build());
        ruleOn(ActivationPolicy.StartDateRule.REQUESTED_DATE, OffsetDateTime.now().minusDays(1));

        assertThat(service.kichHoatSauThanhToan(principal(), m)).isNull();

        assertThat(m.getStatus()).isEqualTo("scheduled");
        assertThat(m.getValidFrom()).isEqualTo(sourceEnd);
    }

    @Test
    @DisplayName("renewal moved more than 30 days past the source end needs a director")
    void renewalMovedFarNeedsDirector() {
        Membership m = paid();
        OffsetDateTime sourceEnd = OffsetDateTime.now().plusDays(60);
        m.setPreviousMembership(Membership.builder().id(1L).status("active").validUntil(sourceEnd).build());
        m.getOrderItem().setRequestedStartAt(sourceEnd.plusDays(31));
        ruleOn(ActivationPolicy.StartDateRule.REQUESTED_DATE, OffsetDateTime.now().minusDays(1));

        assertThat(service.kichHoatSauThanhToan(principal(), m)).contains("ngày gói trước hết hạn");
        assertThat(m.getActivationBlockCode()).isEqualTo("START_DATE_APPROVAL");
    }

    @Test
    @DisplayName("early activation: a scheduled package starts now and its expiry is recomputed")
    void earlyActivationStartsNow() {
        Membership m = membership("scheduled", new BigDecimal("10000000"), 1);
        OffsetDateTime later = OffsetDateTime.now().plusDays(20);
        m.setValidFrom(later);
        m.setScheduledActivationAt(later);
        m.setValidUntil(later.plusMonths(1));
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));
        given(permissionEvaluator.hasPermission(any(), eq("MEMBERSHIP_EARLY_ACTIVATE"), any())).willReturn(true);

        OffsetDateTime before = OffsetDateTime.now();
        service.activateEarly(MEMBERSHIP);

        assertThat(m.getStatus()).isEqualTo("active");
        assertThat(m.getScheduledActivationAt()).isNull();
        assertThat(m.getValidFrom()).isAfterOrEqualTo(before);
        assertThat(m.getValidUntil()).isBefore(later.plusMonths(1));
    }

    @Test
    @DisplayName("early activation refuses an active package and a caller without the permission")
    void earlyActivationRefusals() {
        Membership m = membership("active", new BigDecimal("10000000"), 1);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(m));

        assertThatThrownBy(() -> service.activateEarly(MEMBERSHIP))
                .isInstanceOf(vn.vfl.crm.exception.ProblemException.class)
                .extracting(e -> ((vn.vfl.crm.exception.ProblemException) e).getStatus())
                .isEqualTo(403);

        given(permissionEvaluator.hasPermission(any(), eq("MEMBERSHIP_EARLY_ACTIVATE"), any())).willReturn(true);
        assertThatThrownBy(() -> service.activateEarly(MEMBERSHIP))
                .isInstanceOf(vn.vfl.crm.exception.ProblemException.class)
                .extracting(e -> ((vn.vfl.crm.exception.ProblemException) e).getStatus())
                .isEqualTo(409);
    }
}
