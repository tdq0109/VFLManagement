package vn.vfl.crm.service.membership;

import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.dto.membership.MembershipFreezeResponse;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.Membership;
import vn.vfl.crm.entity.membership.MembershipChangeRequest;
import vn.vfl.crm.entity.membership.MembershipFreeze;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.OrderItem;

/**
 * Entity → DTO mapping for the membership package module (BE-02).
 * <p>
 * Every method must be called from inside an active transaction: OSIV is off
 * ({@code spring.jpa.open-in-view=false}) so lazy associations cannot be
 * resolved once the controller has the value.
 * <p>
 * Only whitelisted fields are copied. Tenant, user/customer object graphs,
 * internal concurrency tokens and raw JSONB payloads are never exposed.
 */
@Component
public class MembershipDtoMapper {

    public MembershipResponse toResponse(Membership m) {
        if (m == null) {
            return null;
        }
        OrderItem orderItem = m.getOrderItem();
        return MembershipResponse.builder()
                .id(id(m.getId()))
                .membershipNo(m.getMembershipNo())
                .orderItemId(orderItem != null ? id(orderItem.getId()) : null)
                .productName(orderItem != null ? orderItem.getDescriptionSnapshot() : null)
                .productType(productType(orderItem))
                .status(m.getStatus())
                .activatedAt(m.getActivatedAt())
                .validFrom(m.getValidFrom())
                .validUntil(m.getValidUntil())
                .maxParticipants(m.getMaxParticipantsSnapshot())
                .activationPaymentRatio(m.getActivationPaymentRatioSnapshot())
                .instanceNo(m.getInstanceNo())
                .notes(m.getNotes())
                .createdAt(m.getCreatedAt())
                .activationBlockCode(m.getActivationBlockCode())
                .activationBlockDetail(m.getActivationBlockDetail())
                .lastActivationAttemptAt(m.getLastActivationAttemptAt())
                .scheduledActivationAt(m.getScheduledActivationAt())
                .updatedAt(m.getUpdatedAt())
                .build();
    }

    private static String productType(OrderItem orderItem) {
        if (orderItem == null || orderItem.getProductVersion() == null
                || orderItem.getProductVersion().getProduct() == null) {
            return null;
        }
        return orderItem.getProductVersion().getProduct().getProductType();
    }

    public MembershipFreezeResponse toResponse(MembershipFreeze f) {
        if (f == null) {
            return null;
        }
        Membership membership = f.getMembership();
        return MembershipFreezeResponse.builder()
                .id(id(f.getId()))
                .membershipId(membership != null ? id(membership.getId()) : null)
                .startsAt(f.getStartsAt())
                .endsAt(f.getEndsAt())
                .status(f.getStatus())
                .reason(f.getReason())
                .requestedByName(displayName(f.getRequestedBy()))
                .approvedByName(displayName(f.getApprovedBy()))
                .approvedAt(f.getApprovedAt())
                .createdAt(f.getCreatedAt())
                .build();
    }

    public ChangeRequestResponse toResponse(MembershipChangeRequest cr) {
        if (cr == null) {
            return null;
        }
        Membership membership = cr.getMembership();
        Customer newCustomer = cr.getNewCustomer();
        MembershipParticipant oldParticipant = cr.getOldParticipant();
        return ChangeRequestResponse.builder()
                .id(id(cr.getId()))
                .membershipId(membership != null ? id(membership.getId()) : null)
                .requestType(cr.getRequestType())
                .status(cr.getStatus())
                .reason(cr.getReason())
                .requestedByName(displayName(cr.getRequestedBy()))
                .requestedAt(cr.getRequestedAt())
                .effectiveAt(cr.getEffectiveAt())
                .proposedValidUntil(cr.getProposedValidUntil())
                .newCustomerId(newCustomer != null ? id(newCustomer.getId()) : null)
                .oldParticipantId(oldParticipant != null ? id(oldParticipant.getId()) : null)
                .targetProductVersionId(null)
                .transferFeeAmount(cr.getTransferFeeAmount())
                .transferFeeReason(cr.getTransferFeeReason())
                .decidedByName(displayName(cr.getDecidedBy()))
                .decidedAt(cr.getDecidedAt())
                .decisionReason(cr.getDecisionReason())
                .appliedAt(cr.getAppliedAt())
                .updatedAt(cr.getUpdatedAt())
                .idempotencyKey(cr.getIdempotencyKey())
                .orderId(orderItemOrderId(membership))
                .locationId(orderBranchId(membership))
                .cancelInitiator(HuyGoiLuat.benKhoiXuongFe(cr.getCancelInitiator()))
                .build();
    }

    /** Đơn sinh ra gói — cho FE lập yêu cầu hoàn gắn huỷ gói (đợt C). */
    private static String orderItemOrderId(Membership m) {
        if (m == null || m.getOrderItem() == null || m.getOrderItem().getOrder() == null) {
            return null;
        }
        return id(m.getOrderItem().getOrder().getId());
    }

    /** CLB bán của đơn — nơi kiểm quyền mọi thao tác trên gói và trên hoàn tiền. */
    private static String orderBranchId(Membership m) {
        if (m == null || m.getOrderItem() == null || m.getOrderItem().getOrder() == null
                || m.getOrderItem().getOrder().getBranch() == null) {
            return null;
        }
        return id(m.getOrderItem().getOrder().getBranch().getId());
    }

    /** IDs go on the wire as decimal strings (decisions § 3, BigInt safety). */
    private static String id(Long value) {
        return value != null ? String.valueOf(value) : null;
    }

    /**
     * Staff display name for audit-trail fields. Resolves the lazy
     * {@code user → employee} association, so it must run inside the transaction.
     * Returns null when the user has no employee record rather than falling back
     * to the login, which is an authentication identifier.
     */
    private static String displayName(User user) {
        if (user == null) {
            return null;
        }
        Employee employee = user.getEmployee();
        if (employee == null) {
            return null;
        }
        return employee.getDisplayName() != null ? employee.getDisplayName() : employee.getFullName();
    }
}
