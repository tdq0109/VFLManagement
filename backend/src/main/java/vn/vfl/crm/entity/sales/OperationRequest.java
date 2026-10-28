package vn.vfl.crm.entity.sales;

import jakarta.persistence.*;
import lombok.*;
import vn.vfl.crm.entity.tenant.Tenant;

import java.time.OffsetDateTime;

/**
 * Kết quả của một lệnh đã thực hiện, tra theo khoá chống lặp (V9, TK05).
 *
 * <h2>Vì sao tạo hợp đồng cần bảng này còn ghi phiếu thu thì không</h2>
 *
 * {@code payments} có sẵn cột {@code idempotency_key}, nên một phiếu thu lặp lại được nhận ra
 * ngay trên chính bảng đó. Hợp đồng không có cột tương đương, và thêm một cột chỉ dùng cho
 * việc chống lặp vào bảng chứng từ là trộn hai mối quan tâm. Bảng này giữ riêng phần đó.
 *
 * <p>{@code result} cố ý chỉ lưu thứ gọn đủ để dựng lại phản hồi — không lưu nguyên response.
 * Một response hợp đồng mang số tiền và thông tin cá nhân; người bấm lại sau đó có thể đã
 * không còn quyền xem chúng.
 *
 * <p>{@code payload_hash} để phân biệt hai việc khác hẳn nhau: cùng khoá + cùng nội dung là
 * một lần bấm lại (trả lại kết quả cũ), còn cùng khoá + khác nội dung là lỗi phía client và
 * phải từ chối, không được lặng lẽ trả về hợp đồng của yêu cầu trước.
 */
@Entity
@Table(name = "operation_requests",
        uniqueConstraints = {
            @UniqueConstraint(columnNames = {"tenant_id", "idempotency_key"}),
            @UniqueConstraint(columnNames = {"tenant_id", "id"})
        })
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
public class OperationRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    /** Tên lệnh, ví dụ {@code contract.create}. */
    @Column(name = "operation", nullable = false, length = 60)
    private String operation;

    @Column(name = "resource_type", length = 40)
    private String resourceType;

    @Column(name = "resource_id")
    private Long resourceId;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = OffsetDateTime.now();
    }
}
