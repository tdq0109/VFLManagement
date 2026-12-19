package vn.vfl.crm.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.vfl.crm.controller.admin.ClbController;
import vn.vfl.crm.controller.catalog.KhuyenMaiController;
import vn.vfl.crm.controller.catalog.SanPhamController;
import vn.vfl.crm.controller.catalog.VoucherController;
import vn.vfl.crm.controller.crm.LeadBaoCaoController;
import vn.vfl.crm.controller.crm.LeadFlowController;
import vn.vfl.crm.controller.crm.LeadHoSoController;
import vn.vfl.crm.controller.crm.LeadVanHanhController;
import vn.vfl.crm.controller.hr.AttendanceController;
import vn.vfl.crm.controller.hr.EmployeeHrController;
import vn.vfl.crm.controller.hr.HrParameterController;
import vn.vfl.crm.controller.hr.MeController;
import vn.vfl.crm.controller.hr.NhanSuController;
import vn.vfl.crm.controller.lichpt.LichPtController;
import vn.vfl.crm.controller.hr.NhanVienController;
import vn.vfl.crm.controller.quantri.TenantAdminController;
import vn.vfl.crm.controller.contractimport.ContractImportController;
import vn.vfl.crm.controller.push.PushController;
import vn.vfl.crm.controller.worklog.WorkLogController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Trả lỗi dạng ProblemDetails (application/problem+json) cho các controller
 * phục vụ frontend vfl-web. Ưu tiên cao hơn {@link GlobalExceptionHandler} nhưng
 * chỉ áp dụng cho các controller liệt kê ở {@code assignableTypes}.
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = {
        vn.vfl.crm.controller.desk.DeskController.class,
        vn.vfl.crm.controller.sales.DiscountLimitController.class,
        vn.vfl.crm.controller.membership.ContractStartController.class,
        vn.vfl.crm.controller.report.RoleReportController.class,
        LeadFlowController.class,
        LeadBaoCaoController.class,
        LeadHoSoController.class,
        LeadVanHanhController.class,
        LichPtController.class,
        ClbController.class,
        NhanVienController.class,
        NhanSuController.class,
        AttendanceController.class,
        EmployeeHrController.class,
        HrParameterController.class,
        MeController.class,
        WorkLogController.class,
        PushController.class,
        ContractImportController.class,
        vn.vfl.crm.controller.membership.PackageServiceController.class,
        TenantAdminController.class,
        vn.vfl.crm.controller.membership.BulkExtensionController.class,
        vn.vfl.crm.controller.lichpt.FocGrantController.class,
        /* ba controller dưới ném ProblemException từ trước nhưng chưa được gắn ở đây,
           nên lỗi nghiệp vụ của chúng rơi thành 500 — sửa kèm đợt 3 */
        SanPhamController.class,
        KhuyenMaiController.class,
        VoucherController.class,
        vn.vfl.crm.controller.ungdung.UngDungController.class})
public class ProblemDetailsHandler {

    private static final MediaType PROBLEM_JSON = MediaType.valueOf("application/problem+json");

    /** Tên unique index/constraint của DB → thông điệp cho người dùng. */
    private static final Map<String, String> CONSTRAINT_MESSAGES = Map.ofEntries(
            Map.entry("ux_customers_tenant_phone", "Số điện thoại đã thuộc khách khác."),
            Map.entry("ck_users_desk_no_employee", "Tài khoản quầy dùng chung nên không gắn với nhân viên."),
            Map.entry("ck_products_free_uses", "Số lần miễn phí dịch vụ phải từ 0 đến 99."),
            Map.entry("ux_orders_upgrade_fee_request", "Yêu cầu nâng cấp này đã có đơn phí nâng cấp."),
            Map.entry("uq_pt_session_reviews_booking", "Buổi này đã được xác nhận."),
            Map.entry("uq_bulk_extension_items", "Gói đã có trong lệnh gia hạn này."),
            Map.entry("ix_v2_035", "CCCD này đã thuộc hồ sơ khách khác."),
            Map.entry("ux_departments_name", "Bộ phận này đã có."),
            Map.entry("uq_attendance_punches_key", "Lượt chấm công này đã được ghi."),
            Map.entry("ck_branches_position", "Vị trí CLB không hợp lệ hoặc bán kính chấm công ngoài 20–5000 m."),
            Map.entry("ck_leave_requests_day_part", "Nghỉ nửa buổi chỉ chọn cho đơn một ngày (không áp cho OFF tuần)."),
            Map.entry("ux_class_registrations_buoi", "Hội viên đã đăng ký buổi này."),
            Map.entry("ck_class_series_cancel_cutoff", "Hạn tự huỷ từ 0 đến 168 giờ."),
            Map.entry("ck_ptbp_huy_muon", "Bật trừ buổi thì nhập hạn huỷ từ 1 phút đến 7 ngày."),
            Map.entry("ck_ptbp_session_rules", "Buổi ngắn nhất từ 15 đến 240 phút; khoảng nghỉ từ 0 đến 240 phút."),
            Map.entry("uq_class_booking_policies", "Cấu hình lớp nhóm của CLB này đã có."),
            Map.entry("ck_class_booking_policies", "Cấu hình lớp nhóm có giá trị ngoài khoảng cho phép."),
            Map.entry("ck_product_versions_activation_min", "Số tiền tối thiểu để kích hoạt từ 0 đến giá niêm yết."),
            Map.entry("ck_mcr_target_branch", "Phiếu chuyển chi nhánh phải chọn CLB đến."),
            Map.entry("ck_mcr_downgrade_target", "Phiếu hạ cấp phải chọn gói đến."),
            Map.entry("uq_kiosk_devices_code", "Mã thiết bị kiosk này đã có."),
            Map.entry("ukaye4nalvpsbxpjq0vt2ulaiqi", "Mã doanh nghiệp này đã có."),
            Map.entry("ck_tenants_code", "Mã doanh nghiệp chỉ gồm chữ in hoa, số, - hoặc _."),
            Map.entry("ux_staff_pro_skills", "Người này đã có hồ sơ Pro Skill."),
            Map.entry("uk2gwiuehrsiwv49iou2lp6ohor", "Người này đã có phiếu lương trong kỳ."),
            Map.entry("uk995i7395kpftdb70vcxjkryvn", "Đã có mốc lương cùng ngày."),
            Map.entry("ux_customers_tenant_facebook_psid", "Facebook đã thuộc khách khác."),
            Map.entry("ux_leads_one_open_per_customer", "Khách đang có lead mở cùng loại tại CLB này."),
            Map.entry("ux_leads_open_per_need", "Khách đang có lead mở cùng nhu cầu tại CLB này."),
            Map.entry("ux_bookings_lead_trial_session", "Lead đã có buổi tập thử với số thứ tự này."),
            Map.entry("ck_leads_stage", "Bước không hợp lệ."),
            Map.entry("uk2u0a4ecstqej75baypvu132qe", "Khách đã là hội viên."),
            Map.entry("ukexhy659kogli54ykh6bpt67qv", "Mã hội viên bị trùng, vui lòng thử lại."),
            Map.entry("ukboqobpvlyyrs1tam2ghqke28a", "Email đăng nhập đã có người dùng."),
            Map.entry("ukjh1g1l6vf9s93qghoipn51uo9", "Mã nhân viên bị trùng, vui lòng thử lại."),
            Map.entry("ux_kpi_targets_employee_metric_period", "Chỉ tiêu tháng này vừa được người khác đặt, vui lòng tải lại."),
            Map.entry("ukadbwgkpsson78e1jirex6rhos", "Nguồn này đã có chi tiết cùng mã.")
    );

    @ExceptionHandler(ProblemException.class)
    public ResponseEntity<Map<String, Object>> handleProblem(ProblemException ex) {
        ResponseEntity<Map<String, Object>> r = problem(ex.getStatus(), ex.getMessage(), ex.getErrors());
        /* Mã máy đọc được (vd. SCHEDULE_CONFLICT, INVALID_CLUB) — chỉ thêm khi lỗi có mã riêng. */
        if (ex.getCode() != null && r.getBody() != null) r.getBody().put("code", ex.getCode());
        return r;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.computeIfAbsent(fe.getField(), k -> new java.util.ArrayList<>())
                    .add(fe.getDefaultMessage());
        }
        return problem(400, "Thông tin chưa hợp lệ.", errors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadable(HttpMessageNotReadableException ex) {
        return problem(400, "Dữ liệu gửi lên không đọc được.", null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        return problem(403, "Bạn không có quyền thực hiện thao tác này.", null);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleIntegrity(DataIntegrityViolationException ex) {
        String raw = String.valueOf(ex.getMostSpecificCause().getMessage());
        for (Map.Entry<String, String> e : CONSTRAINT_MESSAGES.entrySet()) {
            if (raw.contains(e.getKey())) {
                return problem(409, e.getValue(), null);
            }
        }
        log.warn("Data integrity violation: {}", raw);
        return problem(409, "Dữ liệu vi phạm ràng buộc của hệ thống.", null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException ex) {
        return problem(400, ex.getMessage(), null);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalState(IllegalStateException ex) {
        return problem(409, ex.getMessage(), null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleOther(Exception ex) {
        log.error("Unhandled error in vfl-web API", ex);
        return problem(500, "Có lỗi xảy ra, vui lòng thử lại.", null);
    }

    private ResponseEntity<Map<String, Object>> problem(int status, String title,
                                                        Map<String, List<String>> errors) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("status", status);
        if (errors != null && !errors.isEmpty()) body.put("errors", errors);
        return ResponseEntity.status(status).contentType(PROBLEM_JSON).body(body);
    }
}
