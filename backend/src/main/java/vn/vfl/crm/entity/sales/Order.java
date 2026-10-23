package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "orders",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "order_no"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "order_no", nullable = false, length = 40)
    private String orderNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "lead_id")
    private Lead lead;

    @Column(name = "channel", nullable = false, length = 20)
    private String channel;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /** sale | service_fee (V36, ORD-06). Đơn phí dịch vụ không sinh gói, không cần hợp đồng. */
    @Column(name = "order_kind", nullable = false, length = 20)
    private String orderKind;

    /** Yêu cầu thay đổi gói sinh ra đơn phí này — mỗi yêu cầu một đơn (ux_orders_change_request). */
    @Column(name = "change_request_id")
    private Long changeRequestId;

    /** Lần tạm khoá sinh ra đơn phí này (V37) — mỗi lần khoá một đơn phí chưa huỷ. */
    @Column(name = "membership_freeze_id")
    private Long membershipFreezeId;

    // varchar(3), NOT char(3), even though CRM_Phase_1_v2.dbml declares char(3).
    //
    // The running database stores this as varchar. Mapping it to CHAR makes Hibernate's
    // ddl-auto=validate reject the real schema at startup, which is how BE-13 broke the
    // application: it matched the entity to the generated test schema instead of to the
    // database the application actually connects to. Changing the column type is a migration
    // on live data and a decision for the schema owner, not a side effect of a test fix.
    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "sold_at")
    private OffsetDateTime soldAt;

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
        if (status == null) status = "draft";
        if (orderKind == null) orderKind = "sale";
        if (currency == null) currency = "VND";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
