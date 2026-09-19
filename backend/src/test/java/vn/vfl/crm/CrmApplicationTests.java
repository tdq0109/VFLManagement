package vn.vfl.crm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import vn.vfl.crm.support.RequiresTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Startup regression: the whole application context loads against a migrated database.
 *
 * <p><strong>Changed by BE-13.</strong> This test used to be a bare {@code @SpringBootTest},
 * which meant it loaded the default profile and opened a connection to the <em>production</em>
 * Supabase database on every {@code mvn test} run. It now runs only against the isolated test
 * database and is skipped when none is configured.
 *
 * <p>Loading the context with {@code ddl-auto: validate} is itself the assertion: it proves
 * every JPA entity matches the schema the migration runner produced. A mismatch fails here
 * rather than at the first query in production.
 */
@RequiresTestDatabase
@DisplayName("Application startup against the migrated test schema")
class CrmApplicationTests {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("context loads and entities validate against the migrated schema")
    void contextLoads() {
        assertThat(context).isNotNull();
        assertThat(context.getBeanDefinitionCount()).isPositive();
    }
}
