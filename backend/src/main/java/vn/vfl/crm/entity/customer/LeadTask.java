package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

/**
 * Việc cần làm của một lead (bảng {@code lead_tasks}): tiêu đề, hạn, người làm.
 *
 * status: open | done | cancelled. CHECK của DB: status = 'done' ⇔ có done_at.
 * Khác {@link Lead#getNextFollowUpAt()} (một mốc hẹn chăm sóc duy nhất của lead):
 * một lead có nhiều việc, mỗi việc có người làm và trạng thái riêng.
 */
@Entity
@Table(name = "lead_tasks")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class LeadTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lead_id", nullable = false)
    private Lead lead;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "note", columnDefinition = "text")
    private String note;

    @Column(name = "due_at")
    private OffsetDateTime dueAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_employee_id")
    private Employee assignedEmployee;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "done_at")
    private OffsetDateTime doneAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "done_by")
    private User doneBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (status == null) status = "open";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
