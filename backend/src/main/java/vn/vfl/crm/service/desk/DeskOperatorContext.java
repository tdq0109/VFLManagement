package vn.vfl.crm.service.desk;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.time.Duration;

/**
 * The receptionist on duty ("người trực") behind a desk account, for the current request.
 *
 * <p>A desk computer keeps an opaque token from {@link DeskOperatorService#start}; the browser sends it in the
 * {@value #HEADER} header with every call. The token lives in Redis until the receptionist's shift ends, so
 * it cannot outlive the shift and can be dropped at any time. A missing, unknown or expired token, or one saved
 * for another account, simply means "nobody on duty": the request still goes through (rule of 15/12/2026).
 */
@Component
@Slf4j
public class DeskOperatorContext {

    public static final String HEADER = "X-Desk-Operator";
    static final String KEY_PREFIX = "desk_operator:";
    private static final String ATTR = DeskOperatorContext.class.getName() + ".operator";
    private static final int MAX_TOKEN_LENGTH = 100;

    /** One duty: who, on which desk account and club, until when (epoch ms). */
    public record Operator(long tenantId, long deskUserId, long branchId, long employeeId, long untilMs,
                           String name) {
    }

    private final StringRedisTemplate redis;

    public DeskOperatorContext(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** The operator of this request, or null. Read once per request. */
    public Operator current() {
        HttpServletRequest req = request();
        if (req == null) return null;
        Object cached = req.getAttribute(ATTR);
        if (cached != null) return cached instanceof Operator op ? op : null;
        Operator op = resolve(req.getHeader(HEADER));
        req.setAttribute(ATTR, op != null ? op : Boolean.FALSE);
        return op;
    }

    public Long currentEmployeeId() {
        Operator op = current();
        return op == null ? null : op.employeeId();
    }

    /** The token sent with this request, trimmed; null when absent. */
    String currentToken() {
        HttpServletRequest req = request();
        String token = req == null ? null : req.getHeader(HEADER);
        return token == null || token.isBlank() ? null : token.trim();
    }

    /** Makes {@code op} the operator of the rest of this request (the duty that was just started). */
    void useForThisRequest(Operator op) {
        HttpServletRequest req = request();
        if (req != null) req.setAttribute(ATTR, op != null ? op : Boolean.FALSE);
    }

    void save(String token, Operator op, Duration ttl) {
        redis.opsForValue().set(KEY_PREFIX + token, encode(op), ttl);
    }

    void delete(String token) {
        redis.delete(KEY_PREFIX + token);
    }

    private Operator resolve(String header) {
        if (header == null || header.isBlank() || header.length() > MAX_TOKEN_LENGTH) return null;
        TenantUserPrincipal principal;
        try {
            principal = TenantContext.getCurrentPrincipal();
        } catch (IllegalStateException e) {
            return null;
        }
        Operator op;
        try {
            op = decode(redis.opsForValue().get(KEY_PREFIX + header.trim()));
        } catch (RuntimeException e) {
            /* Redis down must not stop the desk from working: the action is then logged without an operator. */
            log.warn("Desk operator lookup failed: {}", e.getMessage());
            return null;
        }
        if (op == null
                || op.deskUserId() != principal.getUserId()
                || op.tenantId() != principal.getActiveTenantId()
                || op.untilMs() <= System.currentTimeMillis()) {
            return null;
        }
        return op;
    }

    private static HttpServletRequest request() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes sra
                ? sra.getRequest() : null;
    }

    /* "tenant|desk|branch|employee|until|name" — the name goes last, so a "|" inside it does no harm. */
    static String encode(Operator op) {
        return op.tenantId() + "|" + op.deskUserId() + "|" + op.branchId() + "|" + op.employeeId() + "|"
                + op.untilMs() + "|" + op.name();
    }

    static Operator decode(String value) {
        if (value == null) return null;
        String[] p = value.split("\\|", 6);
        if (p.length != 6) return null;
        try {
            return new Operator(Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2]),
                    Long.parseLong(p[3]), Long.parseLong(p[4]), p[5]);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
