package vn.vfl.crm.exception;

import lombok.Getter;

import java.time.OffsetDateTime;

/**
 * Thrown when optimistic version check fails (entity was modified since last read).
 * Maps to HTTP 409 with error code {@code STALE_VERSION}.
 */
@Getter
public class StaleVersionException extends RuntimeException {

    private final OffsetDateTime actualVersion;
    private final OffsetDateTime expectedVersion;

    public StaleVersionException(OffsetDateTime actualVersion, OffsetDateTime expectedVersion) {
        super(String.format("Entity has been modified. Expected version %s but current is %s. " +
                "Please reload and try again.", expectedVersion, actualVersion));
        this.actualVersion = actualVersion;
        this.expectedVersion = expectedVersion;
    }
}
