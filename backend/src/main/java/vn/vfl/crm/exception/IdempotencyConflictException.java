package vn.vfl.crm.exception;

import lombok.Getter;

/**
 * Thrown when an idempotency key already exists but the payload differs.
 * Maps to HTTP 409 with error code {@code IDEMPOTENCY_CONFLICT}.
 */
@Getter
public class IdempotencyConflictException extends RuntimeException {

    private final String idempotencyKey;

    public IdempotencyConflictException(String idempotencyKey) {
        super(String.format("Idempotency key '%s' already exists with a different payload. " +
                "This may indicate a duplicate submission with different data.", idempotencyKey));
        this.idempotencyKey = idempotencyKey;
    }
}
