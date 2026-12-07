package vn.vfl.crm.service.hr;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.hr.EmployeeHrViews;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Positions of an employee by club and date, with PT / teacher rank and a direct manager (HR SRS v1.1, UC-NS-03,
 * BR-NS-02; columns from V68).
 *
 * <ul>
 *   <li>Adding the same position at the same club ends the current one the day before the new start date
 *       (history is kept, never deleted). Same start date = correct that row.</li>
 *   <li>The direct manager must be an active employee of the tenant, not the employee, and must not create a
 *       manager loop.</li>
 *   <li>Exactly one active primary position per person: leave requests go to its manager. The first position
 *       becomes primary; ending the primary moves the flag to another active position.</li>
 *   <li>Who may edit: HR_MANAGE (or the old STAFF_MANAGE) with HR_MANAGE at the club of the position, and a
 *       strictly higher level than the employee (same anti-escalation rule as the rest of the HR screen).</li>
 *   <li>The account's club access is rebuilt from the active positions after every change.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class EmployeePositionService {

    /** Job role codes that carry a PT / class teacher rank. */
    static final Set<String> RANKED_ROLES = Set.of("PT", "GIAO_VIEN");
    static final Set<String> RANKS = Set.of("junior", "senior", "master");

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final NhanVienService employees;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService audit;

    private record Row(long id, long jobRoleId, long branchId, String rank, Long managerId, boolean primary,
                       LocalDate validFrom, LocalDate validTo) {}

    /* ════════════════════════ Read ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public EmployeeHrViews.PositionList list(String employeeId) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo h = employees.tai(c, employeeId);
        return view(c, h);
    }

    private EmployeeHrViews.PositionList view(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        LocalDate today = LocalDate.now(VN);
        List<?> rows = em.createNativeQuery("""
                        select j.id, j.job_role_id, r.code, r.name, j.branch_id, b.name, j.rank, j.manager_employee_id,
                               m.employee_code, m.full_name, j.is_primary, j.valid_from, j.valid_to
                          from employee_job_roles j
                          join job_roles r on r.tenant_id = j.tenant_id and r.id = j.job_role_id
                          join branches b on b.tenant_id = j.tenant_id and b.id = j.branch_id
                          left join employees m on m.tenant_id = j.tenant_id and m.id = j.manager_employee_id
                         where j.tenant_id = :t and j.employee_id = :e
                         order by (j.valid_to is null or j.valid_to >= :today) desc, j.is_primary desc,
                                  j.valid_from desc, j.id desc
                         limit 200""")
                .setParameter("t", c.tenantId()).setParameter("e", h.e().getId()).setParameter("today", today)
                .getResultList();
        List<EmployeeHrViews.Position> items = new ArrayList<>();
        for (Object o : rows) {
            Object[] r = (Object[]) o;
            LocalDate to = date(r[12]);
            items.add(new EmployeeHrViews.Position(str(r[0]), str(r[1]), (String) r[2], (String) r[3], str(r[4]),
                    (String) r[5], (String) r[6], str(r[7]), (String) r[8], (String) r[9], Boolean.TRUE.equals(r[10]),
                    String.valueOf(date(r[11])), to == null ? null : to.toString(), to == null || !to.isBefore(today)));
        }
        return new EmployeeHrViews.PositionList(items, canEdit(c, h));
    }

    /** People who can be picked as direct manager: active employees matching the search, not the employee. */
    @Transactional(readOnly = true)
    @PreAuthorize(NhanVienService.READ)
    public List<EmployeeHrViews.ManagerCandidate> managerCandidates(String employeeId, String search) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo h = employees.tai(c, employeeId);
        String q = search == null ? "" : search.trim().toLowerCase();
        List<?> rows = em.createNativeQuery("""
                        select id, employee_code, full_name from employees
                         where tenant_id = :t and id <> :e and employment_status <> 'terminated'
                           and (:q = '' or vfl_fold(full_name) like vfl_fold(:like) or lower(employee_code) like :like)
                         order by full_name, id limit 300""")
                .setParameter("t", c.tenantId()).setParameter("e", h.e().getId()).setParameter("q", q)
                .setParameter("like", "%" + q + "%").getResultList();
        List<EmployeeHrViews.ManagerCandidate> out = new ArrayList<>();
        for (Object o : rows) {
            Object[] r = (Object[]) o;
            out.add(new EmployeeHrViews.ManagerCandidate(str(r[0]), (String) r[1], (String) r[2]));
        }
        return out;
    }

    /* ════════════════════════ Write ════════════════════════ */

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public EmployeeHrViews.PositionList add(String employeeId, EmployeeHrViews.NewPosition in) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo h = employees.tai(c, employeeId);
        NhanVienService.caoHon(c, h, "Không đổi được vị trí của người ngang hoặc cao cấp hơn mình.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin vị trí.");
        long empId = h.e().getId();

        Object[] role = jobRole(c.tenantId(), in.jobRoleId());
        long roleId = ((Number) role[0]).longValue();
        Branch branch = employees.branch(c, in.locationId(), "locationId");
        requireClub(branch.getId());
        String rank = rank((String) role[1], in.rank());
        LocalDate from = parseDate(in.validFrom(), "validFrom", LocalDate.now(VN));
        Long managerId = manager(c.tenantId(), empId, in.managerId());

        Row same = activeRow(c.tenantId(), empId, roleId, branch.getId(), from);
        boolean hasPrimary = activePrimary(c.tenantId(), empId) != null;
        boolean primary = Boolean.TRUE.equals(in.primary()) || !hasPrimary || (same != null && same.primary());
        if (same != null && from.isBefore(same.validFrom())) {
            throw ProblemException.field(409, "Vị trí này tại CLB này đã có từ " + same.validFrom() + ".",
                    "validFrom", "Chọn ngày từ " + same.validFrom() + " trở đi.");
        }
        if (primary) clearPrimary(c.tenantId(), empId);
        long positionId;
        if (same != null && same.validFrom().equals(from)) {
            positionId = same.id();
            em.createNativeQuery("""
                            update employee_job_roles
                               set rank = cast(:rank as varchar), manager_employee_id = cast(:m as bigint),
                                   is_primary = :p, valid_to = null, updated_at = now()
                             where tenant_id = :t and id = :id""")
                    .setParameter("rank", rank).setParameter("m", managerId).setParameter("p", primary)
                    .setParameter("t", c.tenantId()).setParameter("id", positionId).executeUpdate();
        } else {
            if (same != null) close(c.tenantId(), same.id(), from.minusDays(1));
            positionId = ((Number) em.createNativeQuery("""
                            insert into employee_job_roles (tenant_id, employee_id, job_role_id, branch_id, rank,
                                   manager_employee_id, is_primary, valid_from)
                            values (:t, :e, :r, :b, cast(:rank as varchar), cast(:m as bigint), :p, :from)
                            returning id""")
                    .setParameter("t", c.tenantId()).setParameter("e", empId).setParameter("r", roleId)
                    .setParameter("b", branch.getId()).setParameter("rank", rank).setParameter("m", managerId)
                    .setParameter("p", primary).setParameter("from", from).getSingleResult()).longValue();
        }
        audit.log("EmployeeJobRole", positionId, "ADD_POSITION", same, in, branch.getId());
        return afterChange(c, employeeId);
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public EmployeeHrViews.PositionList change(String employeeId, String positionId,
                                               EmployeeHrViews.PositionChange in) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo h = employees.tai(c, employeeId);
        NhanVienService.caoHon(c, h, "Không đổi được vị trí của người ngang hoặc cao cấp hơn mình.");
        if (in == null) throw ProblemException.badRequest("Thiếu thông tin cần đổi.");
        long empId = h.e().getId();
        Row row = row(c.tenantId(), empId, positionId);
        requireClub(row.branchId());
        String roleCode = (String) jobRole(c.tenantId(), String.valueOf(row.jobRoleId()))[1];
        String rank = rank(roleCode, in.rank());
        Long managerId = manager(c.tenantId(), empId, in.managerId());
        boolean primary = Boolean.TRUE.equals(in.primary()) || row.primary();
        if (primary && !row.primary()) {
            if (row.validTo() != null) {
                throw ProblemException.field(409, "Vị trí đã kết thúc không làm vị trí chính được.", "primary",
                        "Chọn một vị trí đang hiệu lực.");
            }
            clearPrimary(c.tenantId(), empId);
        }
        em.createNativeQuery("""
                        update employee_job_roles
                           set rank = cast(:rank as varchar), manager_employee_id = cast(:m as bigint),
                               is_primary = :p, updated_at = now()
                         where tenant_id = :t and id = :id""")
                .setParameter("rank", rank).setParameter("m", managerId).setParameter("p", primary)
                .setParameter("t", c.tenantId()).setParameter("id", row.id()).executeUpdate();
        audit.log("EmployeeJobRole", row.id(), "CHANGE_POSITION", row, in, row.branchId());
        return afterChange(c, employeeId);
    }

    @Transactional
    @PreAuthorize(NhanVienService.WRITE)
    public EmployeeHrViews.PositionList end(String employeeId, String positionId, EmployeeHrViews.PositionEnd in) {
        NhanVienService.Ctx c = employees.ctx();
        NhanVienService.HoSo h = employees.tai(c, employeeId);
        NhanVienService.caoHon(c, h, "Không đổi được vị trí của người ngang hoặc cao cấp hơn mình.");
        long empId = h.e().getId();
        Row row = row(c.tenantId(), empId, positionId);
        requireClub(row.branchId());
        LocalDate to = parseDate(in == null ? null : in.validTo(), "validTo", LocalDate.now(VN).minusDays(1));
        if (to.isBefore(row.validFrom())) {
            throw ProblemException.field(400, "Ngày kết thúc trước ngày bắt đầu.", "validTo",
                    "Chọn ngày từ " + row.validFrom() + " trở đi.");
        }
        close(c.tenantId(), row.id(), to);
        if (row.primary()) movePrimary(c.tenantId(), empId);
        audit.log("EmployeeJobRole", row.id(), "END_POSITION", row, Map.of("validTo", to.toString()), row.branchId());
        return afterChange(c, employeeId);
    }

    /* ════════════════════════ Rules ════════════════════════ */

    private static boolean canEdit(NhanVienService.Ctx c, NhanVienService.HoSo h) {
        return (c.co(MaQuyenSrs.HR_MANAGE) || c.co(MaQuyenSrs.STAFF_MANAGE)) && NhanVienService.capTren(c, h);
    }

    /** A club manager may only assign positions inside their own clubs (UC-NS-03 note). */
    private void requireClub(long branchId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        boolean allowed = permissionEvaluator.hasPermission(p, MaQuyenSrs.HR_MANAGE, branchId)
                || permissionEvaluator.hasPermission(p, MaQuyenSrs.STAFF_MANAGE, branchId);
        if (!allowed) {
            throw ProblemException.field(403, "Bạn không quản lý nhân sự ở CLB này.", "locationId",
                    "Chọn CLB bạn được quản lý.");
        }
    }

    private Object[] jobRole(long tenantId, String id) {
        Long rid = parseIdOrNull(id);
        List<?> rows = rid == null ? List.of() : em.createNativeQuery(
                        "select id, code from job_roles where tenant_id = :t and id = :id")
                .setParameter("t", tenantId).setParameter("id", rid).getResultList();
        if (rows.isEmpty()) throw ProblemException.field(400, "Vị trí không hợp lệ.", "jobRoleId", "Chọn vị trí.");
        return (Object[]) rows.getFirst();
    }

    private static String rank(String roleCode, String rank) {
        String r = rank == null || rank.isBlank() ? null : rank.trim().toLowerCase();
        if (r == null) return null;
        if (!RANKED_ROLES.contains(roleCode)) {
            throw ProblemException.field(400, "Chỉ vị trí PT / Giáo viên lớp có hạng.", "rank", "Bỏ trống hạng.");
        }
        if (!RANKS.contains(r)) {
            throw ProblemException.field(400, "Hạng không hợp lệ.", "rank", "Chọn Junior, Senior hoặc Master.");
        }
        return r;
    }

    /** Direct manager: active employee of the tenant, not the employee, no loop (BR-NS-02). */
    private Long manager(long tenantId, long employeeId, String managerId) {
        if (managerId == null || managerId.isBlank()) return null;
        Long mid = parseIdOrNull(managerId);
        if (mid == null) throw invalidManager("Quản lý không hợp lệ.");
        if (mid == employeeId) throw invalidManager("Không chọn chính nhân viên làm quản lý.");
        List<?> m = em.createNativeQuery("select employment_status from employees where tenant_id = :t and id = :id")
                .setParameter("t", tenantId).setParameter("id", mid).getResultList();
        if (m.isEmpty()) throw invalidManager("Không tìm thấy quản lý.");
        if ("terminated".equals(m.getFirst())) throw invalidManager("Quản lý đã nghỉ việc.");
        // Walk up the manager chain from the chosen manager; reaching the employee means a loop.
        Set<Long> seen = new HashSet<>();
        List<Long> frontier = List.of(mid);
        while (!frontier.isEmpty()) {
            List<?> up = em.createNativeQuery("""
                            select distinct manager_employee_id from employee_job_roles
                             where tenant_id = :t and employee_id in (:ids) and manager_employee_id is not null
                               and (valid_to is null or valid_to >= current_date)""")
                    .setParameter("t", tenantId).setParameter("ids", frontier).getResultList();
            List<Long> next = new ArrayList<>();
            for (Object o : up) {
                long id = ((Number) o).longValue();
                if (id == employeeId) throw invalidManager("Chọn người này sẽ tạo vòng quản lý (quản lý của chính họ).");
                if (seen.add(id)) next.add(id);
            }
            frontier = next;
        }
        return mid;
    }

    private static ProblemException invalidManager(String message) {
        return new ProblemException(400, message, Map.of("managerId", List.of(message)), "MANAGER_INVALID");
    }

    /** Same position at the same club still valid on or after {@code from}. */
    private Row activeRow(long tenantId, long employeeId, long jobRoleId, long branchId, LocalDate from) {
        List<Row> rows = rows(tenantId, """
                        employee_id = :e and job_role_id = :r and branch_id = :b and (valid_to is null or valid_to >= :d)
                        order by valid_from desc, id desc""",
                Map.of("e", employeeId, "r", jobRoleId, "b", branchId, "d", from));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private Row row(long tenantId, long employeeId, String positionId) {
        Long pid = parseIdOrNull(positionId);
        List<Row> rows = pid == null ? List.of()
                : rows(tenantId, "employee_id = :e and id = :id", Map.of("e", employeeId, "id", pid));
        if (rows.isEmpty()) throw ProblemException.notFound("Không tìm thấy vị trí.");
        return rows.getFirst();
    }

    private Long activePrimary(long tenantId, long employeeId) {
        List<Row> rows = rows(tenantId, "employee_id = :e and is_primary and valid_to is null", Map.of("e", employeeId));
        return rows.isEmpty() ? null : rows.getFirst().id();
    }

    private List<Row> rows(long tenantId, String where, Map<String, Object> params) {
        var q = em.createNativeQuery("select id, job_role_id, branch_id, rank, manager_employee_id, is_primary, "
                + "valid_from, valid_to from employee_job_roles where tenant_id = :t and " + where);
        q.setParameter("t", tenantId);
        params.forEach(q::setParameter);
        List<Row> out = new ArrayList<>();
        for (Object o : q.getResultList()) {
            Object[] r = (Object[]) o;
            out.add(new Row(((Number) r[0]).longValue(), ((Number) r[1]).longValue(), ((Number) r[2]).longValue(),
                    (String) r[3], r[4] == null ? null : ((Number) r[4]).longValue(), Boolean.TRUE.equals(r[5]),
                    date(r[6]), date(r[7])));
        }
        return out;
    }

    private void clearPrimary(long tenantId, long employeeId) {
        em.createNativeQuery("""
                        update employee_job_roles set is_primary = false, updated_at = now()
                         where tenant_id = :t and employee_id = :e and is_primary""")
                .setParameter("t", tenantId).setParameter("e", employeeId).executeUpdate();
    }

    /** The primary position ended: the oldest active position becomes primary. */
    private void movePrimary(long tenantId, long employeeId) {
        clearPrimary(tenantId, employeeId);
        em.createNativeQuery("""
                        update employee_job_roles set is_primary = true, updated_at = now()
                         where id = (select id from employee_job_roles
                                      where tenant_id = :t and employee_id = :e and valid_to is null
                                      order by valid_from, id limit 1)""")
                .setParameter("t", tenantId).setParameter("e", employeeId).executeUpdate();
    }

    private void close(long tenantId, long positionId, LocalDate to) {
        em.createNativeQuery("""
                        update employee_job_roles set valid_to = :to, is_primary = false, updated_at = now()
                         where tenant_id = :t and id = :id""")
                .setParameter("to", to).setParameter("t", tenantId).setParameter("id", positionId).executeUpdate();
    }

    /** Rebuild the account's club access from the active positions, then return the fresh list. */
    private EmployeeHrViews.PositionList afterChange(NhanVienService.Ctx c, String employeeId) {
        em.flush();
        em.clear();
        NhanVienService.HoSo fresh = employees.tai(c, employeeId);
        if (fresh.u() != null) employees.datChucVu(c.tenantId(), fresh, fresh.vaiTro(), fresh.allLocations());
        return view(c, employees.tai(c, employeeId));
    }

    /* ════════════════════════ Helpers ════════════════════════ */

    private static LocalDate parseDate(String text, String field, LocalDate fallback) {
        if (text == null || text.isBlank()) return fallback;
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", field, "Ngày dạng yyyy-MM-dd.");
        }
    }

    private static Long parseIdOrNull(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LocalDate date(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDate d) return d;
        if (o instanceof java.sql.Date d) return d.toLocalDate();
        return LocalDate.parse(o.toString());
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(((Number) o).longValue());
    }
}
