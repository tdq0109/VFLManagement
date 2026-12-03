package vn.vfl.crm.security.authorization;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Mã quyền theo SRS v1.0 mục 8.2 và bảng tương đương với mã cũ (GĐ 1, 13/10/2026).
 *
 * <h3>Vì sao có lớp này</h3>
 *
 * V30 thêm mã SRS vào danh mục; {@code tools/srs_vai_tro_quyen.sql} cấp chúng cho vai trò. Service
 * được đổi DẦN sang kiểm mã SRS. Trong lúc đổi, một DB chưa chạy script dữ liệu (Supabase, một
 * tenant mới tạo từ công ty mẫu cũ...) chỉ có mã cũ — kiểm thẳng mã SRS ở đó sẽ khoá người dùng
 * khỏi việc họ đang làm được.
 *
 * {@link #moRong(Collection)} chặn điều đó: vai trò giữ mã cũ được coi như giữ luôn các mã SRS
 * thay thế nó. Áp ở HAI chỗ dựng tập quyền — {@code AuthService} (tập phẳng trong JWT, cho
 * {@code hasAuthority} và {@code TenantContext.hasPermission}) và
 * {@link PermissionEvaluator} (tập theo vai trò, cho kiểm theo CLB) — nên mọi lối kiểm đều thấy
 * cùng một kết quả.
 *
 * <h3>Chiều duy nhất: cũ → SRS</h3>
 *
 * Giữ mã SRS KHÔNG cho mã cũ. Vai trò mới (Lễ tân, Thu ngân...) chỉ làm được việc mà service đã
 * đổi sang mã SRS, cộng các mã cầu nối script dữ liệu cấp tường minh. Như vậy mã SRS hẹp (vd.
 * {@code APPOINTMENT_MANAGE}) không bao giờ mở ra quyền rộng của mã cũ ({@code CRM_WRITE}).
 *
 * <h3>Bảng tương đương</h3>
 *
 * Bằng đúng phần 2a của {@code tools/srs_vai_tro_quyen.sql}, đã đóng bắc cầu (ORDER_CREATE và
 * PRODUCT_MANAGE vừa là mã cũ vừa là mã SRS). Mã bị TÁCH nhận đủ các mã con: giữ nguyên hành vi
 * hôm nay; thu hẹp là việc làm sau, có chủ ý, bằng dữ liệu.
 *
 * <p>Cố ý KHÔNG có {@code ACCOUNT_MANAGE → USER_ROLE_MANAGE}: mở tài khoản và gán vai trò được tách
 * riêng để chống leo thang quyền (V10). Chỉ {@code ACCOUNT_ROLE_ASSIGN} tương đương.
 *
 * <p>Gỡ lớp này ở bước 6 của lộ trình, khi mọi service đã kiểm mã SRS và mọi DB đã chạy script.
 */
public final class MaQuyenSrs {

    private MaQuyenSrs() {
    }

    // ───────────────────────────── Mã SRS đang được service kiểm
    public static final String CLUB_MANAGE = "CLUB_MANAGE";
    public static final String SETTINGS_MANAGE = "SETTINGS_MANAGE";
    public static final String PRODUCT_MANAGE = "PRODUCT_MANAGE";
    public static final String LEAD_WORK = "LEAD_WORK";
    public static final String VOUCHER_MANAGE = "VOUCHER_MANAGE";
    public static final String VOUCHER_APPLY = "VOUCHER_APPLY";
    public static final String PACKAGE_CHANGE_REQUEST = "PACKAGE_CHANGE_REQUEST";
    public static final String PACKAGE_CHANGE_APPROVE = "PACKAGE_CHANGE_APPROVE";
    public static final String PACKAGE_CHANGE_APPLY = "PACKAGE_CHANGE_APPLY";
    /** V67: tự duyệt yêu cầu thay đổi gói do chính mình gửi. */
    public static final String PACKAGE_CHANGE_SELF_APPROVE = "PACKAGE_CHANGE_SELF_APPROVE";
    public static final String CHECKIN_PERFORM = "CHECKIN_PERFORM";
    /** CHK-07: cho vào cửa ngoại lệ (Quản lý CLB). Danh mục: V30. */
    public static final String CHECKIN_OVERRIDE = "CHECKIN_OVERRIDE";
    public static final String BOOKING_VIEW = "BOOKING_VIEW";
    public static final String BOOKING_CREATE = "BOOKING_CREATE";
    public static final String BOOKING_CONFIRM = "BOOKING_CONFIRM";
    public static final String BOOKING_RESCHEDULE = "BOOKING_RESCHEDULE";
    public static final String BOOKING_CANCEL = "BOOKING_CANCEL";
    public static final String PT_SESSION_OVERRIDE = "PT_SESSION_OVERRIDE";
    public static final String PT_SCHEDULE_MANAGE = "PT_SCHEDULE_MANAGE";
    public static final String STAFF_MANAGE = "STAFF_MANAGE";
    public static final String REPORT_SALES = "REPORT_SALES";
    public static final String CUSTOMER_NAME_EDIT_APPROVE = "CUSTOMER_NAME_EDIT_APPROVE";
    public static final String CUSTOMER_DEACTIVATE = "CUSTOMER_DEACTIVATE";
    public static final String CUSTOMER_SEARCH = "CUSTOMER_SEARCH";

    // ───────────────────────────── Đợt C (Tiền, 16/10/2026) — mã service đợt C kiểm
    /** ORD-01: nhập giảm tay; trong hạn mức RV-T25 của vai trò thì áp ngay. Danh mục: V35. */
    public static final String DISCOUNT_MANUAL = "DISCOUNT_MANUAL";
    /** ORD-01: duyệt giảm tay vượt hạn mức Sale, tới 15% (Quản lý CLB). Danh mục: V35. */
    public static final String DISCOUNT_APPROVE_L1 = "DISCOUNT_APPROVE_L1";
    /** ORD-01: duyệt giảm tay trên 15%, tới trần 30% (Ban điều hành). Danh mục: V35. */
    public static final String DISCOUNT_APPROVE_L2 = "DISCOUNT_APPROVE_L2";
    /** ORD-03: huỷ đơn nháp (người lập). */
    public static final String ORDER_CANCEL_DRAFT = "ORDER_CANCEL_DRAFT";
    /** ORD-03: huỷ đơn đã chốt chưa thu — Quản lý CLB, bắt buộc lý do. */
    public static final String ORDER_CANCEL_CONFIRMED = "ORDER_CANCEL_CONFIRMED";
    /** PAY-08: in / in lại biên nhận. */
    public static final String RECEIPT_PRINT = "RECEIPT_PRINT";
    /** PAY-03/04: ghi khoản thu. */
    public static final String PAYMENT_COLLECT = "PAYMENT_COLLECT";
    /** PAY-07/PAY-19: kế toán xác nhận khoản thu. */
    public static final String PAYMENT_CONFIRM = "PAYMENT_CONFIRM";
    /** PAY-09: lập yêu cầu hoàn (Quản lý CLB). */
    public static final String REFUND_REQUEST = "REFUND_REQUEST";
    /** PAY-09: Kế toán trưởng duyệt hoàn. */
    public static final String REFUND_APPROVE = "REFUND_APPROVE";
    /** PAY-09: Ban điều hành duyệt hoàn trên ngưỡng RV-T26b. */
    public static final String REFUND_APPROVE_EXEC = "REFUND_APPROVE_EXEC";
    /** PAY-09: chi tiền hoàn (Thu ngân, Kế toán). */
    public static final String REFUND_PAY = "REFUND_PAY";
    /** MEM-06: mở lại gói tạm khoá sớm. */
    public static final String PACKAGE_RESUME = "PACKAGE_RESUME";
    /** V60: máy khuôn mặt — khai báo máy, xem nhật ký, xử lý lại sự kiện. */
    public static final String FACE_DEVICE_MANAGE = "FACE_DEVICE_MANAGE";
    /** V60: máy khuôn mặt — ghép người trên máy với khách / nhân viên. */
    public static final String FACE_PERSON_MAP = "FACE_PERSON_MAP";

    // ───────────────────────────── SRS Nhân sự v1.1 (UC-NS-25), danh mục và cấp mặc định: V68
    /** Xem danh sách, hồ sơ nhân viên trong phạm vi CLB. */
    public static final String HR_VIEW = "HR_VIEW";
    /**
     * Derived at sign-in, never granted to a role: the account's employee is the direct manager of at least one
     * employee's primary position. Opens the employee screen limited to those direct reports (list, profile,
     * their leave requests to approve). Holders of {@link #HR_VIEW} keep their club-wide scope.
     */
    public static final String HR_TEAM_VIEW = "HR_TEAM_VIEW";
    /** Thêm, sửa hồ sơ nhân viên (mã cũ HR_MANAGE vẫn tương đương STAFF_MANAGE). */
    public static final String HR_MANAGE = "HR_MANAGE";
    /** Sửa tham số nhân sự. */
    public static final String HR_SETTINGS = "HR_SETTINGS";
    /** Xem bản rõ CCCD / số tài khoản (BR-NS-21). */
    public static final String HR_PII_VIEW = "HR_PII_VIEW";
    /** Xem bảng lương, thu nhập của nhân viên trong phạm vi. */
    public static final String PAYROLL_VIEW = "PAYROLL_VIEW";
    /** Duyệt kỳ lương, soạn phiếu lương. */
    public static final String PAYROLL_APPROVE = "PAYROLL_APPROVE";
    /** Phát hành phiếu lương. */
    public static final String PAYROLL_ISSUE = "PAYROLL_ISSUE";
    /** Attendance: shift monitor, punch log, punching for staff at the desk (UC-NS-08, UC-NS-27). */
    public static final String ATTENDANCE_MANAGE = "ATTENDANCE_MANAGE";

    /**
     * Mọi mã ở trên, viết dạng chuỗi. Tên bắt đầu bằng QUYEN để
     * {@code SchemaConformanceIT.moiMaQuyenDangDoiDeuCoTrongCatalog} quét được: một mã SRS service
     * đòi mà V30 chưa khai sẽ làm bài test đỏ. {@code MaQuyenSrsTest} giữ danh sách này đủ.
     */
    static final List<String> QUYEN_DANG_KIEM = List.of(
            "CLUB_MANAGE", "SETTINGS_MANAGE", "PRODUCT_MANAGE", "LEAD_WORK", "VOUCHER_MANAGE",
            "VOUCHER_APPLY", "PACKAGE_CHANGE_REQUEST", "PACKAGE_CHANGE_APPROVE", "PACKAGE_CHANGE_APPLY",
            "PACKAGE_CHANGE_SELF_APPROVE",
            "CHECKIN_PERFORM", "BOOKING_VIEW", "BOOKING_CREATE", "BOOKING_CONFIRM", "BOOKING_RESCHEDULE",
            "BOOKING_CANCEL", "PT_SESSION_OVERRIDE", "PT_SCHEDULE_MANAGE", "STAFF_MANAGE", "REPORT_SALES",
            "CUSTOMER_NAME_EDIT_APPROVE", "CUSTOMER_DEACTIVATE", "CUSTOMER_SEARCH",
            // Đợt C
            "DISCOUNT_MANUAL", "DISCOUNT_APPROVE_L1", "DISCOUNT_APPROVE_L2", "ORDER_CANCEL_DRAFT",
            "ORDER_CANCEL_CONFIRMED", "RECEIPT_PRINT", "PAYMENT_COLLECT", "PAYMENT_CONFIRM", "REFUND_REQUEST",
            "REFUND_APPROVE", "REFUND_APPROVE_EXEC", "REFUND_PAY", "PACKAGE_RESUME",
            // Đợt D
            "CHECKIN_OVERRIDE",
            // V60 — máy khuôn mặt
            "FACE_DEVICE_MANAGE", "FACE_PERSON_MAP",
            // V68 — Nhân sự
            "HR_VIEW", "HR_TEAM_VIEW", "HR_MANAGE", "HR_SETTINGS", "HR_PII_VIEW", "PAYROLL_VIEW", "PAYROLL_APPROVE", "PAYROLL_ISSUE",
            "ATTENDANCE_MANAGE");

    /** Mã cũ → các mã SRS thay thế nó (đã đóng bắc cầu). */
    static final Map<String, Set<String>> CU_SANG_SRS = Map.ofEntries(
            Map.entry("ACCESS_CHECKIN", Set.of("BOOKING_CANCEL", "BOOKING_CONFIRM", "BOOKING_CREATE", "BOOKING_RESCHEDULE", "CHECKIN_PERFORM")),
            Map.entry("ACCOUNT_ROLE_ASSIGN", Set.of("USER_ROLE_MANAGE")),
            Map.entry("BRANCH_MANAGE", Set.of("CLUB_MANAGE")),
            Map.entry("CATALOG_MANAGE", Set.of("PRICE_MANAGE", "PRODUCT_MANAGE", "VOUCHER_MANAGE")),
            Map.entry("CONTRACT_CONFIRM", Set.of("ORDER_CONFIRM")),
            Map.entry("CONTRACT_CREATE", Set.of("CONTRACT_MANAGE", "ORDER_CANCEL_DRAFT", "ORDER_CREATE", "VOUCHER_APPLY")),
            /* Đợt C (họp 15/10 sửa QĐ2): giảm tay quay lại theo hạn mức — mã cũ tương đương mã SRS. */
            Map.entry("CONTRACT_DISCOUNT_MANUAL", Set.of("DISCOUNT_MANUAL")),
            Map.entry("CRM_WRITE", Set.of("APPOINTMENT_MANAGE", "LEAD_WORK", "TRIAL_CREATE", "VISIT_RECORD")),
            Map.entry("CUSTOMER_LOOKUP", Set.of("CUSTOMER_SEARCH")),
            Map.entry("CUSTOMER_READ", Set.of("CUSTOMER_VIEW_FULL")),
            Map.entry("CUSTOMER_WRITE", Set.of("CUSTOMER_EDIT")),
            Map.entry("CUSTOMER_WRITE_ASSIGNED", Set.of("CUSTOMER_EDIT")),
            Map.entry("EMPLOYEE_MANAGE", Set.of("STAFF_MANAGE")),
            Map.entry("FINANCE_WRITE", Set.of("PAYMENT_COLLECT", "PAYMENT_VOID_REQUEST", "REFUND_PAY", "REFUND_REQUEST")),
            Map.entry("HR_MANAGE", Set.of("STAFF_MANAGE")),
            Map.entry("MEMBERSHIP_CHANGE_APPLY", Set.of("PACKAGE_CHANGE_APPLY")),
            Map.entry("MEMBERSHIP_CHANGE_APPROVE", Set.of("PACKAGE_CHANGE_APPROVE", "PACKAGE_EXTEND_APPROVE")),
            Map.entry("MEMBERSHIP_USAGE_ADJUST", Set.of("PT_SESSION_ADJUST_REQUEST")),
            Map.entry("MEMBER_CONTACT_READ", Set.of("CUSTOMER_VIEW_FULL")),
            Map.entry("MEMBER_FINANCE_READ", Set.of("REPORT_FINANCE")),
            Map.entry("MEMBER_MANAGE", Set.of("BOOKING_CANCEL", "BOOKING_CONFIRM", "BOOKING_CREATE", "BOOKING_RESCHEDULE", "PACKAGE_CHANGE_REQUEST", "PACKAGE_RESUME", "PT_ASSIGN")),
            Map.entry("MEMBER_VIEW", Set.of("BOOKING_VIEW")),
            Map.entry("ORDER_CREATE", Set.of("VOUCHER_APPLY")),
            Map.entry("PAYMENT_CONFIRM", Set.of("PAYMENT_CONFIRM_CASH")),
            Map.entry("POS_OPERATE", Set.of("SHIFT_OPEN_CLOSE", "VOUCHER_APPLY")),
            Map.entry("PRODUCT_MANAGE", Set.of("PRICE_MANAGE", "VOUCHER_MANAGE")),
            Map.entry("RECONCILIATION_VIEW", Set.of("REPORT_FINANCE")),
            Map.entry("REPORT_VIEW", Set.of("REPORT_SALES")),
            Map.entry("SALES_WRITE", Set.of("ORDER_CONFIRM", "ORDER_CREATE", "VOUCHER_APPLY")));

    /**
     * Tập quyền đã cộng các mã SRS tương đương. Không sửa tập đầu vào; trả tập mới, giữ thứ tự
     * (mã gốc trước, mã suy ra sau) để JWT và log đọc được.
     */
    /**
     * Mã SRS {@code ma} cùng mọi mã CŨ được coi là giữ nó (chiều ngược của {@link #moRong}). Dùng khi
     * cần tìm NGƯỜI giữ một quyền bằng SQL — vd gửi thông báo "yêu cầu chờ duyệt" (SYS-05).
     */
    public static Set<String> maTuongDuong(String ma) {
        Set<String> ra = new LinkedHashSet<>();
        ra.add(ma);
        CU_SANG_SRS.forEach((cu, srs) -> {
            if (srs.contains(ma)) ra.add(cu);
        });
        return ra;
    }

    public static Set<String> moRong(Collection<String> maQuyen) {
        Set<String> ra = new LinkedHashSet<>(maQuyen);
        for (String ma : maQuyen) {
            Set<String> them = CU_SANG_SRS.get(ma);
            if (them != null) {
                ra.addAll(them);
            }
        }
        return ra;
    }
}
