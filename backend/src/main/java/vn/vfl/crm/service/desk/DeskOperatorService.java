package vn.vfl.crm.service.desk;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.desk.DeskViews;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.AuditService;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Who works the front desk of a club (V87, rule of 15/12/2026).
 *
 * <ul>
 *   <li>Each club has a shared desk account ({@code users.desk_branch_id}) that stays signed in on the desk
 *       computers; several computers may use it at once.</li>
 *   <li>At the start of a shift the receptionist types their own login and password on the desk computer.
 *       They must have a scheduled shift at that club running now (or starting within {@value #EARLY_MINUTES}
 *       minutes) and a role there that works the desk ({@value #DESK_PERMISSION}).</li>
 *   <li>They stay on duty on that computer until the shift ends or someone else takes over. Every audit line
 *       written meanwhile carries them as {@code operator_employee_id}.</li>
 *   <li>Nobody on duty does not block anything for now; the action is logged under the desk account only.</li>
 * </ul>
 */
@Service
public class DeskOperatorService {

    static final String DESK_PERMISSION = "SHIFT_OPEN_CLOSE";
    /** A receptionist may take over the desk this many minutes before their shift starts. */
    static final int EARLY_MINUTES = 30;
    static final int MAX_FAILURES = 5;
    static final Duration FAILURE_WINDOW = Duration.ofMinutes(15);
    private static final String FAIL_PREFIX = "desk_operator_fail:";

    /* Staff with a shift at the club now (or soon) whose account works the desk there. :e = 0 → everyone. */
    private static final String ON_SHIFT_SQL = """
            select e.id, e.full_name,
                   cast(extract(epoch from s.starts_at) * 1000 as bigint),
                   cast(extract(epoch from s.ends_at) * 1000 as bigint)
              from employee_shifts s
              join employees e on e.tenant_id = s.tenant_id and e.id = s.employee_id
             where s.tenant_id = :t and s.branch_id = :b and s.status <> 'cancelled'
               and s.starts_at <= now() + make_interval(mins => :early) and s.ends_at > now()
               and (:e = 0 or e.id = :e)
               and e.employment_status is distinct from 'terminated'
               and exists (
                   select 1
                     from users u
                     join (select ubr.user_id, ubr.role_id from user_branch_roles ubr
                            where ubr.tenant_id = :t and ubr.branch_id = :b
                           union all
                           select tur.user_id, tur.role_id from tenant_user_roles tur
                            where tur.tenant_id = :t) r on r.user_id = u.id
                     join app_role_permissions arp on arp.tenant_id = :t and arp.role_id = r.role_id
                     join permissions p on p.id = arp.permission_id and p.code = :perm
                    where u.tenant_id = :t and u.employee_id = e.id and u.is_active)
             order by s.starts_at, e.full_name, s.id
            """;

    @PersistenceContext
    private EntityManager em;

    private final DeskOperatorContext context;
    private final StringRedisTemplate redis;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final SecureRandom random = new SecureRandom();

    public DeskOperatorService(DeskOperatorContext context, StringRedisTemplate redis,
                               PasswordEncoder passwordEncoder, AuditService auditService) {
        this.context = context;
        this.redis = redis;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    private record Desk(long tenantId, long userId, long branchId, String branchName) {
    }

    private record Shift(long employeeId, String name, long startMs, long endMs) {
    }

    @Transactional(readOnly = true)
    public DeskViews.Roster roster() {
        Desk desk = requireDesk();
        List<DeskViews.OnShift> onShift = onShift(desk, 0).stream()
                .map(s -> new DeskViews.OnShift(String.valueOf(s.employeeId()), s.name(),
                        iso(s.startMs()), iso(s.endMs())))
                .toList();
        return new DeskViews.Roster(String.valueOf(desk.branchId()), desk.branchName(),
                view(context.current()), onShift);
    }

    /** The receptionist signs in on the desk computer and is on duty there until their shift ends. */
    @Transactional
    public DeskViews.Started start(DeskViews.StartInput in) {
        Desk desk = requireDesk();
        String failKey = FAIL_PREFIX + desk.tenantId() + ":" + desk.userId();
        String failures = redis.opsForValue().get(failKey);
        if (failures != null && Long.parseLong(failures) >= MAX_FAILURES) {
            throw new ProblemException(429, "Nhập sai quá " + MAX_FAILURES + " lần. Thử lại sau "
                    + FAILURE_WINDOW.toMinutes() + " phút.", null, "TOO_MANY_ATTEMPTS");
        }

        Long employeeId = checkPassword(desk, in.login().trim(), in.password());
        if (employeeId == null) {
            Long count = redis.opsForValue().increment(failKey);
            if (count != null && count == 1) redis.expire(failKey, FAILURE_WINDOW);
            throw new FieldValidationException("password", "Sai tên đăng nhập hoặc mật khẩu.");
        }
        redis.delete(failKey);

        Shift shift = onShift(desk, employeeId).stream()
                .max(java.util.Comparator.comparingLong(Shift::endMs))
                .orElseThrow(() -> new ProblemException(409,
                        "Bạn không có ca làm việc ở quầy " + desk.branchName() + " lúc này. Nhờ quản lý xếp ca "
                                + "ở Nhân sự › Xếp ca, hoặc kiểm tra vai trò tài khoản tại CLB này.",
                        null, "NOT_ON_SHIFT"));

        String previous = context.currentToken();
        if (previous != null) context.delete(previous);

        DeskOperatorContext.Operator op = new DeskOperatorContext.Operator(desk.tenantId(), desk.userId(),
                desk.branchId(), shift.employeeId(), shift.endMs(), shift.name());
        String token = newToken();
        context.save(token, op, Duration.ofMillis(Math.max(1000, shift.endMs() - System.currentTimeMillis())));
        context.useForThisRequest(op);
        auditService.log("Employee", shift.employeeId(), "DESK_OPERATOR_START", null,
                Map.of("deskUserId", desk.userId(), "until", iso(shift.endMs())), desk.branchId());
        return new DeskViews.Started(token, view(op));
    }

    /** The receptionist on duty on this computer hands over or leaves; nobody is on duty here afterwards. */
    @Transactional
    public void end() {
        Desk desk = requireDesk();
        DeskOperatorContext.Operator op = context.current();
        String token = context.currentToken();
        if (op == null || token == null) return;
        auditService.log("Employee", op.employeeId(), "DESK_OPERATOR_END", null, null, desk.branchId());
        context.delete(token);
        context.useForThisRequest(null);
    }

    private Desk requireDesk() {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select u.desk_branch_id, b.name
                          from users u
                          join branches b on b.tenant_id = u.tenant_id and b.id = u.desk_branch_id
                         where u.tenant_id = :t and u.id = :u
                        """)
                .setParameter("t", principal.getActiveTenantId())
                .setParameter("u", principal.getUserId())
                .getResultList();
        if (rows.isEmpty()) {
            throw new ProblemException(403, "Chỉ tài khoản quầy của CLB mới nhận ca trực ở đây.");
        }
        return new Desk(principal.getActiveTenantId(), principal.getUserId(),
                ((Number) rows.get(0)[0]).longValue(), (String) rows.get(0)[1]);
    }

    /** Employee id of the active account with this login (or employee email) and password; null when none. */
    private Long checkPassword(Desk desk, String login, String password) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                        select u.employee_id, u.password_hash
                          from users u
                          left join employees e on e.tenant_id = u.tenant_id and e.id = u.employee_id
                         where u.tenant_id = :t and u.is_active and u.employee_id is not null
                           and u.desk_branch_id is null and u.password_hash is not null
                           and (lower(u.login) = lower(:l) or lower(e.email) = lower(:l))
                         order by u.id
                        """)
                .setParameter("t", desk.tenantId())
                .setParameter("l", login)
                .getResultList();
        for (Object[] r : rows) {
            if (passwordEncoder.matches(password, (String) r[1])) return ((Number) r[0]).longValue();
        }
        return null;
    }

    private List<Shift> onShift(Desk desk, long employeeId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(ON_SHIFT_SQL)
                .setParameter("t", desk.tenantId())
                .setParameter("b", desk.branchId())
                .setParameter("early", EARLY_MINUTES)
                .setParameter("e", employeeId)
                .setParameter("perm", DESK_PERMISSION)
                .getResultList();
        return rows.stream()
                .map(r -> new Shift(((Number) r[0]).longValue(), (String) r[1],
                        ((Number) r[2]).longValue(), ((Number) r[3]).longValue()))
                .toList();
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static DeskViews.Operator view(DeskOperatorContext.Operator op) {
        return op == null ? null
                : new DeskViews.Operator(String.valueOf(op.employeeId()), op.name(), iso(op.untilMs()));
    }

    private static String iso(long epochMs) {
        return Instant.ofEpochMilli(epochMs).toString();
    }
}
