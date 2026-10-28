package vn.vfl.crm.support;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.lang.annotation.*;

/**
 * Marks a test that needs a real PostgreSQL database (BE-13).
 *
 * <p>Two things happen here, both deliberate:
 *
 * <ol>
 *   <li><strong>The test profile is forced.</strong> The default {@code application.yml} points
 *       at the production Supabase instance; before BE-13 the suite connected to it on every
 *       {@code mvn test}. Nothing annotated with this can reach production.</li>
 *   <li><strong>It is skipped unless a database is declared.</strong> Run with
 *       {@code -Dcrm.test.db=true} to enable. Without it these tests report as skipped rather
 *       than failing, so a developer with no local database still gets a green unit suite —
 *       and a skipped integration test is visible in the report, unlike one that silently
 *       passed against nothing.</li>
 * </ol>
 *
 * <p>Connection details come from {@code CRM_TEST_DB_URL} / {@code CRM_TEST_DB_USERNAME} /
 * {@code CRM_TEST_DB_PASSWORD}; see {@code src/test/resources/application-test.yml}.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfSystemProperty(named = "crm.test.db", matches = "true",
        disabledReason = "No test database configured. Run with -Dcrm.test.db=true and "
                + "CRM_TEST_DB_* set; see docs/handoffs/BE-13.md.")
public @interface RequiresTestDatabase {
}
