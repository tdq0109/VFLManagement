package vn.vfl.crm.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import vn.vfl.crm.migration.SchemaMigrationRunner;
import vn.vfl.crm.support.RequiresTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The deploy-time runner sees the schema exactly as the application's own Flyway left it: nothing pending,
 * every applied checksum valid. A setting that drifted from application.yml would show up here.
 */
@RequiresTestDatabase
@DisplayName("Deploy migration runner: same Flyway settings as the application")
class SchemaMigrationRunnerIT {

    @Value("${crm.test.admin.url}")
    private String url;

    @Value("${crm.test.admin.username}")
    private String username;

    @Value("${crm.test.admin.password}")
    private String password;

    @Test
    @DisplayName("on a database migrated by the application: nothing pending, validation passes")
    void nothingPendingAfterApplicationMigrated() {
        Flyway flyway = SchemaMigrationRunner.configure(url, username, password);

        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }
}
