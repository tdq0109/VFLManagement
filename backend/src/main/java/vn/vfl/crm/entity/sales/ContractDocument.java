package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

/**
 * Một bản PDF của hợp đồng (bảng {@code contract_documents}, V18).
 *
 * <p>{@code issued} in lúc phát hành, {@code signed} in lúc ký — mỗi loại đúng một bản cho mỗi
 * hợp đồng. Bảng chỉ nhận INSERT: không có setter nào ở đây được gọi sau khi lưu, và
 * {@code crm_app} không có quyền UPDATE trên bảng này.
 */
@Entity
@Table(name = "contract_documents",
        uniqueConstraints = {
                @UniqueConstraint(columnNames = {"tenant_id", "id"})
        })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class ContractDocument {

    public static final String ISSUED = "issued";
    public static final String SIGNED = "signed";
    /** Bản đã ký của một phụ lục — {@link #addendumId} có giá trị (V22). */
    public static final String ADDENDUM = "addendum";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "contract_id", nullable = false)
    private Long contractId;

    /** {@code issued} | {@code signed} | {@code addendum}. */
    @Column(name = "kind", nullable = false, length = 20)
    private String kind;

    /** Phụ lục của tệp này; null = tệp của chính hợp đồng. */
    @Column(name = "addendum_id")
    private Long addendumId;

    @Column(name = "file_name", nullable = false, length = 150)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 50)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private Integer sizeBytes;

    /** SHA-256 (hex thường) của {@link #content}. */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;

    @Column(name = "content", nullable = false, columnDefinition = "bytea")
    private byte[] content;

    /** JSON của dữ liệu đã đổ vào mẫu — đủ để in lại đúng bản này. */
    @Column(name = "terms_snapshot", nullable = false, columnDefinition = "text")
    private String termsSnapshot;

    /** Bản in bù — in sau thời điểm phát hành/ký của nó. Xem V18. */
    @Column(name = "reprinted", nullable = false)
    private boolean reprinted;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = OffsetDateTime.now();
        if (contentType == null) contentType = "application/pdf";
    }
}
