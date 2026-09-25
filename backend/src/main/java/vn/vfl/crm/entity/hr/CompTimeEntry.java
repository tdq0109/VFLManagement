package vn.vfl.crm.entity.hr;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** Một dòng sổ công bù: +1 (earn_*) hoặc −1 (use_*). */
@Entity
@Table(name = "comp_time_entries")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class CompTimeEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "entry_date", nullable = false)
    private LocalDate entryDate;

    @Column(name = "kind", nullable = false, length = 30)
    private String kind;

    @Column(name = "delta", nullable = false)
    private Short delta;

    @Column(name = "note", columnDefinition = "text")
    private String note;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
    }
}
