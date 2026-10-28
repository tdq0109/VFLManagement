package vn.vfl.crm.entity.booking;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "bookings",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "session_id", "customer_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    private Session session;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "participant_id")
    private MembershipParticipant participant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entitlement_id")
    private MembershipEntitlement entitlement;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lead_id")
    private Lead lead;

    @Column(name = "is_trial", nullable = false)
    private Boolean isTrial;

    @Column(name = "trial_code", length = 40)
    private String trialCode;

    /** Vé trải nghiệm PT / lớp dùng cho buổi thử này (V36, CRM-08). Hoàn thành buổi thì trừ 1 buổi. */
    @Column(name = "trial_pass_id")
    private Long trialPassId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trial_outcome_id")
    private TrialOutcome trialOutcome;

    @Column(name = "trial_customer_type", length = 30)
    private String trialCustomerType;

    /** Buổi trial thứ mấy (1 hoặc 2); chỉ có giá trị khi is_trial = true. */
    @Column(name = "trial_session_no")
    private Short trialSessionNo;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "reserved_units", nullable = false)
    private Integer reservedUnits;

    @Column(name = "consumption_cycle", nullable = false)
    private Integer consumptionCycle;

    @Column(name = "reservation_expires_at")
    private OffsetDateTime reservationExpiresAt;

    @Column(name = "waitlisted_at")
    private OffsetDateTime waitlistedAt;

    @Column(name = "booked_at", nullable = false)
    private OffsetDateTime bookedAt;

    @Column(name = "checked_in_at")
    private OffsetDateTime checkedInAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(name = "cancel_reason", columnDefinition = "text")
    private String cancelReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "confirmed_by")
    private User confirmedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (isTrial == null) isTrial = false;
        if (status == null) status = "pending";
        if (reservedUnits == null) reservedUnits = 0;
        if (consumptionCycle == null) consumptionCycle = 1;
        if (bookedAt == null) bookedAt = OffsetDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
