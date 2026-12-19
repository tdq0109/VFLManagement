package vn.vfl.crm.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.output.MigrateResult;

/**
 * Runs the Flyway migrations packed in this jar, outside the Spring application.
 *
 * <p>Production never migrates by starting the application ({@code CRM_FLYWAY_ENABLED=false}). Instead
 * {@code deploy/deploy.sh} runs this class from the new backend image, after a backup and before the new
 * version starts, so the schema and the code always come from the same commit. Settings mirror
 * {@code spring.flyway} in {@code application.yml}.
 *
 * <pre>
 *   java -cp /app/app.jar -Dloader.main=vn.vfl.crm.migration.SchemaMigrationRunner \
 *        org.springframework.boot.loader.launch.PropertiesLauncher pending|migrate
 * </pre>
 *
 * <p>Connection from the environment: {@code MIGRATE_DB_URL} (JDBC), {@code MIGRATE_DB_USERNAME},
 * {@code MIGRATE_DB_PASSWORD}. {@code pending} lists the pending migrations and prints their count on the
 * last line; {@code migrate} applies them. Exit code 0 on success, 1 on error, 2 on wrong usage.
 */
public final class SchemaMigrationRunner {

    private SchemaMigrationRunner() {
    }

    public static void main(String[] args) {
        if (args.length != 1 || !("pending".equals(args[0]) || "migrate".equals(args[0]))) {
            System.err.println("Usage: SchemaMigrationRunner pending|migrate");
            System.exit(2);
        }
        String url = System.getenv("MIGRATE_DB_URL");
        String user = System.getenv("MIGRATE_DB_USERNAME");
        if (url == null || url.isBlank() || user == null || user.isBlank()) {
            System.err.println("MIGRATE_DB_URL and MIGRATE_DB_USERNAME are required.");
            System.exit(2);
        }
        try {
            Flyway flyway = configure(url, user, System.getenv("MIGRATE_DB_PASSWORD"));
            if ("pending".equals(args[0])) {
                MigrationInfo[] pending = flyway.info().pending();
                for (MigrationInfo m : pending) {
                    System.out.println("pending: V" + m.getVersion() + " " + m.getDescription());
                }
                System.out.println(pending.length);
            } else {
                MigrateResult result = flyway.migrate();
                System.out.println("migrated " + result.migrationsExecuted + ", schema now at "
                        + result.targetSchemaVersion);
            }
            System.exit(0);
        } catch (RuntimeException e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    /** Same settings as spring.flyway in application.yml; a mismatch would change what counts as pending. */
    public static Flyway configure(String url, String user, String password) {
        return Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .validateOnMigrate(true)
                .outOfOrder(false)
                .table("flyway_schema_history")
                .load();
    }
}
