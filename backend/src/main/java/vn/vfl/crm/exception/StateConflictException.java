package vn.vfl.crm.exception;

import lombok.Getter;

/**
 * Thrown when an entity is in the wrong state for the requested operation.
 * Mapped to 409 Conflict by GlobalExceptionHandler.
 * <p>
 * Distinct from {@link StaleVersionException} (optimistic concurrency) and
 * {@link IdempotencyConflictException} (duplicate key).
 * <p>
 * Examples: activating an already-active membership, approving a rejected request.
 */
@Getter
public class StateConflictException extends RuntimeException {

    private final String code;

    public StateConflictException(String code, String detail) {
        super(detail);
        this.code = code;
    }
}
