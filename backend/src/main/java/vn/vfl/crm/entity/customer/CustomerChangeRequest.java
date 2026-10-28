package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * SYS-06 — yêu cầu đổi họ tên của khách đã có hợp đồng ký. Quản lý CLB duyệt
 * ({@code CUSTOMER_NAME_EDIT_APPROVE}); duyệt xong mới ghi vào {@code customers.full_name}.
 */
@Entity
@Table(name = "customer_change_requests")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class CustomerChangeRequest {

    public static final String HO_TEN = "full_name";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "field_name", nullable = false, length = 30)
    private String fieldName;

    @Column(name = "old_value", columnDefinition = "text")
    private String oldValue;

    @Column(name = "new_value", nullable = false, columnDefinition = "text")
    private String newValue;

    @Column(name = "reason", nullable = false, columnDefinition = "text")
    private String reason;

    /** pending | approved | rejected | cancelled */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "requested_by", nullable = false)
    private Long requestedBy;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "decision_note", columnDefinition = "text")
    private String decisionNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (requestedAt == null) requestedAt = now;
        if (status == null) status = "pending";
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
