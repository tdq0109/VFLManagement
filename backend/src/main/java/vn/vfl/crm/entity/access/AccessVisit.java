package vn.vfl.crm.entity.access;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "access_visits",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "idempotency_key"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class AccessVisit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    /** NULL với lượt vé trải nghiệm / ngoại lệ (V40). */
    @JoinColumn(name = "participant_id")
    private MembershipParticipant participant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    /** NULL với lượt vé trải nghiệm / ngoại lệ (V40). */
    @JoinColumn(name = "entitlement_id")
    private MembershipEntitlement entitlement;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "token_id")
    private AccessToken token;

    @Column(name = "checked_in_at", nullable = false)
    private OffsetDateTime checkedInAt;

    @Column(name = "checked_out_at")
    private OffsetDateTime checkedOutAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "checkin_by")
    private User checkinBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "checkout_by")
    private User checkoutBy;

    @Column(name = "checkout_source", length = 20)
    private String checkoutSource;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    /** package | trial | pt_booking | exception — V40, CHK-02/07/10. */
    @Builder.Default
    @Column(name = "visit_kind", nullable = false, length = 20)
    private String visitKind = "package";

    @Column(name = "trial_pass_id")
    private Long trialPassId;

    @Column(name = "booking_id")
    private Long bookingId;

    /** Số lượt đã trừ cho lượt này (BR-80). Sổ thật vẫn là usage_ledger / trial_pass_uses. */
    @Builder.Default
    @Column(name = "units_deducted", nullable = false)
    private Integer unitsDeducted = 0;

    /** CHK-07: lý do cho vào ngoại lệ — bắt buộc với visit_kind = exception. */
    @Column(name = "override_reason", columnDefinition = "text")
    private String overrideReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "override_by")
    private User overrideBy;

    @Column(name = "denied_attempt_id")
    private Long deniedAttemptId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
