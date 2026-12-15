package vn.vfl.crm.entity.worklog;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** A to-do item of the employee's own daily plan (table daily_tasks, V83). */
@Entity
@Table(name = "daily_tasks")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class DailyTask {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "content", nullable = false, length = 300)
    private String content;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "done", nullable = false)
    private boolean done;

    @Column(name = "done_at")
    private OffsetDateTime doneAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}
