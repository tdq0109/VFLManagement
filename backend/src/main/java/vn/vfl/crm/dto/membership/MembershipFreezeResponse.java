package vn.vfl.crm.dto.membership;

import lombok.*;

import java.time.OffsetDateTime;

/**
 * Freeze response — contract schema {@code FreezeResponse} (membership.openapi.yaml).
 * Replaces direct serialization of
 * {@link vn.vfl.crm.entity.membership.MembershipFreeze}.
 * <p>
 * Whitelist: no tenant, no membership object, no requestedBy/approvedBy user graphs
 * (only the display name resolved inside the transaction).
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class MembershipFreezeResponse {
    private String id;
    private String membershipId;
    private OffsetDateTime startsAt;
    private OffsetDateTime endsAt;
    private String status;
    private String reason;
    private String requestedByName;
    private String approvedByName;
    private OffsetDateTime approvedAt;
    private OffsetDateTime createdAt;

    // ── Đợt C (MEM-05/06, PTP-10): trạng thái suy ra cho màn Hội viên ──────────────

    /**
     * {@code cho-duyet | cho-bat-dau | dang-khoa | da-mo-lai | tu-choi | da-huy}. "Đang khoá" và
     * "đã mở lại" không có cột riêng: suy từ trạng thái gói và dòng {@code freeze_extension}.
     */
    private String trangThaiBaoLuu;
    /** Số ngày của khoảng khoá (đã mở lại = số ngày THỰC khoá, là số ngày được cộng). */
    private Long soNgay;
    /** Bảo lưu gói PT khoá THEO gói hội viên: id bảo lưu gốc; null nếu là bảo lưu độc lập. */
    private String theoBaoLuuId;
    /** Người xem có thể bấm "Mở lại" ngay bây giờ (PACKAGE_RESUME, đang khoá, không phải bảo lưu theo). */
    private Boolean moLaiDuoc;
    /** Người xem duyệt / từ chối được yêu cầu đang chờ (PACKAGE_CHANGE_APPROVE tại CLB bán). */
    private Boolean duyetDuoc;
    /** ORD-06: đơn phí tạm khoá (null = miễn phí). Gói chỉ khoá khi đã thu đủ. */
    private String feeOrderId;
    private String feeOrderNo;
    private java.math.BigDecimal feeTotal;
    private java.math.BigDecimal feeOutstanding;
}
