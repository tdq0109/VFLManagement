package vn.vfl.crm.service.membership.apply;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.repository.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Validates an upgrade or cancellation request and describes what applying it would do
 * (BE-10C).
 *
 * <h2>Why there is no apply handler for these types</h2>
 * Policy <strong>P05</strong> ("extension/renew/upgrade/transfer/cancel: financial formulas")
 * is open, and its registered default is "request submission accepted; apply blocked". An
 * upgrade needs a price-difference formula; a cancellation needs a refund/credit rule and a
 * settlement against the order's instalments. Neither exists as an approved decision.
 *
 * <p>There is also nothing to integrate with: the codebase has {@code PaymentService} but no
 * credit-note or refund service, and BE-10C's own brief forbids standing up a second finance
 * service with its own formulas. Writing one here would be inventing both the rule and the
 * accounting.
 *
 * <p>So BE-10C ships the <strong>validation and preview</strong> half. No
 * {@link ChangeRequestApplyHandler} is registered for {@code upgrade} or {@code cancellation},
 * which means {@link ChangeRequestApplyDispatcher} refuses them with
 * {@code APPLY_NOT_IMPLEMENTED} rather than reporting a fake {@code applied}.
 *
 * <p>Everything below is read-only.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChangeImpactPreviewService {

    private final ProductVersionRepository productVersionRepository;
    private final MembershipEntitlementRepository entitlementRepository;
    private final UsageLedgerRepository usageLedgerRepository;
    private final BookingRepository bookingRepository;
    private final MembershipParticipantRepository participantRepository;
    private final AccessTokenRepository accessTokenRepository;
    private final ObjectMapper objectMapper;

    /**
     * What applying {@code request} would touch, and what stops it today.
     *
     * <p>Purely descriptive: it reads, compares and reports. It computes no money, because the
     * formula is the thing P05 has not decided.
     */
    @Transactional(readOnly = true)
    public ChangeImpact preview(Long tenantId, MembershipChangeRequest request) {
        return switch (request.getRequestType()) {
            case "upgrade" -> previewUpgrade(tenantId, request);
            case "cancellation" -> previewCancellation(tenantId, request);
            default -> ChangeImpact.notApplicable(request.getRequestType());
        };
    }

    // ═══════════════════════════════════════════════════════════════
    // Upgrade
    // ═══════════════════════════════════════════════════════════════

    private ChangeImpact previewUpgrade(Long tenantId, MembershipChangeRequest request) {
        Membership membership = request.getMembership();
        List<String> blockers = new ArrayList<>();
        List<String> effects = new ArrayList<>();

        Long targetId = readProposalId(request, "targetProductVersionId");
        ProductVersion target = null;
        if (targetId == null) {
            blockers.add("UPGRADE_NO_TARGET: yêu cầu không chỉ rõ phiên bản sản phẩm đích");
        } else {
            target = productVersionRepository.findById(targetId)
                    .filter(pv -> pv.getTenant().getId().equals(tenantId))
                    .orElse(null);
            if (target == null) {
                blockers.add("UPGRADE_TARGET_NOT_FOUND: phiên bản đích không thuộc tenant này");
            }
        }

        OrderItem currentItem = membership.getOrderItem();
        ProductVersion current = currentItem != null ? currentItem.getProductVersion() : null;

        if (current != null && target != null) {
            if (current.getId().equals(target.getId())) {
                blockers.add("UPGRADE_SAME_VERSION: phiên bản đích trùng phiên bản hiện tại");
            }
            effects.add("Quyền lợi sẽ được cấp lại theo plan_benefits của phiên bản đích");
            if (target.getDurationMonths() != null && current.getDurationMonths() != null
                    && !target.getDurationMonths().equals(current.getDurationMonths())) {
                effects.add("Thời hạn gói thay đổi: " + current.getDurationMonths()
                        + " tháng -> " + target.getDurationMonths() + " tháng");
            }
            if (target.getMaxParticipants() != null && current.getMaxParticipants() != null
                    && target.getMaxParticipants() < current.getMaxParticipants()) {
                blockers.add("UPGRADE_FEWER_SEATS: phiên bản đích cho ít người dùng hơn hiện tại");
            }
        }

        // Rights already consumed cannot be un-consumed. What the customer is owed for them is
        // exactly the conversion formula P05 has not supplied.
        UsageSnapshot usage = usageSnapshot(tenantId, membership.getId());
        if (usage.consumedUnits() > 0) {
            blockers.add("P05_REQUIRED: đã sử dụng " + usage.consumedUnits()
                    + " lượt; chưa có công thức quy đổi lượt đã dùng khi nâng cấp");
        }
        if (usage.reservedUnits() > 0) {
            effects.add(usage.reservedUnits() + " lượt đang bị giữ bởi booking cần xử lý trước");
        }

        blockers.add("P05_REQUIRED: chưa có công thức tính chênh lệch giá khi nâng cấp");
        effects.add("Token truy cập hiện tại giữ nguyên (gói không đổi, chỉ đổi quyền lợi)");

        return new ChangeImpact("upgrade", false, blockers, effects, usage);
    }

    // ═══════════════════════════════════════════════════════════════
    // Cancellation
    // ═══════════════════════════════════════════════════════════════

    private ChangeImpact previewCancellation(Long tenantId, MembershipChangeRequest request) {
        Membership membership = request.getMembership();
        List<String> blockers = new ArrayList<>();
        List<String> effects = new ArrayList<>();

        if ("cancelled".equals(membership.getStatus())) {
            blockers.add("ALREADY_CANCELLED: gói đã ở trạng thái cancelled");
        }

        UsageSnapshot usage = usageSnapshot(tenantId, membership.getId());
        effects.add("Gói chuyển sang cancelled; quyền sử dụng dừng từ thời điểm áp dụng");
        effects.add("Token truy cập của mọi người dùng trên gói cần thu hồi");

        long participants = participantRepository
                .findByTenantIdAndMembershipId(tenantId, membership.getId()).size();
        if (participants > 1) {
            effects.add("Gói có " + participants + " người dùng; huỷ ảnh hưởng tất cả");
        }
        if (usage.futureBookings() > 0) {
            blockers.add("HAS_FUTURE_BOOKINGS: còn " + usage.futureBookings()
                    + " lượt đặt chỗ trong tương lai cần xử lý");
        }

        // The distinction the ticket insists on: stopping the service is not the same as
        // giving the money back, and neither is automatic.
        blockers.add("P05_REQUIRED: chưa có quy tắc phân biệt giảm nghĩa vụ (nợ chưa thu) "
                + "với hoàn khoản đã thu, và chưa có công thức phí huỷ");
        effects.add("Huỷ quyền KHÔNG tự động hoàn toàn bộ tiền; phần đã thu và phần còn nợ "
                + "phải được đối soát riêng theo nguồn tài chính đã xác minh");

        return new ChangeImpact("cancellation", false, blockers, effects, usage);
    }

    // ═══════════════════════════════════════════════════════════════
    // Shared
    // ═══════════════════════════════════════════════════════════════

    private UsageSnapshot usageSnapshot(Long tenantId, Long membershipId) {
        int consumed = 0;
        int reserved = 0;
        long futureBookings = 0;
        for (MembershipEntitlement entitlement
                : entitlementRepository.findByTenantIdAndMembershipId(tenantId, membershipId)) {
            if (Boolean.TRUE.equals(entitlement.getIsUnlimited())) {
                continue;
            }
            consumed += usageLedgerRepository.consumedForEntitlement(tenantId, entitlement.getId());
            reserved += bookingRepository.reservedUnitsForEntitlement(tenantId, entitlement.getId());
        }
        for (var participant
                : participantRepository.findByTenantIdAndMembershipId(tenantId, membershipId)) {
            futureBookings += bookingRepository.countFutureForParticipant(
                    tenantId, participant.getId(), java.time.OffsetDateTime.now());
        }
        return new UsageSnapshot(consumed, reserved, futureBookings);
    }

    private Long readProposalId(MembershipChangeRequest request, String key) {
        if (request.getProposal() == null || request.getProposal().isBlank()) {
            return null;
        }
        try {
            var node = objectMapper.readTree(request.getProposal());
            return node.hasNonNull(key) ? node.get(key).asLong() : null;
        } catch (Exception e) {
            log.warn("Request {} has an unreadable proposal payload", request.getId());
            return null;
        }
    }

    /** What the package has consumed and is holding right now. */
    public record UsageSnapshot(int consumedUnits, int reservedUnits, long futureBookings) {}

    /**
     * The result of a preview.
     *
     * @param applicable always false for upgrade and cancellation today — see the class javadoc
     * @param blockers   machine-readable reasons applying is not possible; a {@code P05_REQUIRED}
     *                   entry means the rule itself is missing, not that the data is wrong
     * @param effects    what applying would do, for the person deciding
     */
    public record ChangeImpact(String requestType, boolean applicable,
                               List<String> blockers, List<String> effects,
                               UsageSnapshot usage) {

        static ChangeImpact notApplicable(String requestType) {
            return new ChangeImpact(requestType, false,
                    List.of("NOT_PREVIEWABLE: loại yêu cầu này không dùng preview của BE-10C"),
                    List.of(), new UsageSnapshot(0, 0, 0));
        }

        /** True when the only thing standing in the way is an undecided policy. */
        public boolean blockedOnlyByPolicy() {
            return !blockers.isEmpty() && blockers.stream().allMatch(b -> b.startsWith("P05_REQUIRED"));
        }
    }
}
