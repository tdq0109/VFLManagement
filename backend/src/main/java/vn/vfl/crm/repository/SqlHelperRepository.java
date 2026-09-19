package vn.vfl.crm.repository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Access to the {@code crm_*} PL/pgSQL helpers from the design SQL (BE-10A).
 *
 * <p>Those helpers live in SECTION B of {@code CRM_Phase_1_v2_migration.sql}, which has never
 * been applied to a running database. Rather than assume either way, the application asks
 * PostgreSQL whether each one exists and adapts — so the same build works before and after the
 * migration is adopted, and neither layer does the other's job twice.
 *
 * <p>The answer is cached per function name: a schema does not grow functions while the
 * application is running, and this sits on the apply path.
 */
@Repository
@RequiredArgsConstructor
@Slf4j
public class SqlHelperRepository {

    private final JdbcTemplate jdbcTemplate;
    private final Map<String, Boolean> presenceCache = new ConcurrentHashMap<>();

    /** Whether {@code public.<name>(...)} is defined in the connected database. */
    public boolean functionExists(String functionName) {
        return presenceCache.computeIfAbsent(functionName, name -> {
            try {
                Boolean found = jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1 FROM pg_proc p
                              JOIN pg_namespace n ON n.oid = p.pronamespace
                            WHERE n.nspname = 'public' AND p.proname = ?
                        )
                        """, Boolean.class, name);
                boolean present = Boolean.TRUE.equals(found);
                log.info("SQL helper {} is {}", name, present ? "present" : "absent (Java owns it)");
                return present;
            } catch (Exception e) {
                // Unreadable catalog: assume absent, so Java does the work rather than the
                // application skipping a check on the assumption SQL handled it.
                log.warn("Could not probe for SQL helper {}; treating as absent", name);
                return false;
            }
        });
    }

    /** {@code crm_assert_request_applicable} — locks the request and package and validates. */
    public void assertRequestApplicable(Long requestId) {
        jdbcTemplate.queryForObject(
                "SELECT public.crm_assert_request_applicable(?)", Object.class, requestId);
    }

    /**
     * {@code crm_record_free_activation_win} — records the lead/order win after an applied
     * free activation. Owned entirely by SQL: the application never writes
     * {@code lead_stage_history} or {@code leads.won_*} itself, so the win cannot be recorded
     * twice.
     *
     * @return true when a lead was moved to won; false when there was no lead to move
     */
    public boolean recordFreeActivationWin(Long requestId, Long actorId) {
        Boolean recorded = jdbcTemplate.queryForObject(
                "SELECT public.crm_record_free_activation_win(?, ?)", Boolean.class,
                requestId, actorId);
        return Boolean.TRUE.equals(recorded);
    }
}
