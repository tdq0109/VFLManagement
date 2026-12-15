package vn.vfl.crm.entity.worklog;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** Daily work log (table work_logs, V83): one row per employee per day. status: draft | submitted. */
@Entity
@Table(name = "work_logs")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class WorkLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "log_date", nullable = false)
    private LocalDate logDate;

    /** coach | sale | operations. */
    @Column(name = "template", nullable = false, length = 20)
    private String template;

    @Column(name = "work_done", columnDefinition = "text")
    private String workDone;

    @Column(name = "support_needed", columnDefinition = "text")
    private String supportNeeded;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "submitted_at")
    private OffsetDateTime submittedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;
}
