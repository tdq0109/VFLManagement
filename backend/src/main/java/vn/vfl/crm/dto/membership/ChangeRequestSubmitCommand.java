package vn.vfl.crm.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * Typed change request — contract schema {@code ChangeRequestSubmitCommand} (BE-09).
 *
 * <p>Replaces the free-form {@code ChangeRequestDTO}, whose untyped {@code proposal} string
 * meant a transfer could be submitted with no destination and an extension with no date —
 * both of which the database rejects ({@code ck_..._7}, {@code ck_..._8}) only at insert time,
 * long after the user has left the form.
 *
 * <p>Required fields by type:
 * <ul>
 *   <li>{@code extension} — {@code proposedValidUntil}</li>
 *   <li>{@code transfer} — {@code newCustomerId} and {@code oldParticipantId}</li>
 *   <li>{@code upgrade} — {@code targetProductVersionId}</li>
 *   <li>{@code cancellation}, {@code free_activation} — {@code reason} (always required)</li>
 * </ul>
 */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeRequestSubmitCommand {

    @NotBlank(message = "requestType là bắt buộc")
    private String requestType;

    @NotNull(message = "membershipId là bắt buộc")
    private Long membershipId;

    /**
     * Bắt buộc với mọi loại — kiểm ở {@code ChangeRequestService} (đợt C) để trả mã SRS
     * {@code REASON_REQUIRED} thay cho VALIDATION_ERROR chung.
     */
    @Size(max = 1000, message = "Lý do tối đa 1000 ký tự")
    private String reason;

    /**
     * The membership's {@code updatedAt} as the client last read it. Stored as
     * {@code expected_membership_updated_at} so the apply step (HV10) can tell whether the
     * package moved between the request and the application. It is the record's own value —
     * never {@code now()}, which the pre-BE-09 code used and which made the column useless.
     */
    @NotNull(message = "expectedVersion là bắt buộc")
    private OffsetDateTime expectedVersion;

    /** Client-generated and stable across retries; unique per tenant. */
    @NotBlank(message = "idempotencyKey là bắt buộc")
    @Size(max = 150, message = "idempotencyKey tối đa 150 ký tự")
    private String idempotencyKey;

    /** When the change should take effect. Defaults to now. */
    private OffsetDateTime effectiveAt;

    // ── Type-specific ───────────────────────────────────────────────

    /** extension: required. */
    private OffsetDateTime proposedValidUntil;

    /** extension: số ngày muốn thêm — máy chủ tự tính ngày hết hạn mới (thay cho proposedValidUntil). */
    private Integer extensionDays;

    /** transfer: required — the customer receiving the package. */
    private Long newCustomerId;
    /**
     * Người nhận chuyển nhượng CHƯA có hồ sơ khách (P05: người nhận có thể là người mới). Gửi
     * thay cho {@link #newCustomerId}; hồ sơ được tạo cùng transaction với yêu cầu, tại CLB bán.
     */
    @jakarta.validation.Valid
    private NguoiNhanMoi newRecipient;

    /** transfer: required — the participant being replaced. Stored in {@code proposal}. */
    private Long oldParticipantId;

    /**
     * transfer: phí chuyển nhượng, NHẬP TAY. Chuỗi thập phân theo quy ước tiền.
     *
     * <p>Bỏ trống hoặc {@code "0"} = miễn phí. Khác 0 thì {@link #transferFeeReason} bắt buộc:
     * một khoản tiền thu của khách mà không có lý do là một khoản không ai chịu trách nhiệm.
     */
    private java.math.BigDecimal transferFeeAmount;

    /** transfer: bắt buộc khi {@link #transferFeeAmount} khác 0. */
    @Size(max = 500, message = "Lý do phí tối đa 500 ký tự")
    private String transferFeeReason;

    /** upgrade: required — the product version to move to. Stored in {@code proposal}. */
    private Long targetProductVersionId;

    /**
     * cancellation (MEM-10, đợt C): bên khởi xướng huỷ — {@code khach | clb} (nhận cả
     * {@code customer | club}). Bắt buộc với huỷ gói, bỏ qua với loại khác.
     */
    @Size(max = 10)
    private String cancelInitiator;

    /**
     * extension (MEM-09, RV-T39, QĐ11): lý do gia hạn, BẮT BUỘC — {@code den-bu | cham-soc |
     * mua-them | khac}. "mua-them" là gia hạn có phí: ngày chỉ được cộng sau khi đơn phí thu đủ.
     */
    @Size(max = 20)
    private String extensionReason;

    /** Anything else the type needs; merged into the stored {@code proposal} JSONB. */
    private Map<String, Object> proposal;

    @lombok.Getter @lombok.Setter @lombok.NoArgsConstructor @lombok.AllArgsConstructor
    public static class NguoiNhanMoi {
        @jakarta.validation.constraints.NotBlank(message = "Nhập họ tên người nhận.")
        @jakarta.validation.constraints.Size(max = 150)
        private String fullName;
        @jakarta.validation.constraints.Size(max = 30)
        private String phone;
        private java.time.LocalDate dateOfBirth;
        @jakarta.validation.constraints.Size(max = 30)
        private String gender;
    }
}
