package vn.vfl.crm.util;

import vn.vfl.crm.exception.StaleVersionException;

import java.time.OffsetDateTime;

/**
 * Optimistic concurrency guard using {@code updated_at} as version sentinel.
 *
 * <p>Usage:
 * <pre>{@code
 *   VersionCheck.assertNotStale(entity.getUpdatedAt(), command.getExpectedUpdatedAt());
 * }</pre>
 *
 * @see StaleVersionException
 * @see <a href="file:///D:/Work/VFL CRM/crm/docs/contracts/version-idempotency-lock.md">Convention doc</a>
 */
public final class VersionCheck {

    private VersionCheck() {}

    /**
     * Assert that the entity has not been modified since the client last read it.
     *
     * @param actual   the current {@code updated_at} from the entity
     * @param expected the {@code expectedUpdatedAt} from the client command;
     *                 {@code null} means skip check (first-writer-wins)
     * @throws StaleVersionException if versions do not match
     */
    public static void assertNotStale(OffsetDateTime actual, OffsetDateTime expected) {
        if (expected == null) {
            return; // first-writer-wins: skip check
        }
        if (actual == null || !actual.isEqual(expected)) {
            throw new StaleVersionException(actual, expected);
        }
    }
}
