package vn.vfl.crm.entity.access;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "access_attempts",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class AccessAttempt {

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
    @JoinColumn(name = "participant_id")
    private MembershipParticipant participant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "token_id")
    private AccessToken token;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "access_visit_id")
    private AccessVisit accessVisit;

    @Column(name = "attempted_at", nullable = false)
    private OffsetDateTime attemptedAt;

    @Column(name = "result", nullable = false, length = 20)
    private String result;

    @Column(name = "reason_code", length = 40)
    private String reasonCode;

    @Column(name = "device_code", length = 80)
    private String deviceCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "operator_user_id")
    private User operatorUser;

    /** Khách được nhận diện ở quầy, kể cả khi không có người dùng gói nào (V40). */
    @Column(name = "customer_id")
    private Long customerId;

    @Column(name = "trial_pass_id")
    private Long trialPassId;

    /** Lý do đọc được cho lễ tân; mã ở {@link #reasonCode} (BR-81). */
    @Column(name = "reason_detail", columnDefinition = "text")
    private String reasonDetail;

    @PrePersist
    protected void onCreate() {
        if (attemptedAt == null) attemptedAt = OffsetDateTime.now();
    }
}
