package vn.vfl.crm.config;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import vn.vfl.crm.security.TenantUserPrincipal;

/**
 * AOP aspect that sets PostgreSQL session variables (crm.tenant_id, crm.user_id)
 * on the current JDBC connection before every @Transactional method.
 *
 * <p>This enables Row-Level Security (RLS) policies to filter data by tenant.
 * The variables are set with LOCAL scope (transaction-only), so they are
 * automatically cleared on commit/rollback.
 *
 * <h3>Ordering (BE-01)</h3>
 * <p>{@code @Order(Ordered.LOWEST_PRECEDENCE - 10)} ensures this aspect runs
 * <em>inside</em> the transaction boundary. Spring's {@code TransactionInterceptor}
 * runs at {@code Ordered.LOWEST_PRECEDENCE}, so our aspect executes after the
 * transaction has been opened and before the actual method body. This guarantees
 * that {@code set_config(..., true)} operates on the transactional connection.
 *
 * <h3>Fail-closed (BE-01)</h3>
 * <p>If no authenticated principal is found in the SecurityContext, the aspect
 * throws {@link IllegalStateException} instead of silently proceeding. This prevents
 * queries from running without tenant isolation — a data leak risk.
 * Services that legitimately run without auth (e.g., AuthService) are excluded
 * via the pointcut expression.
 *
 * <h3>REQUIRES_NEW (BE-01)</h3>
 * <p>When a method annotated with {@code @Transactional(propagation = REQUIRES_NEW)}
 * is called, Spring opens a new transaction on a new connection. This aspect fires
 * again for that method (since it has its own {@code @Transactional} annotation),
 * correctly setting the GUC on the new connection. The previous connection's GUC
 * remains intact for its original transaction.
 */
@Aspect
@Component
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE - 10)
public class TenantContextAspect {

    @PersistenceContext
    private EntityManager entityManager;

    @Around("@annotation(org.springframework.transaction.annotation.Transactional) " +
            "&& !within(vn.vfl.crm.service.auth.AuthService)")
    public Object setTenantContext(ProceedingJoinPoint joinPoint) throws Throwable {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (auth == null || !(auth.getPrincipal() instanceof TenantUserPrincipal principal)) {
            // BE-01: fail-closed — refuse to execute without tenant context.
            // This prevents data leaking across tenants when a service is called
            // without proper authentication (e.g., misconfigured endpoint, test gap).
            throw new IllegalStateException(
                    "Tenant context required for @Transactional method: " +
                    joinPoint.getSignature().toShortString() +
                    ". If this method should run without auth, exclude it from TenantContextAspect.");
        }

        Long tenantId = principal.getActiveTenantId();
        Long userId = principal.getUserId();

        if (tenantId == null) {
            throw new IllegalStateException(
                    "Active tenant ID is null in principal for method: " +
                    joinPoint.getSignature().toShortString());
        }

        // set_config(..., true) = LOCAL scope, transaction-only.
        // Automatically cleared on commit/rollback.
        String setTenantResult = (String) entityManager
                .createNativeQuery("SELECT set_config('crm.tenant_id', :tid, true)")
                .setParameter("tid", String.valueOf(tenantId))
                .getSingleResult();

        String setUserResult = (String) entityManager
                .createNativeQuery("SELECT set_config('crm.user_id', :uid, true)")
                .setParameter("uid", String.valueOf(userId))
                .getSingleResult();

        // Verify the GUC was set correctly on this connection
        if (!String.valueOf(tenantId).equals(setTenantResult)) {
            throw new IllegalStateException(
                    "set_config for crm.tenant_id returned unexpected value: " + setTenantResult);
        }

        log.debug("Set tenant context: tenant={}, user={} for {}",
                tenantId, userId, joinPoint.getSignature().toShortString());

        return joinPoint.proceed();
    }
}
