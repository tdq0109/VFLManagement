package vn.vfl.crm.entity.trial;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/** Một lần dùng vé trải nghiệm: vào cửa (vé MBS) hoặc hoàn thành buổi thử (vé PT / lớp). */
@Entity
@Table(name = "trial_pass_uses")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class TrialPassUse {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    @Column(name = "trial_pass_id", nullable = false)
    private Long trialPassId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    /** checkin | session */
    @Column(name = "use_kind", nullable = false, length = 20)
    private String useKind;

    @Column(name = "booking_id")
    private Long bookingId;

    /** 0 khi vào lại cùng ngày cùng CLB (BR-80) hoặc vé theo thời hạn; 1 khi trừ một buổi. */
    @Column(name = "units_deducted", nullable = false)
    private Integer unitsDeducted;

    @Column(name = "used_at", nullable = false)
    private OffsetDateTime usedAt;

    @Column(name = "used_by", nullable = false)
    private Long usedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        if (usedAt == null) usedAt = createdAt;
        if (unitsDeducted == null) unitsDeducted = 0;
    }
}
