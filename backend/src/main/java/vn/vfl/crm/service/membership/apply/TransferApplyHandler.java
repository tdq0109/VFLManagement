package vn.vfl.crm.service.membership.apply;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChange;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.service.hoivien.MemberProvisioningService;
import vn.vfl.crm.service.membership.transfer.TransferPolicy;
import vn.vfl.crm.service.membership.transfer.TransferPolicyProvider;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Applies a {@code transfer} (BE-10B): hands one seat on a package to another customer.
 *
 * <h2>What "transfer" means here</h2>
 * The outgoing participant's relationship is <strong>closed</strong> at the moment of transfer
 * and a new one opened for the recipient. Nothing historical is rewritten:
 *
 * <ul>
 *   <li>The old {@code membership_participants} row stays, with {@code valid_until} set. It is
 *       the record that this person held the package for that period.</li>
 *   <li>{@code usage_ledger} and {@code access_visits} keep pointing at the old participant.
 *       Rewriting their {@code customer_id} would move one person's attendance and consumption
 *       onto another person's name — the ticket forbids it, and it would be false.</li>
 *   <li>Only the <strong>named</strong> participant moves. On a family package the other seats
 *       are untouched.</li>
 * </ul>
 *
 * <p>Access tokens belonging to the outgoing participant are revoked, so a card or QR that was
 * issued to them stops opening the gate.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TransferApplyHandler implements ChangeRequestApplyHandler {

    private final MembershipParticipantRepository participantRepository;
    private final MembershipChangeRepository membershipChangeRepository;
    private final MembershipBranchAccessRepository branchAccessRepository;
    private final CustomerBranchRepository customerBranchRepository;
    private final AccessTokenRepository accessTokenRepository;
    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final UserRepository userRepository;
    private final MemberProvisioningService memberProvisioningService;
    private final TransferPolicyProvider transferPolicyProvider;
    private final vn.vfl.crm.service.membership.transfer.NguoiNhanChuyenNhuong nguoiNhan;
    private final ObjectMapper objectMapper;
    private final vn.vfl.crm.repository.MembershipEntitlementRepository entitlementRepository;

    /**
     * Ghép phí đã nhập vào lý do của bản ghi lịch sử.
     *
     * <p>Người đọc lịch sử gói cần thấy lần chuyển nhượng này có thu tiền hay không mà không
     * phải mở sang bảng yêu cầu. Số tiền chính thức vẫn là
     * {@code membership_change_requests.transfer_fee_amount}; đây là bản sao để đọc.
     */
    private static String lyDoKemPhi(MembershipChangeRequest request, BigDecimal fee) {
        String lyDo = request.getReason();
        if (fee == null || fee.signum() == 0) {
            return lyDo;
        }
        String ghiChu = "Phí chuyển nhượng: " + fee.toPlainString() + " VND";
        if (request.getTransferFeeReason() != null && !request.getTransferFeeReason().isBlank()) {
            ghiChu += " (" + request.getTransferFeeReason().trim() + ")";
        }
        return lyDo == null || lyDo.isBlank() ? ghiChu : lyDo + " — " + ghiChu;
    }

    @Override
    public String requestType() {
        return "transfer";
    }

    @Override
    public ApplyResult apply(ApplyContext context) {
        MembershipChangeRequest request = context.request();
        Membership membership = context.membership();
        Long tenantId = context.tenantId();
        OffsetDateTime at = context.appliedAt();

        TransferPolicy policy = transferPolicyProvider.forTenant(tenantId)
                .orElseThrow(() -> new PolicyViolationException("POLICY_NOT_CONFIGURED",
                        "Chưa áp dụng được chuyển nhượng: chính sách P05 chưa được duyệt/cấu hình "
                                + "(điều kiện người nhận, xử lý booking tương lai, phí chuyển nhượng)."));

        /* ─────────── Phí chuyển nhượng ───────────
         *
         * Trước đây tenant có thu phí thì KHÔNG áp dụng được: phí cần một công thức, P05 chưa
         * đưa ra, và bịa ra một công thức tính tiền tệ hơn là dừng lại.
         *
         * Chủ dự án đã chốt: phí được NHẬP VÀO. Thế là phần còn thiếu biến mất — không cần
         * công thức nào cả, chỉ cần con số người yêu cầu đã nhập và người duyệt đã nhìn thấy.
         *
         * Vẫn từ chối khi chính sách nói có thu phí mà yêu cầu bỏ trống ô đó: im lặng áp dụng
         * với phí 0 là miễn phí cho khách mà không ai quyết định điều đó.
         */
        BigDecimal fee = request.getTransferFeeAmount();
        if (policy.feeApplies() && fee == null) {
            throw new PolicyViolationException("POLICY_NOT_CONFIGURED",
                    "Chính sách có thu phí chuyển nhượng nhưng yêu cầu này chưa nhập phí. "
                            + "Nhập transferFeeAmount (0 nếu miễn phí) kèm lý do rồi gửi lại.");
        }
        if (fee != null && fee.signum() < 0) {
            throw new PolicyViolationException("POLICY_NOT_CONFIGURED",
                    "Phí chuyển nhượng âm không hợp lệ.");
        }

        MembershipParticipant outgoing = resolveOutgoing(tenantId, request, membership, at);
        Customer recipient = resolveRecipient(tenantId, request);

        if (outgoing.getCustomer() != null
                && outgoing.getCustomer().getId().equals(recipient.getId())) {
            throw new PolicyViolationException("TRANSFER_SAME_CUSTOMER",
                    "Người nhận trùng với người đang sử dụng gói");
        }

        assertRecipientEligible(tenantId, membership, recipient, policy);
        List<String> followUps = handleFutureBookings(tenantId, outgoing, policy, at);
        /* Quyền gắn riêng người chuyển (per_person, gói PT nạp từ dữ liệu cũ) phải theo sang người
           nhận. Lịch đã đặt đang giữ buổi của quỹ này nên không thể để lại cho người chuyển. */
        var quyenRieng = entitlementRepository.findByTenantIdAndMembershipId(tenantId, membership.getId()).stream()
                .filter(e -> e.getParticipant() != null && e.getParticipant().getId().equals(outgoing.getId()))
                .toList();
        if (!quyenRieng.isEmpty() && bookingRepository.countFutureForParticipant(tenantId, outgoing.getId(), at) > 0) {
            throw new PolicyViolationException("TRANSFER_HAS_FUTURE_BOOKINGS",
                    "Người chuyển còn lịch đã đặt trên quyền lợi riêng. Huỷ lịch trước khi chuyển nhượng.");
        }

        // 1. Close the outgoing relationship AT the transfer moment. ck_membership_participants_2
        //    requires valid_until > valid_from, so a seat opened and closed in the same instant
        //    is rejected rather than written as a zero-length relationship.
        if (outgoing.getValidFrom() != null && !at.isAfter(outgoing.getValidFrom())) {
            throw new StateConflictException("TRANSFER_TOO_SOON",
                    "Không đóng được quan hệ cũ: thời điểm chuyển nhượng không sau thời điểm bắt đầu");
        }
        outgoing.setValidUntil(at);
        participantRepository.save(outgoing);

        // 2. Open the recipient's seat from the same instant. The unique index
        //    (tenant_id, membership_id, customer_id, valid_from) makes a retried apply collide
        //    rather than create a second seat.
        MembershipParticipant incoming = participantRepository.save(MembershipParticipant.builder()
                .tenant(tenantRef(tenantId))
                .membership(membership)
                .customer(recipient)
                .isBearer(false)
                .validFrom(at)
                .relationshipLabel(outgoing.getRelationshipLabel())
                .build());

        quyenRieng.forEach(e -> e.setParticipant(incoming));
        entitlementRepository.saveAll(quyenRieng);

        // 3. The recipient needs a member profile; reuse theirs if they already have one.
        memberProvisioningService.ensureMemberForCustomer(
                recipient.getId(), sellingBranchId(membership));

        // 4. Revoke the outgoing participant's access tokens: their card must stop working.
        int revoked = revokeTokens(tenantId, outgoing, at);

        MembershipChange change = membershipChangeRepository.save(MembershipChange.builder()
                .tenant(tenantRef(tenantId))
                .membership(membership)
                .changeType("transfer")
                .oldParticipant(outgoing)
                .newParticipant(incoming)
                .oldValidUntil(membership.getValidUntil())
                .newValidUntil(membership.getValidUntil())
                .bonusDays(0)
                .bonusMonths(0)
                /* Phí đi vào lý do của bản ghi lịch sử: MembershipChange không có cột tiền,
                   và thêm một cột tiền vào sổ thay đổi gói sẽ tạo ra nguồn tiền thứ hai bên
                   cạnh chứng từ thu. Số tiền gốc vẫn nằm ở membership_change_requests. */
                .reason(lyDoKemPhi(request, fee))
                .approvedBy(userRepository.getReferenceById(
                        request.getDecidedBy() != null
                                ? request.getDecidedBy().getId()
                                : context.principal().getUserId()))
                .appliedAt(at)
                .idempotencyKey(request.getIdempotencyKey())
                .build());

        log.debug("Transferred participant {} -> customer {} on membership {} ({} token(s) revoked)",
                outgoing.getId(), recipient.getId(), membership.getId(), revoked);

        if (revoked > 0) {
            followUps.add(revoked + " access token(s) of the outgoing participant revoked; "
                    + "the recipient needs a new one issued");
        }
        return new ApplyResult(change, List.copyOf(followUps));
    }

    // ═══════════════════════════════════════════════════════════════
    // Resolution
    // ═══════════════════════════════════════════════════════════════

    /**
     * The participant being replaced, named by the request. BE-09 stores it in {@code proposal}
     * because the table has no column for it.
     *
     * <p>Only this seat moves — a family package's other participants are not touched.
     */
    private MembershipParticipant resolveOutgoing(Long tenantId, MembershipChangeRequest request,
                                                  Membership membership, OffsetDateTime at) {
        Long oldParticipantId = readProposalId(request, "oldParticipantId");
        if (oldParticipantId == null) {
            throw new PolicyViolationException("TRANSFER_NO_SOURCE_PARTICIPANT",
                    "Yêu cầu chuyển nhượng không chỉ rõ người dùng hiện tại");
        }
        MembershipParticipant participant = participantRepository
                .findByTenantIdAndMembershipId(tenantId, membership.getId()).stream()
                .filter(p -> p.getId().equals(oldParticipantId))
                .findFirst()
                .orElseThrow(() -> new StateConflictException("TRANSFER_PARTICIPANT_NOT_ON_PACKAGE",
                        "Người dùng được chỉ định không thuộc gói này"));

        if (participant.getValidUntil() != null && !participant.getValidUntil().isAfter(at)) {
            // Already closed — perhaps by an earlier transfer.
            throw new StateConflictException("TRANSFER_PARTICIPANT_ALREADY_CLOSED",
                    "Quan hệ của người dùng này đã kết thúc từ " + participant.getValidUntil());
        }
        return participant;
    }

    private Customer resolveRecipient(Long tenantId, MembershipChangeRequest request) {
        Customer fromColumn = request.getNewCustomer();
        Long recipientId = fromColumn != null ? fromColumn.getId() : null;
        if (recipientId == null) {
            throw new PolicyViolationException("TRANSFER_NO_RECIPIENT",
                    "Yêu cầu chuyển nhượng không có khách hàng nhận");
        }
        // Re-resolved in this tenant rather than trusting the stored association.
        return customerRepository.findByTenantIdAndId(tenantId, recipientId)
                .orElseThrow(() -> new StateConflictException("TRANSFER_RECIPIENT_NOT_FOUND",
                        "Khách hàng nhận không còn tồn tại trong tenant"));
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

    // ═══════════════════════════════════════════════════════════════
    // Policy checks
    // ═══════════════════════════════════════════════════════════════

    private void assertRecipientEligible(Long tenantId, Membership membership,
                                         Customer recipient, TransferPolicy policy) {
        // Người mới hoặc hội viên đã hết gói — kiểm lại lúc áp dụng (xem NguoiNhanChuyenNhuong).
        nguoiNhan.kiemDuDieuKien(tenantId, recipient.getId(), OffsetDateTime.now());
        if (!policy.requireRecipientAtSameBranch()) {
            return;
        }
        List<Long> packageBranches = branchAccessRepository
                .findByTenantIdAndMembershipId(tenantId, membership.getId()).stream()
                .filter(a -> a.getBranch() != null)
                .map(a -> a.getBranch().getId())
                .toList();
        boolean related = customerBranchRepository
                .findByTenantIdAndCustomerId(tenantId, recipient.getId()).stream()
                .filter(cb -> cb.getArchivedAt() == null && cb.getBranch() != null)
                .anyMatch(cb -> packageBranches.contains(cb.getBranch().getId()));
        if (!related) {
            throw new PolicyViolationException("TRANSFER_RECIPIENT_BRANCH_MISMATCH",
                    "Chính sách yêu cầu người nhận thuộc CLB mà gói được sử dụng");
        }
    }

    /**
     * Bookings the outgoing participant still holds.
     *
     * <p>There is no booking service to reassign or cancel through, so the only honest options
     * are to refuse the transfer or to leave the bookings where they are — and which one
     * applies is the tenant's stated rule, not a guess made here. Nothing is silently
     * cancelled and no held unit is silently released.
     */
    private List<String> handleFutureBookings(Long tenantId, MembershipParticipant outgoing,
                                              TransferPolicy policy, OffsetDateTime at) {
        List<String> followUps = new ArrayList<>();
        long future = bookingRepository.countFutureForParticipant(tenantId, outgoing.getId(), at);
        if (future == 0) {
            return followUps;
        }
        if (policy.futureBookingHandling() == TransferPolicy.FutureBookingHandling.BLOCK_TRANSFER) {
            throw new PolicyViolationException("TRANSFER_HAS_FUTURE_BOOKINGS",
                    "Người dùng hiện tại còn " + future + " lượt đặt chỗ trong tương lai. "
                            + "Chính sách yêu cầu xử lý các lượt này trước khi chuyển nhượng.");
        }
        followUps.add(future + " future booking(s) left with the outgoing participant per policy "
                + "LEAVE_WITH_OUTGOING; they still hold reserved units on this package");
        return followUps;
    }

    private int revokeTokens(Long tenantId, MembershipParticipant outgoing, OffsetDateTime at) {
        var tokens = accessTokenRepository.findActiveByTenantIdAndParticipantId(tenantId,
                outgoing.getId(), at);
        tokens.forEach(token -> token.setRevokedAt(at));
        accessTokenRepository.saveAll(tokens);
        return tokens.size();
    }

    private static Tenant tenantRef(Long tenantId) {
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);
        return tenant;
    }

    private static Long sellingBranchId(Membership membership) {
        return Optional.ofNullable(membership.getOrderItem())
                .map(OrderItem::getOrder)
                .map(order -> order.getBranch() != null ? order.getBranch().getId() : null)
                .orElse(null);
    }
}
