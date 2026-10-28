package vn.vfl.crm.integration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.vfl.crm.support.RequiresTestDatabase;
import vn.vfl.crm.support.TenantFixtures;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-13 / T-series: concurrency with two <em>real</em> PostgreSQL connections.
 *
 * <p>This is the evidence every earlier handoff listed as missing. BE-05 put it plainly:
 * "{@code lockPrecedesTheExistenceCheck} proves the call ordering, not that
 * {@code pg_advisory_xact_lock} serializes them." Unit tests with a mocked repository cannot
 * prove serialization, because nothing in them actually blocks. These tests use two separate
 * connections on two threads, so a lock that does not work shows up as both sides proceeding.
 *
 * <p>The ticket forbids substituting H2 or PGlite for this, and rightly: neither implements
 * PostgreSQL advisory locks or {@code FOR UPDATE} the way the production database does.
 */
@RequiresTestDatabase
@DisplayName("T-series: concurrency on real PostgreSQL connections")
class ConcurrencyIT {

    private static final long TENANT = 903L;

    @Autowired
    private TenantFixtures fixtures;

    private ExecutorService pool;

    @BeforeEach
    void prepare() throws Exception {
        fixtures.enableAppRoleLogin();
        fixtures.removeTenant(TENANT);
        fixtures.seedTenant(TENANT, "t903");
        pool = Executors.newFixedThreadPool(4);
    }

    @AfterEach
    void cleanup() throws Exception {
        pool.shutdownNow();
        fixtures.removeTenant(TENANT);
    }

    // ═══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("pg_advisory_xact_lock actually serializes two connections")
    void advisoryLockSerializes() throws Exception {
        // The lock key the grant path uses: hashed (tenant, order item). Any stable key works
        // here; what matters is that both connections ask for the SAME one.
        final long lockKey = 0x5150_0001L;

        AtomicInteger insideCount = new AtomicInteger();
        AtomicInteger maxObservedInside = new AtomicInteger();
        CountDownLatch bothStarted = new CountDownLatch(2);

        Runnable worker = () -> {
            try (Connection c = fixtures.appConnection(TENANT)) {
                c.setAutoCommit(false);
                bothStarted.countDown();
                bothStarted.await(10, TimeUnit.SECONDS);

                try (Statement st = c.createStatement()) {
                    st.execute("SELECT pg_advisory_xact_lock(" + lockKey + ")");

                    // Critical section. If the lock is real, only one thread is ever here.
                    int inside = insideCount.incrementAndGet();
                    maxObservedInside.accumulateAndGet(inside, Math::max);
                    Thread.sleep(400); // hold it long enough that a broken lock is obvious
                    insideCount.decrementAndGet();
                }
                c.commit(); // releases the xact lock
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        Future<?> f1 = pool.submit(worker);
        Future<?> f2 = pool.submit(worker);
        f1.get(30, TimeUnit.SECONDS);
        f2.get(30, TimeUnit.SECONDS);

        // The whole point: the two critical sections never overlapped.
        assertThat(maxObservedInside.get())
                .as("two connections were inside pg_advisory_xact_lock at the same time")
                .isEqualTo(1);
    }

    @Test
    @DisplayName("a different lock key does not block — the lock is not a global mutex")
    void differentKeysDoNotBlock() throws Exception {
        // The mirror image of the test above. If serialization came from something other than
        // the key (a table lock, a single connection, the pool), unrelated keys would block too
        // and the grant path would serialize every tenant behind every other tenant.
        CountDownLatch bothHoldTheirLock = new CountDownLatch(2);

        Runnable worker = () -> {
            try (Connection c = fixtures.appConnection(TENANT)) {
                c.setAutoCommit(false);
                try (Statement st = c.createStatement()) {
                    st.execute("SELECT pg_advisory_xact_lock(" + (0x6000_0000L + Thread.currentThread().threadId()) + ")");
                    bothHoldTheirLock.countDown();
                    // Both must be able to hold their own lock simultaneously.
                    boolean together = bothHoldTheirLock.await(10, TimeUnit.SECONDS);
                    assertThat(together).isTrue();
                }
                c.commit();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        Future<?> f1 = pool.submit(worker);
        Future<?> f2 = pool.submit(worker);
        f1.get(30, TimeUnit.SECONDS);
        f2.get(30, TimeUnit.SECONDS);
    }

    @Test
    @DisplayName("a unique index decides a race the application logic cannot")
    void uniqueIndexBreaksTheTie() throws Exception {
        // Two connections insert the same natural key with no lock between them. This is the
        // scenario the "check then insert" code cannot survive on its own: both SELECTs see
        // nothing, both INSERT. Exactly one must fail.
        //
        // branches(tenant_id, code) carries the same shape of unique index as
        // memberships(tenant_id, order_item_id, instance_no) and
        // usage_ledger(tenant_id, idempotency_key), without needing the whole order graph.
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        Runnable worker = () -> {
            try (Connection c = fixtures.appConnection(TENANT)) {
                c.setAutoCommit(false);
                go.await(10, TimeUnit.SECONDS);
                try (Statement st = c.createStatement()) {
                    st.executeUpdate("INSERT INTO branches "
                            + "(tenant_id, code, name, timezone, is_active, created_at, updated_at) "
                            + "VALUES (" + TENANT + ", 'RACE', 'Race', 'Asia/Ho_Chi_Minh', true, now(), now())");
                    c.commit();
                    succeeded.incrementAndGet();
                } catch (SQLException e) {
                    c.rollback();
                    // 23505 unique_violation — this is the retry/idempotent-replay signal the
                    // services translate into a 409 or an idempotent success.
                    assertThat(e.getSQLState()).isEqualTo("23505");
                    rejected.incrementAndGet();
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };

        Future<?> f1 = pool.submit(worker);
        Future<?> f2 = pool.submit(worker);
        go.countDown();
        f1.get(30, TimeUnit.SECONDS);
        f2.get(30, TimeUnit.SECONDS);

        assertThat(succeeded.get()).as("exactly one insert lands").isEqualTo(1);
        assertThat(rejected.get()).as("the loser is rejected, not silently duplicated").isEqualTo(1);

        try (Connection c = fixtures.appConnection(TENANT)) {
            assertThat(fixtures.countRows(c, "SELECT count(*) FROM branches WHERE code = 'RACE'"))
                    .isEqualTo(1);
        }
    }

    @Test
    @DisplayName("a rolled-back transaction leaves nothing behind")
    void rollbackLeavesNothingBehind() throws Exception {
        // BE-05 argued this rather than demonstrating it: a grant that fails partway must not
        // leave a member, an entitlement or a ledger row stranded. Here the failure is forced
        // after a successful write in the same transaction.
        try (Connection c = fixtures.appConnection(TENANT)) {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) {
                st.executeUpdate("INSERT INTO branches "
                        + "(tenant_id, code, name, timezone, is_active, created_at, updated_at) "
                        + "VALUES (" + TENANT + ", 'DOOMED', 'Doomed', 'Asia/Ho_Chi_Minh', true, now(), now())");
                // Same statement shape as the service's second write, but violating the tenant
                // policy — the kind of mid-transaction failure a policy refusal produces.
                try {
                    st.executeUpdate("INSERT INTO branches "
                            + "(tenant_id, code, name, timezone, is_active, created_at, updated_at) "
                            + "VALUES (904, 'ALIEN', 'Alien', 'Asia/Ho_Chi_Minh', true, now(), now())");
                } catch (SQLException expected) {
                    // RLS refuses it; the transaction is now aborted.
                }
            }
            c.rollback();
        }

        try (Connection c = fixtures.appConnection(TENANT)) {
            assertThat(fixtures.countRows(c, "SELECT count(*) FROM branches WHERE code = 'DOOMED'"))
                    .as("the first write must not survive the rollback")
                    .isZero();
        }
    }

    @Test
    @DisplayName("SELECT ... FOR UPDATE blocks a second reader until the first commits")
    void rowLockBlocksTheSecondReader() throws Exception {
        // The freeze, apply and usage-adjust paths all re-read under FOR UPDATE before
        // asserting state. That is only safe if the second reader waits for the first.
        CountDownLatch firstHoldsTheRow = new CountDownLatch(1);
        CountDownLatch firstCommitted = new CountDownLatch(1);
        AtomicLong secondSawValueAt = new AtomicLong();
        AtomicInteger secondSawValue = new AtomicInteger(-1);

        Future<?> holder = pool.submit(() -> {
            try (Connection c = fixtures.appConnection(TENANT)) {
                c.setAutoCommit(false);
                try (Statement st = c.createStatement()) {
                    st.execute("SELECT id FROM branches WHERE tenant_id = " + TENANT
                            + " ORDER BY id LIMIT 1 FOR UPDATE");
                    firstHoldsTheRow.countDown();
                    Thread.sleep(400);
                    st.executeUpdate("UPDATE branches SET name = 'COMMITTED' WHERE tenant_id = "
                            + TENANT + " AND id = (SELECT min(id) FROM branches WHERE tenant_id = " + TENANT + ")");
                }
                c.commit();
                firstCommitted.countDown();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        Future<?> waiter = pool.submit(() -> {
            try (Connection c = fixtures.appConnection(TENANT)) {
                c.setAutoCommit(false);
                firstHoldsTheRow.await(10, TimeUnit.SECONDS);
                try (Statement st = c.createStatement()) {
                    // This blocks until the holder commits.
                    var rs = st.executeQuery("SELECT name FROM branches WHERE tenant_id = " + TENANT
                            + " ORDER BY id LIMIT 1 FOR UPDATE");
                    rs.next();
                    // If FOR UPDATE did not block, this reads the pre-update name.
                    secondSawValue.set("COMMITTED".equals(rs.getString(1)) ? 1 : 0);
                    secondSawValueAt.set(System.nanoTime());
                }
                c.commit();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        holder.get(30, TimeUnit.SECONDS);
        waiter.get(30, TimeUnit.SECONDS);

        assertThat(firstCommitted.getCount()).isZero();
        assertThat(secondSawValue.get())
                .as("the second reader observed the value from before the committed update, "
                        + "so FOR UPDATE did not serialize them")
                .isEqualTo(1);
    }
}
