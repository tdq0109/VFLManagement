package vn.vfl.crm.entity.customer;

import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;

/**
 * SYS-07 — một lần khách đồng ý hoặc rút lại đồng ý. Bảng chỉ thêm: trạng thái hiện tại của
 * mỗi loại là dòng mới nhất. Id khách / người ghi nhận giữ dạng số để không kéo cả thực thể.
 */
@Entity
@Table(name = "customer_consents")
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class CustomerConsent {

    public static final String DU_LIEU = "data_processing";
    public static final String TIEP_THI = "marketing";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    /** data_processing | marketing */
    @Column(name = "consent_type", nullable = false, length = 30)
    private String consentType;

    @Column(name = "granted", nullable = false)
    private Boolean granted;

    @Column(name = "purpose", columnDefinition = "text")
    private String purpose;

    /** Nơi ghi nhận: khach-hang | lead | ... */
    @Column(name = "source", length = 30)
    private String source;

    @Column(name = "note", columnDefinition = "text")
    private String note;

    @Column(name = "recorded_by")
    private Long recordedBy;

    @Column(name = "recorded_at", nullable = false)
    private OffsetDateTime recordedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (recordedAt == null) recordedAt = now;
        createdAt = now;
    }
}
