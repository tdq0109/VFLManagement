package vn.vfl.crm.service.pos;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Scheduled pass of {@link CashSessionAutomation} (V73): every 5 minutes, for every active tenant and club.
 *
 * <p>Same pattern as {@code HuyDonNhapJob}: one instance per pass via {@code pg_try_advisory_xact_lock};
 * transactions opened with {@link TransactionTemplate} (not {@code @Transactional}, which
 * {@code TenantContextAspect} refuses without a logged-in user); each club runs in its own transaction that
 * sets {@code crm.tenant_id} itself, so one failing club does not roll back the others.
 * Disable with {@code crm.jobs.cash-session.enabled=false}.
 */
@Component
@Slf4j
@ConditionalOnProperty(name = "crm.jobs.cash-session.enabled", havingValue = "true", matchIfMissing = true)
public class CashSessionAutomationJob {

    /** Own advisory-lock namespace ("CSAU"), distinct from the other jobs. */
    private static final int LOCK_NAMESPACE = 0x4353_4155;

    @PersistenceContext
    private EntityManager em;

    private final JdbcTemplate jdbcTemplate;
    private final CashSessionAutomation automation;
    private final PlatformTransactionManager transactionManager;

    public CashSessionAutomationJob(JdbcTemplate jdbcTemplate, CashSessionAutomation automation,
                                    PlatformTransactionManager transactionManager) {
        this.jdbcTemplate = jdbcTemplate;
        this.automation = automation;
        this.transactionManager = transactionManager;
    }

    @Scheduled(fixedDelayString = "${crm.jobs.cash-session.period-ms:300000}",
            initialDelayString = "${crm.jobs.cash-session.initial-delay-ms:90000}")
    public void run() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> runLocked(Instant.now()));
    }

    void runLocked(Instant now) {
        Boolean locked = jdbcTemplate.queryForObject("SELECT pg_try_advisory_xact_lock(?, ?)", Boolean.class,
                LOCK_NAMESPACE, 1);
        if (!Boolean.TRUE.equals(locked)) {
            log.debug("Another instance is running the cash session pass; skipping");
            return;
        }
        List<Long> tenants = jdbcTemplate.queryForList(
                "SELECT id FROM tenants WHERE status = 'active' ORDER BY id", Long.class);
        for (Long tenantId : tenants) {
            runTenant(tenantId, now);
        }
    }

    /** One tenant: list its clubs, then one new transaction per club. */
    void runTenant(long tenantId, Instant now) {
        TransactionTemplate own = new TransactionTemplate(transactionManager);
        own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        List<Long> branches;
        try {
            branches = own.execute(tx -> {
                setTenant(tenantId);
                return automation.activeBranches(tenantId);
            });
        } catch (RuntimeException e) {
            log.warn("Cash session pass: cannot list clubs of tenant {}: {}", tenantId, e.toString());
            return;
        }
        for (Long branch : branches == null ? List.<Long>of() : branches) {
            try {
                own.executeWithoutResult(tx -> {
                    setTenant(tenantId);
                    automation.runForBranch(tenantId, branch, now);
                });
            } catch (RuntimeException e) {
                log.warn("Cash session pass failed for tenant {} club {}: {}", tenantId, branch, e.toString());
            }
        }
    }

    private void setTenant(long tenantId) {
        em.createNativeQuery("SELECT set_config('crm.tenant_id', :t, true)")
                .setParameter("t", String.valueOf(tenantId)).getSingleResult();
    }
}
