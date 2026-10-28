package vn.vfl.crm.dto.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;

import java.util.List;
import java.util.Map;

/**
 * RFC 7807 ProblemDetails — standard error response for the entire API.
 * <p>
 * Contract: membership-decisions.md § 9, membership.openapi.yaml ProblemDetails schema.
 * <pre>
 * { status, title, detail, code, errors?, traceId }
 * </pre>
 */
@Getter @Setter
@NoArgsConstructor @AllArgsConstructor
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProblemDetails {

    /** HTTP status code (e.g. 400, 404, 409). */
    private int status;

    /** Short human-readable summary (e.g. "Bad Request", "Not Found"). */
    private String title;

    /** Longer human-readable explanation. Never contains SQL or stack traces. */
    private String detail;

    /** Machine-readable error code (e.g. VALIDATION_ERROR, MEMBER_NOT_FOUND). */
    private String code;

    /**
     * Field-level validation errors. Key = field name, value = list of error messages.
     * Only present for 400 validation errors; null/absent otherwise.
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private Map<String, List<String>> errors;

    /** Request trace ID for correlation. Always present. */
    private String traceId;
}
