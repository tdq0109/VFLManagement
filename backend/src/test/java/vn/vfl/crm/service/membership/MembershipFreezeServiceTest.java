package vn.vfl.crm.service.membership;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.membership.FreezeDecisionRequest;
import vn.vfl.crm.dto.membership.FreezeRequest;
import vn.vfl.crm.dto.membership.MembershipFreezeResponse;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.*;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.membership.freeze.BaoLuuSql;
import vn.vfl.crm.service.membership.freeze.FreezePolicyProvider;
import vn.vfl.crm.service.membership.freeze.LuatBaoLuu;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * Bảo lưu / mở lại theo SRS v2.1 (đợt C, việc 19 — MEM-05, MEM-06, PTP-10).
 *
 * <p>Luật trung tâm: lập và duyệt KHÔNG cộng ngày; gói chỉ khoá khi tới ngày bắt đầu; mở lại cộng
 * đúng số ngày THỰC đã khoá, đúng một lần.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MembershipFreezeServiceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long FREEZE = 5001L;

    /** 00:00 hôm nay giờ CLB — mốc mọi khoảng khoá trong bộ thử này. */
    private static final OffsetDateTime HOM_NAY = LocalDate.now(LuatBaoLuu.GIO_CLB)
            .atStartOfDay(LuatBaoLuu.GIO_CLB).toOffsetDateTime();
    private static final OffsetDateTime VALID_UNTIL = HOM_NAY.plusDays(90);

    @Mock private MembershipFreezeRepository freezeRepository;
    @Mock private MembershipRepository membershipRepository;
    @Mock private MembershipChangeRepository membershipChangeRepository;
    @Mock private UserRepository userRepository;
    @Mock private FreezePolicyProvider freezePolicyProvider;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private AuditService auditService;
    @Mock private BaoLuuSql sql;
    @Mock private vn.vfl.crm.service.sales.PhiYeuCauService phi;

    private MembershipFreezeService service;
    private Membership membership;

    @BeforeEach
    void setUp() {
        service = new MembershipFreezeService(freezeRepository, membershipRepository,
                membershipChangeRepository, userRepository, freezePolicyProvider,
                permissionEvaluator, auditService, new MembershipDtoMapper(), sql, phi);
        // Không có sản phẩm phí tạm khoá: xem như đã thu đủ.
        org.mockito.Mockito.when(phi.daThuDuBaoLuu(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(true);

        TenantUserPrincipal principal = new TenantUserPrincipal(
                99L, "manager@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("MANAGER"), Set.of(), Map.of(BRANCH, Set.of("MANAGER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

        membership = membership("active");
        given(permissionEvaluator.hasPermission(any(), anyString(), any())).willReturn(true);
        given(membershipRepository.findByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(membership));
        given(membershipRepository.lockByTenantIdAndId(TENANT, MEMBERSHIP)).willReturn(Optional.of(membership));
        given(userRepository.getReferenceById(anyLong()))
                .willReturn(User.builder().id(99L).login("manager@vfl.vn").build());
        given(freezeRepository.findByTenantIdAndMembershipId(anyLong(), anyLong())).willReturn(List.of());
        given(freezeRepository.findByTenantIdAndMembershipIdAndIdempotencyReason(
                anyLong(), anyLong(), anyString())).willReturn(Optional.empty());
        given(freezeRepository.save(any(MembershipFreeze.class))).willAnswer(i -> {
            MembershipFreeze f = i.getArgument(0);
            if (f.getId() == null) {
                f.setId(FREEZE);
            }
            return f;
        });
        given(membershipRepository.save(any(Membership.class))).willAnswer(i -> i.getArgument(0));
        given(membershipChangeRepository.save(any(MembershipChange.class))).willAnswer(i -> i.getArgument(0));
        given(membershipChangeRepository.existsByTenantIdAndFreezeId(anyLong(), anyLong())).willReturn(false);
        given(freezePolicyProvider.forTenant(TENANT)).willReturn(Optional.empty()); // SRS mặc định
        given(sql.coNoQuaHan(anyLong(), anyLong(), any())).willReturn(false);
        given(sql.demLichTrongKhoang(anyLong(), anyLong(), any(), any())).willReturn(0L);
        given(sql.goiPtCungNguoi(anyLong(), anyLong())).willReturn(List.of());
        given(sql.baoLuuTheo(anyLong(), anyLong())).willReturn(List.of());
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    // ── fixtures ────────────────────────────────────────────────────────

    private static Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private static Membership membership(String status) {
        Branch branch = new Branch();
        branch.setId(BRANCH);
        Order order = Order.builder().id(300L).tenant(tenant()).branch(branch).status("confirmed").build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).order(order).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .membershipNo("MEM-001042").status(status)
                .validFrom(HOM_NAY.minusDays(30)).validUntil(VALID_UNTIL)
                .maxFreezeCountSnapshot(2).maxFreezeDaysSnapshot(60)
                .build();
    }

    private MembershipFreeze freeze(String status, OffsetDateTime tu, OffsetDateTime den) {
        return MembershipFreeze.builder().id(FREEZE).tenant(tenant()).membership(membership)
                .startsAt(tu).endsAt(den).status(status)
                .requestedBy(User.builder().id(50L).build())
                .approvedBy("approved".equals(status) ? User.builder().id(99L).build() : null)
                .reason("Chan thuong").updatedAt(HOM_NAY).build();
    }

    private static FreezeRequest request(int tuNgay, int denNgay) {
        return FreezeRequest.builder().freezeFrom(HOM_NAY.plusDays(tuNgay)).freezeTo(HOM_NAY.plusDays(denNgay))
                .reason("Chan thuong, nghi tap").build();
    }

    private static void expectCode(Throwable e, String code) {
        assertThat(e).isInstanceOf(ProblemException.class);
        assertThat(((ProblemException) e).getCode()).isEqualTo(code);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Lập yêu cầu
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("lập yêu cầu: dòng 'requested', gói không đổi, không cộng ngày")
    void submitHasNoSideEffects() {
        MembershipFreezeResponse r = service.requestFreeze(MEMBERSHIP, request(0, 14));

        assertThat(r.getStatus()).isEqualTo("requested");
        assertThat(r.getSoNgay()).isEqualTo(14L);
        assertThat(membership.getStatus()).isEqualTo("active");
        assertThat(membership.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipRepository, never()).save(any());
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("RV-T14: dưới 7 ngày hoặc trên 30 ngày một lần → FREEZE_NOT_ALLOWED")
    void perFreezeLengthEnforced() {
        expectCode(catchThrowableOf(() -> service.requestFreeze(MEMBERSHIP, request(0, 5))), "FREEZE_NOT_ALLOWED");
        expectCode(catchThrowableOf(() -> service.requestFreeze(MEMBERSHIP, request(0, 31))), "FREEZE_NOT_ALLOWED");
        verify(freezeRepository, never()).save(any());
    }

    @Test
    @DisplayName("không khoá lùi ngày")
    void backdatedRefused() {
        expectCode(catchThrowableOf(() -> service.requestFreeze(MEMBERSHIP, request(-1, 13))), "FREEZE_NOT_ALLOWED");
    }

    @Test
    @DisplayName("chỉ gói Đang hiệu lực")
    void onlyActive() {
        membership.setStatus("frozen");
        assertThatThrownBy(() -> service.requestFreeze(MEMBERSHIP, request(0, 14)))
                .isInstanceOf(ProblemException.class);
    }

    @Test
    @DisplayName("AC-042: nợ quá hạn → PAYMENT_OVERDUE")
    void overdueRefused() {
        given(sql.coNoQuaHan(eq(TENANT), eq(300L), any())).willReturn(true);
        expectCode(catchThrowableOf(() -> service.requestFreeze(MEMBERSHIP, request(0, 14))), "PAYMENT_OVERDUE");
    }

    @Test
    @DisplayName("RV-T15: lần thứ 3 → FREEZE_LIMIT_EXCEEDED (lần mở sớm vẫn tính một lần)")
    void thirdFreezeRefused() {
        MembershipFreeze a = freeze("approved", HOM_NAY.minusDays(40), HOM_NAY.minusDays(35));
        a.setId(1L);
        MembershipFreeze b = freeze("requested", HOM_NAY.plusDays(40), HOM_NAY.plusDays(47));
        b.setId(2L);
        given(freezeRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP)).willReturn(List.of(a, b));

        expectCode(catchThrowableOf(() -> service.requestFreeze(MEMBERSHIP, request(0, 7))), "FREEZE_LIMIT_EXCEEDED");
    }

    @Test
    @DisplayName("RV-T15: tổng số ngày vượt 60 → FREEZE_LIMIT_EXCEEDED")
    void totalDaysEnforced() {
        MembershipFreeze a = freeze("approved", HOM_NAY.minusDays(70), HOM_NAY.minusDays(40)); // 30 ngày
        a.setId(1L);
        given(freezeRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP)).willReturn(List.of(a));
        membership.setMaxFreezeCountSnapshot(5);
        membership.setMaxFreezeDaysSnapshot(40);

        expectCode(catchThrowableOf(() -> service.requestFreeze(MEMBERSHIP, request(0, 14))), "FREEZE_LIMIT_EXCEEDED");
    }

    // ═══════════════════════════════════════════════════════════════════
    // Duyệt
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("AC-041: còn lịch trong khoảng khoá → FUTURE_BOOKINGS_EXIST, gói chưa khoá")
    void approveBlockedByBookings() {
        MembershipFreeze f = freeze("requested", HOM_NAY, HOM_NAY.plusDays(14));
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        given(sql.demLichTrongKhoang(eq(TENANT), eq(MEMBERSHIP), any(), any())).willReturn(6L);

        expectCode(catchThrowableOf(() -> service.approve(FREEZE, new FreezeDecisionRequest())), "FUTURE_BOOKINGS_EXIST");
        assertThat(f.getStatus()).isEqualTo("requested");
        assertThat(membership.getStatus()).isEqualTo("active");
    }

    @Test
    @DisplayName("duyệt bảo lưu bắt đầu hôm nay: gói khoá ngay, KHÔNG cộng ngày lúc duyệt")
    void approveTodayFreezesWithoutExtending() {
        MembershipFreeze f = freeze("requested", HOM_NAY, HOM_NAY.plusDays(14));
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));

        service.approve(FREEZE, new FreezeDecisionRequest());

        assertThat(f.getStatus()).isEqualTo("approved");
        assertThat(membership.getStatus()).isEqualTo("frozen");
        assertThat(membership.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("duyệt bảo lưu bắt đầu tương lai: gói chưa khoá (job khoá khi tới ngày)")
    void approveFutureDoesNotFreezeNow() {
        MembershipFreeze f = freeze("requested", HOM_NAY.plusDays(3), HOM_NAY.plusDays(13));
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));

        MembershipFreezeResponse r = service.approve(FREEZE, new FreezeDecisionRequest());

        assertThat(membership.getStatus()).isEqualTo("active");
        assertThat(r.getTrangThaiBaoLuu()).isEqualTo("cho-bat-dau");
    }

    @Test
    @DisplayName("từ chối bắt buộc lý do")
    void rejectionRequiresReason() {
        MembershipFreeze f = freeze("requested", HOM_NAY, HOM_NAY.plusDays(14));
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));

        assertThatThrownBy(() -> service.reject(FREEZE, new FreezeDecisionRequest()))
                .isInstanceOf(FieldValidationException.class);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Mở lại
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("AC-044: mở sớm cộng đúng số ngày THỰC khoá, ghi freeze_extension một lần")
    void earlyResumeAddsActualDays() {
        membership.setStatus("frozen");
        MembershipFreeze f = freeze("approved", HOM_NAY.minusDays(5), HOM_NAY.plusDays(25));
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));

        service.resume(FREEZE, new FreezeDecisionRequest());

        assertThat(membership.getStatus()).isEqualTo("active");
        assertThat(membership.getValidUntil()).isEqualTo(VALID_UNTIL.plusDays(5));
        assertThat(f.getEndsAt()).isBefore(HOM_NAY.plusDays(1));
        ArgumentCaptor<MembershipChange> c = ArgumentCaptor.forClass(MembershipChange.class);
        verify(membershipChangeRepository).save(c.capture());
        assertThat(c.getValue().getChangeType()).isEqualTo("freeze_extension");
        assertThat(c.getValue().getBonusDays()).isEqualTo(5);
        assertThat(c.getValue().getFreeze()).isSameAs(f);
    }

    @Test
    @DisplayName("mở lại gói đã Đang hiệu lực → RESUME_NOT_ALLOWED, không cộng lần hai")
    void secondResumeRefused() {
        MembershipFreeze f = freeze("approved", HOM_NAY.minusDays(5), HOM_NAY);
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));
        given(membershipChangeRepository.existsByTenantIdAndFreezeId(TENANT, FREEZE)).willReturn(true);

        expectCode(catchThrowableOf(() -> service.resume(FREEZE, new FreezeDecisionRequest())), "RESUME_NOT_ALLOWED");
        assertThat(membership.getValidUntil()).isEqualTo(VALID_UNTIL);
        verify(membershipChangeRepository, never()).save(any());
    }

    @Test
    @DisplayName("bảo lưu đã bắt đầu khoá không huỷ được (dùng mở lại)")
    void startedFreezeNotCancellable() {
        membership.setStatus("frozen");
        MembershipFreeze f = freeze("approved", HOM_NAY.minusDays(2), HOM_NAY.plusDays(12));
        given(freezeRepository.findByTenantIdAndId(TENANT, FREEZE)).willReturn(Optional.of(f));

        assertThatThrownBy(() -> service.cancel(FREEZE, new FreezeDecisionRequest()))
                .isInstanceOf(StateConflictException.class);
    }

    @Test
    @DisplayName("AC-044 thuần: khoá 05/11, mở 20/11 ⇒ 15 ngày")
    void dayCountMatchesAc044() {
        OffsetDateTime tu = OffsetDateTime.of(2026, 11, 5, 0, 0, 0, 0, ZoneOffset.ofHours(7));
        OffsetDateTime mo = OffsetDateTime.of(2026, 11, 20, 9, 30, 0, 0, ZoneOffset.ofHours(7));
        assertThat(LuatBaoLuu.soNgay(tu, mo)).isEqualTo(15L);
        // Khoá "05/11–04/12" lưu [05/11, 05/12) = 30 ngày.
        assertThat(LuatBaoLuu.soNgay(tu, OffsetDateTime.of(2026, 12, 5, 0, 0, 0, 0, ZoneOffset.ofHours(7))))
                .isEqualTo(30L);
    }

    private static Throwable catchThrowableOf(org.assertj.core.api.ThrowableAssert.ThrowingCallable c) {
        return org.assertj.core.api.Assertions.catchThrowable(c);
    }
}
