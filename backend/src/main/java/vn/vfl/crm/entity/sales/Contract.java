package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.platform.Employee;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

@Entity
@Table(name = "contracts",
    uniqueConstraints = {
        @UniqueConstraint(columnNames = {"tenant_id", "id"}),
        @UniqueConstraint(columnNames = {"tenant_id", "contract_no"}),
        @UniqueConstraint(columnNames = {"tenant_id", "order_id"})
    })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class Contract {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "contract_no", nullable = false, length = 40)
    private String contractNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "contract_type", nullable = false, length = 20)
    private String contractType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_contract_id")
    private Contract previousContract;

    /**
     * Trạng thái CHỨNG TỪ pháp lý: {@code draft} | {@code signed} | {@code terminated} |
     * {@code void}.
     *
     * <p>KHÁC {@link #workflowStatus}. Xem chú thích ở đó.
     */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /**
     * Tiến trình VẬN HÀNH: {@code draft} → {@code awaiting_payment} → {@code issued} →
     * {@code signed} → {@code completed}, hoặc {@code void} (FL07).
     *
     * <p>Hai lớp trạng thái, không phải một. Một hợp đồng {@code status = signed} có thể đang
     * chờ hoàn tất hoặc đã cấp gói xong — cùng một chứng từ, hai tình trạng vận hành khác
     * hẳn. Gộp chúng là cách nhanh nhất để mất một trong hai.
     *
     * <p>{@code ck_contracts_workflow_pair} ở DB bắt hai trường phải nhất quán.
     */
    @Column(name = "workflow_status", nullable = false, length = 30)
    private String workflowStatus;

    /**
     * Băm của nội dung đã khóa tại {@code confirm-sale}.
     *
     * <p>FN08: "chữ ký gắn đúng content hash". Nó trả lời câu "chữ ký này ký vào bản nào" —
     * không có nó thì một hợp đồng sửa sau khi ký vẫn mang chữ ký cũ và không ai biết.
     */
    @Column(name = "content_hash", length = 64)
    private String contentHash;

    /** D08: {@code paper} | {@code on_screen}. KHÔNG có giá trị nào nghĩa là chữ ký số. */
    @Column(name = "signature_mode", length = 20)
    private String signatureMode;

    /** Tham chiếu chữ ký trên màn hình; bắt buộc khi {@code signatureMode = on_screen}. */
    @Column(name = "signature_ref", columnDefinition = "text")
    private String signatureRef;

    @Column(name = "confirmed_at")
    private OffsetDateTime confirmedAt;

    @Column(name = "issued_at")
    private OffsetDateTime issuedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "completed_by")
    private Long completedBy;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "updated_by")
    private Long updatedBy;

    @Column(name = "signed_at")
    private OffsetDateTime signedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signed_by_customer_id")
    private Customer signedByCustomer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "signed_by_employee_id")
    private Employee signedByEmployee;

    @Column(name = "document_url", columnDefinition = "text")
    private String documentUrl;

    @Column(name = "terms_snapshot", columnDefinition = "text")
    private String termsSnapshot;

    @Column(name = "cancelled_at")
    private OffsetDateTime cancelledAt;

    @Column(name = "cancellation_reason", columnDefinition = "text")
    private String cancellationReason;

    /* V35 (đợt C): "Đã chấm dứt" khi mọi gói của hợp đồng đã huỷ (CRM-12, MEM-10). Đi cùng
       workflow_status = 'terminated' và status = 'terminated' — xem ck_contracts_terminated. */
    @Column(name = "terminated_at")
    private OffsetDateTime terminatedAt;

    @Column(name = "terminated_by")
    private Long terminatedBy;

    @Column(name = "termination_reason", columnDefinition = "text")
    private String terminationReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        updatedAt = OffsetDateTime.now();
        if (status == null) status = "draft";
        if (workflowStatus == null) workflowStatus = "draft";
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = OffsetDateTime.now();
    }
}
