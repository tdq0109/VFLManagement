package vn.vfl.crm.service.membership.apply;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * BE-10C: the validation and preview half of upgrade and cancellation.
 *
 * <p>Applying is blocked on P05, so what these tests pin is that the blocker is reported
 * honestly and that nothing is written.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChangeImpactPreviewServiceTest {

    private static final Long TENANT = 1L;
    private static final Long MEMBERSHIP = 1001L;
    private static final Long TARGET_VERSION = 41L;

    @Mock private ProductVersionRepository productVersionRepository;
    @Mock private MembershipEntitlementRepository entitlementRepository;
    @Mock private UsageLedgerRepository usageLedgerRepository;
    @Mock private BookingRepository bookingRepository;
    @Mock private MembershipParticipantRepository participantRepository;
    @Mock private AccessTokenRepository accessTokenRepository;

    private ChangeImpactPreviewService service;

    @BeforeEach
    void setUp() {
        service = new ChangeImpactPreviewService(productVersionRepository, entitlementRepository,
                usageLedgerRepository, bookingRepository, participantRepository,
                accessTokenRepository, new ObjectMapper());

        given(entitlementRepository.findByTenantIdAndMembershipId(anyLong(), anyLong()))
                .willReturn(List.of());
        given(participantRepository.findByTenantIdAndMembershipId(anyLong(), anyLong()))
                .willReturn(List.of());
        given(bookingRepository.countFutureForParticipant(anyLong(), anyLong(), any())).willReturn(0L);
    }

    private Tenant tenant() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        return t;
    }

    private Membership membership(String status, int durationMonths, int maxParticipants) {
        ProductVersion pv = ProductVersion.builder().id(40L).tenant(tenant())
                .durationMonths(durationMonths).durationDays(0)
                .maxParticipants(maxParticipants).build();
        OrderItem item = OrderItem.builder().id(500L).tenant(tenant()).productVersion(pv).build();
        return Membership.builder().id(MEMBERSHIP).tenant(tenant()).orderItem(item)
                .status(status).build();
    }

    private MembershipChangeRequest request(String type, String proposal) {
        return MembershipChangeRequest.builder().id(300L).tenant(tenant())
                .membership(membership("active", 12, 1))
                .requestType(type).status("approved").proposal(proposal)
                .reason("Ly do").idempotencyKey("k:300").build();
    }

    private void entitlementWith(int consumed, int reserved) {
        MembershipEntitlement e = MembershipEntitlement.builder().id(3001L).tenant(tenant())
                .isUnlimited(false).unitsPerUse(1).build();
        given(entitlementRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(e));
        given(usageLedgerRepository.consumedForEntitlement(TENANT, 3001L)).willReturn(consumed);
        given(bookingRepository.reservedUnitsForEntitlement(TENANT, 3001L)).willReturn(reserved);
    }

    // ═══════════════════════════════════════════════════════════════════
    // Upgrade
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("upgrade is never applicable today, and says P05 is why")
    void upgradeBlockedOnP05() {
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(tenant())
                        .durationMonths(24).maxParticipants(1).build()));

        var impact = service.preview(TENANT,
                request("upgrade", "{\"targetProductVersionId\":\"41\"}"));

        assertThat(impact.applicable()).isFalse();
        assertThat(impact.blockers()).anyMatch(b -> b.contains("P05_REQUIRED"));
        assertThat(impact.blockedOnlyByPolicy())
                .as("with clean data the only thing missing is the decision")
                .isTrue();
    }

    @Test
    @DisplayName("upgrade preview describes the duration change without pricing it")
    void upgradeDescribesEffects() {
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(tenant())
                        .durationMonths(24).maxParticipants(1).build()));

        var impact = service.preview(TENANT,
                request("upgrade", "{\"targetProductVersionId\":\"41\"}"));

        assertThat(impact.effects()).anyMatch(e -> e.contains("12 tháng -> 24 tháng"));
        // No number is invented for the money.
        assertThat(impact.effects()).noneMatch(e -> e.matches(".*\\d{4,}.*đ.*"));
    }

    @Test
    @DisplayName("a target version from another tenant is a blocker, not a silent skip")
    void upgradeTargetFromAnotherTenant() {
        Tenant other = new Tenant();
        other.setId(2L);
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(other).build()));

        var impact = service.preview(TENANT,
                request("upgrade", "{\"targetProductVersionId\":\"41\"}"));

        assertThat(impact.blockers()).anyMatch(b -> b.startsWith("UPGRADE_TARGET_NOT_FOUND"));
        assertThat(impact.blockedOnlyByPolicy()).isFalse();
    }

    @Test
    @DisplayName("already-consumed rights are reported as needing a conversion rule")
    void consumedRightsAreABlocker() {
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(tenant())
                        .durationMonths(24).maxParticipants(1).build()));
        entitlementWith(5, 0);

        var impact = service.preview(TENANT,
                request("upgrade", "{\"targetProductVersionId\":\"41\"}"));

        assertThat(impact.usage().consumedUnits()).isEqualTo(5);
        assertThat(impact.blockers()).anyMatch(b -> b.contains("đã sử dụng 5 lượt"));
    }

    @Test
    @DisplayName("a target with fewer seats than the package currently has is a blocker")
    void fewerSeatsIsABlocker() {
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(tenant())
                        .durationMonths(12).maxParticipants(1).build()));
        MembershipChangeRequest req = request("upgrade", "{\"targetProductVersionId\":\"41\"}");
        req.getMembership().getOrderItem().getProductVersion().setMaxParticipants(4);

        var impact = service.preview(TENANT, req);

        assertThat(impact.blockers()).anyMatch(b -> b.startsWith("UPGRADE_FEWER_SEATS"));
    }

    @Test
    @DisplayName("an upgrade with no named target is a blocker")
    void upgradeNeedsATarget() {
        var impact = service.preview(TENANT, request("upgrade", "{}"));

        assertThat(impact.blockers()).anyMatch(b -> b.startsWith("UPGRADE_NO_TARGET"));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Cancellation
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("cancellation says plainly that stopping the service is not a refund")
    void cancellationSeparatesRightsFromMoney() {
        var impact = service.preview(TENANT, request("cancellation", "{}"));

        assertThat(impact.applicable()).isFalse();
        assertThat(impact.effects()).anyMatch(e -> e.contains("KHÔNG tự động hoàn toàn bộ tiền"));
        assertThat(impact.blockers()).anyMatch(b ->
                b.contains("giảm nghĩa vụ") && b.contains("hoàn khoản đã thu"));
    }

    @Test
    @DisplayName("cancellation reports token revocation and multi-participant impact")
    void cancellationReportsScope() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(
                        MembershipParticipant.builder().id(1L).customer(
                                Customer.builder().id(900L).build()).build(),
                        MembershipParticipant.builder().id(2L).customer(
                                Customer.builder().id(901L).build()).build()));

        var impact = service.preview(TENANT, request("cancellation", "{}"));

        assertThat(impact.effects()).anyMatch(e -> e.contains("thu hồi"));
        assertThat(impact.effects()).anyMatch(e -> e.contains("2 người dùng"));
    }

    @Test
    @DisplayName("future bookings block a cancellation preview from looking clean")
    void futureBookingsBlockCancellation() {
        given(participantRepository.findByTenantIdAndMembershipId(TENANT, MEMBERSHIP))
                .willReturn(List.of(MembershipParticipant.builder().id(1L).build()));
        given(bookingRepository.countFutureForParticipant(eqTenant(), anyLong(), any()))
                .willReturn(3L);

        var impact = service.preview(TENANT, request("cancellation", "{}"));

        assertThat(impact.blockers()).anyMatch(b -> b.startsWith("HAS_FUTURE_BOOKINGS"));
        assertThat(impact.blockedOnlyByPolicy()).isFalse();
    }

    private static Long eqTenant() {
        return org.mockito.ArgumentMatchers.eq(TENANT);
    }

    @Test
    @DisplayName("an already-cancelled package is reported as such")
    void alreadyCancelled() {
        MembershipChangeRequest req = request("cancellation", "{}");
        req.getMembership().setStatus("cancelled");

        var impact = service.preview(TENANT, req);

        assertThat(impact.blockers()).anyMatch(b -> b.startsWith("ALREADY_CANCELLED"));
    }

    // ═══════════════════════════════════════════════════════════════════
    // Read-only
    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("previewing writes nothing")
    void previewIsReadOnly() {
        given(productVersionRepository.findById(TARGET_VERSION)).willReturn(Optional.of(
                ProductVersion.builder().id(TARGET_VERSION).tenant(tenant())
                        .durationMonths(24).maxParticipants(1).build()));

        service.preview(TENANT, request("upgrade", "{\"targetProductVersionId\":\"41\"}"));
        service.preview(TENANT, request("cancellation", "{}"));

        verify(entitlementRepository, never()).save(any());
        verify(usageLedgerRepository, never()).save(any());
        verify(participantRepository, never()).save(any());
        verify(accessTokenRepository, never()).save(any());
        verify(bookingRepository, never()).save(any());
    }

    @Test
    @DisplayName("a type this service does not preview says so rather than guessing")
    void unknownTypeIsReported() {
        var impact = service.preview(TENANT, request("extension", "{}"));

        assertThat(impact.blockers()).anyMatch(b -> b.startsWith("NOT_PREVIEWABLE"));
    }
}
