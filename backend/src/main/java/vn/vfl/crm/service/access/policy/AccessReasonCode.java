package vn.vfl.crm.service.access.policy;

/**
 * Why a scan was refused (BE-11).
 *
 * <p>Stable codes for the reception screen: it branches on these, never on the Vietnamese
 * text. The vocabulary follows the {@code access_attempts} note in the schema —
 * "expired, debt, wrong_branch, frozen, exhausted, invalid_token, already_inside" — extended
 * with the cases the shared eligibility evaluator can also report.
 */
public final class AccessReasonCode {

    private AccessReasonCode() {}

    /** No token matches the scanned value. */
    public static final String INVALID_TOKEN = "INVALID_TOKEN";
    /** The token was revoked, e.g. after a transfer (BE-10B). */
    public static final String TOKEN_REVOKED = "TOKEN_REVOKED";
    public static final String TOKEN_EXPIRED = "TOKEN_EXPIRED";

    /** The package is not active. */
    public static final String MEMBERSHIP_NOT_ACTIVE = "MEMBERSHIP_NOT_ACTIVE";
    /** Before validFrom. */
    public static final String NOT_YET_VALID = "NOT_YET_VALID";
    /** At or after validUntil — the interval is half-open. */
    public static final String EXPIRED = "EXPIRED";
    /** An approved freeze covers this moment. */
    public static final String FROZEN = "FROZEN";
    /** The package grants no access at this club. */
    public static final String WRONG_BRANCH = "WRONG_BRANCH";
    /** The person is not a current participant. */
    public static final String PARTICIPANT_INVALID = "PARTICIPANT_INVALID";
    /** The member profile is blocked or archived. */
    public static final String MEMBER_BLOCKED = "MEMBER_BLOCKED";
    /** No units left. */
    public static final String EXHAUSTED = "EXHAUSTED";
    /** Outstanding debt blocks entry, where policy says it does. */
    public static final String DEBT = "DEBT";
    /** A visit is already open and policy blocks a second one. */
    public static final String ALREADY_INSIDE = "ALREADY_INSIDE";
    /** Several packages could pay and policy requires the operator to choose. */
    public static final String MULTIPLE_PACKAGES = "MULTIPLE_PACKAGES";
    /** No usable entitlement at all. */
    public static final String NO_ENTITLEMENT = "NO_ENTITLEMENT";
    /** P08 is not configured for this tenant. */
    public static final String POLICY_NOT_CONFIGURED = "POLICY_NOT_CONFIGURED";

    // ── Bộ mã thống nhất của SRS v2.1 (BR-81) — màn check-in tại quầy (đợt D) ──

    /** CHK-01: không nhận diện được khách (quét mã không khớp hồ sơ nào). */
    public static final String CUSTOMER_NOT_FOUND = "CUSTOMER_NOT_FOUND";
    /** CHK-02: không có quyền vào cửa nào dùng được lúc này. */
    public static final String NO_VALID_ENTITLEMENT = "NO_VALID_ENTITLEMENT";
    /** CHK-02: gói / vé đã hết hạn (hoặc đã dùng hết). */
    public static final String PACKAGE_EXPIRED = "PACKAGE_EXPIRED";
    /** CHK-02: gói chưa kích hoạt / vé có phí chưa thu đủ. */
    public static final String PACKAGE_NOT_ACTIVATED = "PACKAGE_NOT_ACTIVATED";
    /** CHK-03: CLB này không nằm trong danh sách CLB của gói / vé / lịch. */
    public static final String WRONG_CLUB = "WRONG_CLUB";
    /** CHK-04: gói đang Tạm khoá (bảo lưu). */
    public static final String PACKAGE_FROZEN = "PACKAGE_FROZEN";
    /** CHK-04: đơn của gói có kỳ quá hạn đã qua 7 ngày ân hạn. */
    public static final String PAYMENT_OVERDUE = "PAYMENT_OVERDUE";
    /** CHK-04: hồ sơ khách bị chặn vào cửa. */
    public static final String ACCESS_RESTRICTED = "ACCESS_RESTRICTED";
    /** CHK-10: có lịch PT nhưng ngoài khung từ 30 phút trước giờ bắt đầu tới hết giờ kết thúc. */
    public static final String NO_BOOKING_IN_WINDOW = "NO_BOOKING_IN_WINDOW";
    /** CHK-05: quét lại trong 30 phút — báo, không tạo lượt, không phải lượt bị từ chối. */
    public static final String DUPLICATE_CHECKIN = "DUPLICATE_CHECKIN";
}
