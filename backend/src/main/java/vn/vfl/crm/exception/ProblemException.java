package vn.vfl.crm.exception;

import lombok.Getter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lỗi nghiệp vụ trả về client theo chuẩn ProblemDetails (RFC 7807):
 * {@code {title, status, errors: {field: [msg]}}}. Frontend (lib/api/errors.ts)
 * đọc {@code title} làm thông điệp và {@code errors} để gắn lỗi vào ô nhập.
 */
@Getter
public class ProblemException extends RuntimeException {

    private final int status;
    private final Map<String, List<String>> errors;

    public ProblemException(int status, String title) {
        this(status, title, null);
    }

    public ProblemException(int status, String title, Map<String, List<String>> errors) {
        super(title);
        this.status = status;
        this.errors = errors;
    }

    public static ProblemException badRequest(String title) {
        return new ProblemException(400, title);
    }

    public static ProblemException notFound(String title) {
        return new ProblemException(404, title);
    }

    public static ProblemException conflict(String title) {
        return new ProblemException(409, title);
    }

    /** 400/409 kèm lỗi một field. */
    public static ProblemException field(int status, String title, String field, String message) {
        Map<String, List<String>> errors = new LinkedHashMap<>();
        errors.put(field, List.of(message));
        return new ProblemException(status, title, errors);
    }

    /** Gom nhiều lỗi field rồi ném một lần. */
    public static final class Errors {
        private final Map<String, List<String>> map = new LinkedHashMap<>();

        public Errors add(String field, String message) {
            map.putIfAbsent(field, List.of(message));
            return this;
        }

        public boolean has(String field) {
            return map.containsKey(field);
        }

        public void throwIfAny(String title) {
            if (!map.isEmpty()) throw new ProblemException(400, title, map);
        }
    }
}
