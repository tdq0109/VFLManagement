package vn.vfl.crm.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Puts transaction advice OUTSIDE {@link TenantContextAspect}.
 *
 * <p>Spring's transaction advisor defaults to {@link Ordered#LOWEST_PRECEDENCE}. A lower order
 * value means HIGHER precedence, so {@code TenantContextAspect}'s
 * {@code LOWEST_PRECEDENCE - 10} placed it OUTSIDE the transaction, not inside — the opposite
 * of what it intended. {@code set_config(..., true)} is transaction-LOCAL, so it ran in its own
 * autocommit transaction and was discarded before the service's queries ever executed.
 *
 * <p>Consequence while that was true: {@code crm.tenant_id} was never set for the statements
 * that rely on it, so every row-level security policy matched nothing. It stayed invisible
 * because production connects as a superuser, which bypasses RLS entirely, and because the
 * repositories also filter by {@code tenant_id} in JPQL. Isolation rested on those filters
 * alone; RLS was contributing nothing.
 *
 * <p>Giving the transaction advisor a higher precedence than the aspect restores the intended
 * nesting: transaction first, then the GUC on that transaction's connection.
 */
@Configuration
@EnableTransactionManagement(order = Ordered.LOWEST_PRECEDENCE - 20)
public class TxOrderConfig {
}
