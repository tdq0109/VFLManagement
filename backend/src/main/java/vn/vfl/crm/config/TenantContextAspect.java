package vn.vfl.crm.config;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import vn.vfl.crm.security.TenantUserPrincipal;

/**
 * AOP aspect that sets PostgreSQL session variables (crm.tenant_id, crm.user_id)
 * on the current JDBC connection before every @Transactional method.
 *
 * This enables Row-Level Security (RLS) policies to filter data by tenant.
 * The variables are set with LOCAL scope (transaction-only), so they are
 * automatically cleared on commit/rollback.
 */
@Aspect
@Component
@Slf4j
public class TenantContextAspect {

    @PersistenceContext
    private EntityManager entityManager;

    @Around("@annotation(org.springframework.transaction.annotation.Transactional) " +
            "&& !within(vn.vfl.crm.service.auth.AuthService)")
    public Object setTenantContext(ProceedingJoinPoint joinPoint) throws Throwable {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (auth != null && auth.getPrincipal() instanceof TenantUserPrincipal principal) {
            Long tenantId = principal.getActiveTenantId();
            Long userId = principal.getUserId();

            entityManager.createNativeQuery("SELECT set_config('crm.tenant_id', :tid, true)")
                    .setParameter("tid", String.valueOf(tenantId))
                    .getSingleResult();

            entityManager.createNativeQuery("SELECT set_config('crm.user_id', :uid, true)")
                    .setParameter("uid", String.valueOf(userId))
                    .getSingleResult();

            log.debug("Set tenant context: tenant={}, user={}", tenantId, userId);
        }

        return joinPoint.proceed();
    }
}
