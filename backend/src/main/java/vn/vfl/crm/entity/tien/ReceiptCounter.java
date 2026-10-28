package vn.vfl.crm.entity.tien;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** V35 — bộ đếm số biên nhận theo CLB (PAY-08). Tăng bằng UPDATE ... RETURNING dưới khoá dòng. */
@Entity
@Table(name = "receipt_counters")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class ReceiptCounter {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "branch_id", nullable = false)
    private Long branchId;

    @Column(name = "last_seq", nullable = false)
    private Long lastSeq;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = createdAt;
        if (lastSeq == null) lastSeq = 0L;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
