package vn.vfl.crm.exception;

import lombok.Getter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A validation failure detected in the service rather than by bean validation.
 *
 * <p>Maps to the same 400 {@code VALIDATION_ERROR} ProblemDetails as
 * {@code MethodArgumentNotValidException}, with {@code errors} keyed by request field, so the
 * FE can attach the message to the right input whether the rule lives in an annotation or in
 * the service.
 *
 * <p>Use this instead of {@code IllegalArgumentException} whenever the caller can fix the
 * request by changing one named field — an unparseable date, an unknown status slug, a branch
 * that does not exist in the tenant.
 */
@Getter
public class FieldValidationException extends RuntimeException {

    private final Map<String, List<String>> errors;

    public FieldValidationException(String field, String message) {
        super(message);
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put(field, List.of(message));
        this.errors = map;
    }

    public FieldValidationException(Map<String, List<String>> errors) {
        super("Validation failed");
        this.errors = errors != null ? errors : new LinkedHashMap<>();
    }

    /** Add another field error, so one pass can report everything wrong with the payload. */
    public FieldValidationException add(String field, String message) {
        errors.computeIfAbsent(field, key -> new ArrayList<>()).add(message);
        return this;
    }
}
