package vn.vfl.crm.exception;

import lombok.Getter;

/**
 * Thrown when a business policy prevents an action (not a validation or auth error).
 * Mapped to 422 Unprocessable Entity by GlobalExceptionHandler.
 * <p>
 * Examples: freeze limit reached, membership already cancelled, plan not eligible.
 */
@Getter
public class PolicyViolationException extends RuntimeException {

    private final String code;

    public PolicyViolationException(String code, String detail) {
        super(detail);
        this.code = code;
    }
}
