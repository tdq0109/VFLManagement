package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.hr.HrParameterViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HR parameters with effective dates and an optional club scope (HR SRS v1.1, UC-NS-05; table hr_parameters
 * from V68, append-only).
 *
 * <p>The value on a day = the club's row with the latest {@code valid_from} not after that day, else the
 * company-wide row, else the SRS default (section 4.2 c). Rows are never updated: a change is a new row with a
 * start date from today on, so closed payroll periods keep the value they were computed with.
 *
 * <p>Only numeric parameters are editable for now. Insurance rates stay fixed by law in {@link HrCaiDatService};
 * default class rates by rank stay in the existing HR settings; public holidays come with the timesheet work.
 */
@Service
@RequiredArgsConstructor
public class HrParameterService {

    /** One editable parameter: SRS key, screen group, unit, allowed range and SRS default. */
    public record Definition(String key, String group, String unit, double min, double max, double defaultValue,
                             String jsonField) {}

    public static final String OFF_REGISTER_DEADLINE = "off_register_deadline";
    public static final String ANNUAL_LEAVE_DAYS = "annual_leave_days";
    public static final String LONG_LEAVE_DAYS = "long_leave_days";
    public static final String LONG_LEAVE_NOTICE_DAYS = "long_leave_notice_days";
    public static final String STANDARD_DAYS_DEFAULT = "standard_days_default";
    public static final String ATTENDANCE_EARLY_MINUTES = "attendance_early_minutes";
    public static final String ATTENDANCE_LATE_MINUTES = "attendance_late_minutes";

    static final Map<String, Definition> CATALOG = new LinkedHashMap<>();

    static {
        // off_register_deadline is {"dow": n} in the SRS: day of week (1 = Monday … 7 = Sunday) of the week
        // before by which next week's day off must be registered.
        add(new Definition(OFF_REGISTER_DEADLINE, "leave", "weekday", 1, 7, 5, "dow"));
        add(new Definition(ANNUAL_LEAVE_DAYS, "leave", "days", 0, 30, 12, null));
        add(new Definition(LONG_LEAVE_DAYS, "leave", "days", 1, 30, 3, null));
        add(new Definition(LONG_LEAVE_NOTICE_DAYS, "leave", "days", 0, 90, 30, null));
        add(new Definition(STANDARD_DAYS_DEFAULT, "payroll", "days", 1, 31, 26, null));
        add(new Definition(ATTENDANCE_EARLY_MINUTES, "attendance", "minutes", 0, 240, 30, null));
        add(new Definition(ATTENDANCE_LATE_MINUTES, "attendance", "minutes", 0, 720, 240, null));
        add(new Definition("adjust_approval_threshold", "payroll", "vnd", 0, 1_000_000_000, 2_000_000, null));
        add(new Definition("comp_terms_approval_threshold", "payroll", "ratio", 0, 1, 0.2, null));
        add(new Definition("pt_session_value_approval_threshold", "payroll", "ratio", 0, 1, 0.2, null));
        add(new Definition("payslip_view_after_offboarding_days", "payroll", "days", 0, 365, 60, null));
    }

    private static void add(Definition d) {
        CATALOG.put(d.key(), d);
    }

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final AuditService audit;

    /* ════════════════════════ Read (for other services) ════════════════════════ */

    /** Value of {@code key} on {@code day} for a club ({@code branchId} null = company-wide). */
    public double number(long tenantId, Long branchId, String key, LocalDate day) {
        Definition d = definition(key);
        Row r = rowAt(tenantId, branchId, d, day, true);
        return r == null ? d.defaultValue() : r.value();
    }

    public int integer(long tenantId, Long branchId, String key, LocalDate day) {
        return (int) Math.round(number(tenantId, branchId, key, day));
    }

    /* ════════════════════════ Screen ════════════════════════ */

    @Transactional(readOnly = true)
    public HrParameterViews.ParameterList list(String locationId) {
        TenantUserPrincipal p = principal();
        boolean canRead = TenantContext.hasPermission(MaQuyenSrs.HR_VIEW)
                || TenantContext.hasPermission(MaQuyenSrs.HR_SETTINGS);
        if (!canRead) throw new ProblemException(403, "Bạn chưa có quyền xem tham số nhân sự.");
        Long branchId = branchOrNull(p.getActiveTenantId(), locationId);
        LocalDate today = LocalDate.now(VN);
        List<HrParameterViews.Parameter> items = new ArrayList<>();
        for (Definition d : CATALOG.values()) {
            Row club = branchId == null ? null : rowAt(p.getActiveTenantId(), branchId, d, today, false);
            Row company = club != null ? null : rowAt(p.getActiveTenantId(), null, d, today, false);
            Row inForce = club != null ? club : company;
            String source = club != null ? "club" : company != null ? "company" : "default";
            Row next = nextRow(p.getActiveTenantId(), branchId, d, today);
            items.add(new HrParameterViews.Parameter(d.key(), d.group(), d.unit(), d.min(), d.max(), d.defaultValue(),
                    inForce == null ? d.defaultValue() : inForce.value(), source,
                    inForce == null ? null : inForce.validFrom().toString(),
                    next == null ? null : new HrParameterViews.Version(next.value(), next.validFrom().toString())));
        }
        return new HrParameterViews.ParameterList(branchId == null ? null : String.valueOf(branchId), items,
                canEdit(p, branchId));
    }

    @Transactional
    public HrParameterViews.ParameterList save(HrParameterViews.NewVersion in) {
        TenantUserPrincipal p = principal();
        if (in == null) throw ProblemException.badRequest("Thiếu tham số.");
        long tenantId = p.getActiveTenantId();
        Long branchId = branchOrNull(tenantId, in.locationId());
        if (!canEdit(p, branchId)) {
            throw new ProblemException(403, "Bạn chưa có quyền sửa tham số nhân sự (HR_SETTINGS).");
        }
        Definition d = CATALOG.get(in.key());
        if (d == null) throw ProblemException.field(400, "Tham số không có.", "key", "Chọn một tham số.");
        Double v = in.value();
        if (v == null || v.isNaN() || v < d.min() || v > d.max()) {
            throw ProblemException.field(400, "Giá trị ngoài miền cho phép.", "value",
                    "Từ " + plain(d.min()) + " tới " + plain(d.max()) + ".");
        }
        if (("days".equals(d.unit()) || "weekday".equals(d.unit()) || "minutes".equals(d.unit())) && v != Math.rint(v)) {
            throw ProblemException.field(400, "Nhập số nguyên.", "value", "Nhập số nguyên.");
        }
        LocalDate today = LocalDate.now(VN);
        LocalDate from;
        try {
            from = in.validFrom() == null || in.validFrom().isBlank() ? today : LocalDate.parse(in.validFrom().trim());
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", "validFrom", "Ngày dạng yyyy-MM-dd.");
        }
        if (from.isBefore(today)) {
            throw ProblemException.field(400, "Không đặt tham số lùi ngày.", "validFrom",
                    "Chọn từ hôm nay trở đi: kỳ đã tính giữ giá trị cũ.");
        }
        boolean exists = !em.createNativeQuery("""
                        select 1 from hr_parameters
                         where tenant_id = :t and param_key = :k and valid_from = :d
                           and branch_id is not distinct from cast(:b as bigint)""")
                .setParameter("t", tenantId).setParameter("k", d.key()).setParameter("d", from)
                .setParameter("b", branchId).getResultList().isEmpty();
        if (exists) {
            throw ProblemException.field(409, "Đã có phiên bản bắt đầu ngày này.", "validFrom",
                    "Chọn ngày khác: tham số chỉ thêm phiên bản mới, không sửa.");
        }
        String json = d.jsonField() == null ? plain(v) : "{\"" + d.jsonField() + "\": " + plain(v) + "}";
        long id = ((Number) em.createNativeQuery("""
                        insert into hr_parameters (tenant_id, branch_id, param_key, param_value, valid_from, created_by)
                        values (:t, cast(:b as bigint), :k, cast(:v as jsonb), :d, :u)
                        returning id""")
                .setParameter("t", tenantId).setParameter("b", branchId).setParameter("k", d.key())
                .setParameter("v", json).setParameter("d", from).setParameter("u", p.getUserId())
                .getSingleResult()).longValue();
        audit.log("HrParameter", id, "SET_HR_PARAMETER", null,
                Map.of("key", d.key(), "value", v, "validFrom", from.toString()), branchId);
        return list(branchId == null ? null : String.valueOf(branchId));
    }

    /* ════════════════════════ Helpers ════════════════════════ */

    private record Row(double value, LocalDate validFrom) {}

    /** Row in force on {@code day}; {@code fallBackToCompany} = also consider the company row for a club. */
    private Row rowAt(long tenantId, Long branchId, Definition d, LocalDate day, boolean fallBackToCompany) {
        String scope = branchId == null ? "branch_id is null"
                : fallBackToCompany ? "(branch_id = :b or branch_id is null)" : "branch_id = :b";
        var q = em.createNativeQuery("select " + valueExpr(d) + ", valid_from from hr_parameters "
                + "where tenant_id = :t and param_key = :k and valid_from <= :d and " + scope
                + " order by branch_id nulls last, valid_from desc limit 1");
        q.setParameter("t", tenantId).setParameter("k", d.key()).setParameter("d", day);
        if (branchId != null) q.setParameter("b", branchId);
        return first(q.getResultList());
    }

    private Row nextRow(long tenantId, Long branchId, Definition d, LocalDate today) {
        var q = em.createNativeQuery("select " + valueExpr(d) + ", valid_from from hr_parameters "
                + "where tenant_id = :t and param_key = :k and valid_from > :d and "
                + (branchId == null ? "branch_id is null" : "branch_id = :b") + " order by valid_from limit 1");
        q.setParameter("t", tenantId).setParameter("k", d.key()).setParameter("d", today);
        if (branchId != null) q.setParameter("b", branchId);
        return first(q.getResultList());
    }

    private static String valueExpr(Definition d) {
        return d.jsonField() == null ? "param_value #>> '{}'" : "param_value ->> '" + d.jsonField() + "'";
    }

    private static Row first(List<?> rows) {
        for (Object o : rows) {
            Object[] r = (Object[]) o;
            if (r[0] == null) continue;
            try {
                LocalDate from = r[1] instanceof java.sql.Date sd ? sd.toLocalDate() : LocalDate.parse(r[1].toString());
                return new Row(Double.parseDouble(r[0].toString()), from);
            } catch (RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    private boolean canEdit(TenantUserPrincipal p, Long branchId) {
        if (branchId == null) return TenantContext.hasPermission(MaQuyenSrs.HR_SETTINGS);
        boolean atClub = permissionEvaluator.hasPermission(p, MaQuyenSrs.HR_SETTINGS, branchId);
        return atClub;
    }

    private Long branchOrNull(long tenantId, String locationId) {
        if (locationId == null || locationId.isBlank()) return null;
        long id;
        try {
            id = Long.parseLong(locationId.trim());
        } catch (NumberFormatException e) {
            throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "Chọn CLB.");
        }
        boolean found = !em.createNativeQuery("select 1 from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", id).getResultList().isEmpty();
        if (!found) throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "Chọn CLB.");
        return id;
    }

    private static Definition definition(String key) {
        Definition d = CATALOG.get(key);
        if (d == null) throw new IllegalArgumentException("Unknown HR parameter " + key);
        return d;
    }

    private static TenantUserPrincipal principal() {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        return p;
    }

    private static String plain(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
