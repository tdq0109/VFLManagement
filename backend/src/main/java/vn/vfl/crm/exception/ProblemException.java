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

    /**
     * Mã máy đọc được, khi mã suy từ HTTP status là không đủ.
     *
     * <p>{@code GlobalExceptionHandler} vốn suy mã từ status (409 → STATE_CONFLICT…). Cách đó
     * đủ cho lỗi chung, nhưng một số lỗi cần mã RIÊNG để client phân biệt được — ví dụ
     * {@code MANUAL_MEMBERSHIP_DISABLED} ở 410: client phải biết đây là endpoint đã đóng theo
     * thiết kế, không phải một tài nguyên vừa bị xoá.
     *
     * <p>{@code null} nghĩa là dùng mã suy từ status, như cũ.
     */
    private final String code;

    public ProblemException(int status, String title) {
        this(status, title, (Map<String, List<String>>) null);
    }

    public ProblemException(int status, String title, Map<String, List<String>> errors) {
        this(status, title, errors, null);
    }

    public ProblemException(int status, String title, Map<String, List<String>> errors, String code) {
        super(title);
        this.status = status;
        this.errors = errors;
        this.code = code;
    }

    /** 410 GONE kèm mã riêng — dành cho endpoint đã đóng theo thiết kế. */
    public static ProblemException gone(String title, String code) {
        return new ProblemException(410, title, null, code);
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

        /**
         * Thêm một lỗi cho một field.
         *
         * <p>Nhiều lỗi trên CÙNG một field thì được giữ hết, không phải chỉ cái đầu tiên. Bản
         * cũ dùng {@code putIfAbsent(field, List.of(message))} nên cái thứ hai trở đi bị nuốt —
         * điều không ai để ý khi mỗi field chỉ sinh ra một lỗi, nhưng
         * {@code ProductReadinessService} thì trả về cả một danh sách vi phạm cho cùng một dòng
         * hàng ("chưa khai quyền lợi" + "chưa khai CLB" + "thiếu thời hạn"). Báo một cái rồi
         * bắt người dùng sửa và thử lại để gặp cái tiếp theo là cách chắc chắn nhất để họ nghĩ
         * mình vừa gây ra một lỗi mới.
         *
         * <p>Kiểu của map vốn đã là {@code List<String>} cho đúng chuyện này; chỉ có phần ghi
         * là chưa dùng tới.
         */
        public Errors add(String field, String message) {
            map.computeIfAbsent(field, k -> new java.util.ArrayList<>()).add(message);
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
