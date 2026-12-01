package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.hr.EmployeeHrViews;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pay terms by effective date (HR SRS v1.1, UC-NS-04, BR-NS-03 / BR-NS-04; columns from V66).
 *
 * <ul>
 *   <li>Two pay bases, both paid by workdays: {@code monthly} = fixed salary (Lương cứng), {@code daily} = pay per
 *       workday (Lương theo công). {@code hourly} stays allowed by the old CHECK but cannot be chosen.</li>
 *   <li>Every change is a new row; the previous row ends the day before. A start date before the latest row is
 *       refused (no backdating, no overlap); the same date as the latest row corrects that row.</li>
 *   <li>A start date inside a closed payroll period is refused (PERIOD_CLOSED).</li>
 *   <li>Teaching rates (PT per session or % of the session value, class rate) live here from now on
 *       (moved out of Pro Skill; the suggested payroll reads the class rate from here first).</li>
 *   <li>Who: view = BangLuongService view rule (self, or PAYROLL_VIEW above the employee); edit = HR_MANAGE +
 *       PAYROLL_VIEW above the employee. Director approval above a threshold is not built yet (UC-NS-04 step 5).</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class EmployeePayTermService {

    static final Set<String> PAY_BASES = Set.of("monthly", "daily");
    static final Set<String> EMPLOYMENT_TYPES = Set.of("official", "probation", "part_time", "collaborator");
    static final Set<String> PT_RATE_MODES = Set.of("fixed", "percent");
    static final long MAX_AMOUNT = 10_000_000_000L;
    static final String POLICY = "vfl_v2";

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final NhanVienService employees;
    private final AuditService audit;

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public EmployeeHrViews.PayTermList list(String employeeId) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo h = employees.tai(c, employeeId);
        if (!NhanVienService.xemDuocLuong(c, h)) {
            throw new ProblemException(403, "Bạn không xem được lương của người này.");
        }
        return view(c, h);
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public EmployeeHrViews.PayTermList add(String employeeId, EmployeeHrViews.NewPayTerm in) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo h = employees.tai(c, employeeId);
        if (!BangLuongService.suaLuongDuoc(c, h)) {
            throw new ProblemException(403, "Chỉ người có quyền sửa hồ sơ và xem lương, cấp cao hơn, mới đặt được lương.");
        }
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin điều khoản lương.");
        ProblemException.Errors err = new ProblemException.Errors();
        LocalDate from = parseDate(in.validFrom(), LocalDate.now(VN));
        String payBasis = in.payBasis() == null ? null : in.payBasis().trim();
        if (!PAY_BASES.contains(payBasis)) err.add("payBasis", "Chọn Lương cứng hoặc Lương theo công.");
        String type = in.employmentType() == null || in.employmentType().isBlank() ? "official" : in.employmentType().trim();
        if (!EMPLOYMENT_TYPES.contains(type)) err.add("employmentType", "Loại hợp đồng không hợp lệ.");
        amount(err, "baseAmount", in.baseAmount(), true);
        amount(err, "insuranceBase", in.insuranceBase(), false);
        if (in.standardDays() != null && (in.standardDays() <= 0 || in.standardDays() > 31)) {
            err.add("standardDays", "Công chuẩn từ 1 tới 31 ngày.");
        }
        String ptMode = in.ptRateMode() == null || in.ptRateMode().isBlank() ? null : in.ptRateMode().trim();
        if (ptMode != null && !PT_RATE_MODES.contains(ptMode)) err.add("ptRateMode", "Chọn đơn giá hoặc % giá trị buổi.");
        if ("fixed".equals(ptMode) && in.ptSessionRate() == null) err.add("ptSessionRate", "Nhập đơn giá một buổi PT.");
        if ("percent".equals(ptMode) && in.ptSessionPercent() == null) err.add("ptSessionPercent", "Nhập % giá trị buổi.");
        amount(err, "ptSessionRate", in.ptSessionRate(), false);
        if (in.ptSessionPercent() != null && (in.ptSessionPercent() < 0 || in.ptSessionPercent() > 1)) {
            err.add("ptSessionPercent", "% giá trị buổi từ 0 tới 100.");
        }
        amount(err, "classRate", in.classRate(), false);
        err.throwIfAny("Điều khoản lương chưa hợp lệ.");

        long empId = h.e().getId();
        if (closedPeriod(c.tenantId(), from)) {
            throw new ProblemException(409, "Ngày hiệu lực rơi vào kỳ lương đã chốt.",
                    Map.of("validFrom", List.of("Chọn ngày sau kỳ lương đã chốt.")), "PERIOD_CLOSED");
        }
        List<?> latest = em.createNativeQuery("""
                        select id, valid_from from compensation_terms
                         where tenant_id = :t and employee_id = :e order by valid_from desc, id desc limit 1""")
                .setParameter("t", c.tenantId()).setParameter("e", empId).getResultList();
        Long latestId = null;
        LocalDate latestFrom = null;
        if (!latest.isEmpty()) {
            Object[] r = (Object[]) latest.getFirst();
            latestId = ((Number) r[0]).longValue();
            latestFrom = date(r[1]);
            if (from.isBefore(latestFrom)) {
                throw ProblemException.field(400, "Mốc lương phải từ " + latestFrom + " trở đi.", "validFrom",
                        "Không sửa lùi mốc lương đã có.");
            }
        }

        Long ptRate = "fixed".equals(ptMode) ? in.ptSessionRate() : null;
        Double ptPercent = "percent".equals(ptMode) ? in.ptSessionPercent() : null;
        long termId;
        if (latestId != null && from.equals(latestFrom)) {
            termId = latestId;
            em.createNativeQuery("""
                            update compensation_terms
                               set valid_until = null, employment_type = :type, pay_basis = :basis, base_amount = :base,
                                   insurance_base = cast(:ins as numeric), standard_days = cast(:std as numeric),
                                   pt_rate_mode = cast(:mode as varchar), pt_session_rate = cast(:ptr as numeric),
                                   pt_session_percent = cast(:ptp as numeric), class_rate = cast(:cls as numeric),
                                   calculation_policy = :policy, updated_at = now()
                             where tenant_id = :t and id = :id""")
                    .setParameter("type", type).setParameter("basis", payBasis).setParameter("base", money(in.baseAmount()))
                    .setParameter("ins", money(in.insuranceBase())).setParameter("std", decimal(in.standardDays()))
                    .setParameter("mode", ptMode).setParameter("ptr", money(ptRate)).setParameter("ptp", decimal(ptPercent))
                    .setParameter("cls", money(in.classRate())).setParameter("policy", POLICY)
                    .setParameter("t", c.tenantId()).setParameter("id", termId).executeUpdate();
        } else {
            if (latestId != null) {
                em.createNativeQuery("""
                                update compensation_terms set valid_until = :until, updated_at = now()
                                 where tenant_id = :t and id = :id""")
                        .setParameter("until", from.minusDays(1)).setParameter("t", c.tenantId())
                        .setParameter("id", latestId).executeUpdate();
            }
            termId = ((Number) em.createNativeQuery("""
                            insert into compensation_terms (tenant_id, employee_id, valid_from, pay_basis, base_amount,
                                   employment_type, insurance_base, standard_days, pt_rate_mode, pt_session_rate,
                                   pt_session_percent, class_rate, calculation_policy)
                            values (:t, :e, :from, :basis, :base, :type, cast(:ins as numeric), cast(:std as numeric),
                                    cast(:mode as varchar), cast(:ptr as numeric), cast(:ptp as numeric),
                                    cast(:cls as numeric), :policy)
                            returning id""")
                    .setParameter("t", c.tenantId()).setParameter("e", empId).setParameter("from", from)
                    .setParameter("basis", payBasis).setParameter("base", money(in.baseAmount()))
                    .setParameter("type", type).setParameter("ins", money(in.insuranceBase()))
                    .setParameter("std", decimal(in.standardDays())).setParameter("mode", ptMode)
                    .setParameter("ptr", money(ptRate)).setParameter("ptp", decimal(ptPercent))
                    .setParameter("cls", money(in.classRate())).setParameter("policy", POLICY)
                    .getSingleResult()).longValue();
        }
        audit.log("CompensationTerm", termId, "SET_PAY_TERM", null, in, h.e().getHomeBranch().getId());
        return view(c, h);
    }

    private EmployeeHrViews.PayTermList view(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        LocalDate today = LocalDate.now(VN);
        List<?> rows = em.createNativeQuery("""
                        select id, valid_from, valid_until, employment_type, pay_basis, base_amount, insurance_base,
                               standard_days, pt_rate_mode, pt_session_rate, pt_session_percent, class_rate
                          from compensation_terms
                         where tenant_id = :t and employee_id = :e
                         order by valid_from desc, id desc limit 100""")
                .setParameter("t", c.tenantId()).setParameter("e", h.e().getId()).getResultList();
        List<EmployeeHrViews.PayTerm> items = new ArrayList<>();
        for (Object o : rows) {
            Object[] r = (Object[]) o;
            LocalDate from = date(r[1]);
            LocalDate until = date(r[2]);
            boolean current = !from.isAfter(today) && (until == null || !until.isBefore(today));
            items.add(new EmployeeHrViews.PayTerm(String.valueOf(((Number) r[0]).longValue()), from.toString(),
                    until == null ? null : until.toString(), (String) r[3], (String) r[4], lng(r[5]), lng(r[6]),
                    dbl(r[7]), (String) r[8], lng(r[9]), dbl(r[10]), lng(r[11]), current));
        }
        return new EmployeeHrViews.PayTermList(items, BangLuongService.suaLuongDuoc(c, h));
    }

    private boolean closedPeriod(long tenantId, LocalDate day) {
        return !em.createNativeQuery("""
                        select 1 from payroll_periods
                         where tenant_id = :t and status = 'closed' and starts_on <= :d and ends_on >= :d""")
                .setParameter("t", tenantId).setParameter("d", day).getResultList().isEmpty();
    }

    /* ════════════════════════ Helpers ════════════════════════ */

    private static void amount(ProblemException.Errors err, String field, Long value, boolean required) {
        if (value == null) {
            if (required) err.add(field, "Nhập số tiền.");
            return;
        }
        if (value < 0 || value > MAX_AMOUNT) err.add(field, "Số tiền từ 0 tới 10 tỷ.");
    }

    private static LocalDate parseDate(String text, LocalDate fallback) {
        if (text == null || text.isBlank()) return fallback;
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", "validFrom", "Ngày dạng yyyy-MM-dd.");
        }
    }

    private static BigDecimal money(Long v) {
        return v == null ? null : BigDecimal.valueOf(v);
    }

    private static BigDecimal decimal(Double v) {
        return v == null ? null : BigDecimal.valueOf(v);
    }

    private static Long lng(Object o) {
        return o == null ? null : ((Number) o).longValue();
    }

    private static Double dbl(Object o) {
        return o == null ? null : ((Number) o).doubleValue();
    }

    private static LocalDate date(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        return LocalDate.parse(o.toString());
    }
}
