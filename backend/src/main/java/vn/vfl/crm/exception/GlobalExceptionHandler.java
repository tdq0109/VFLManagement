package vn.vfl.crm.exception;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import vn.vfl.crm.dto.common.ProblemDetails;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Global exception handler returning ProblemDetails (RFC 7807).
 *
 * <p>Status contract (membership-decisions.md § 9):
 * <ul>
 *   <li>400 — invalid input / field validation</li>
 *   <li>401 — not authenticated (also {@link vn.vfl.crm.security.JwtAuthenticationEntryPoint})</li>
 *   <li>403 — authenticated but the action is forbidden at this scope</li>
 *   <li>404 — entity missing, or outside the caller's tenant/scope</li>
 *   <li>409 — state conflict, stale version, idempotency conflict</li>
 *   <li>422 — a business policy prevents the action</li>
 *   <li>500 — unexpected only; never a mapped domain condition</li>
 * </ul>
 *
 * <p>Every response carries {@code traceId} from MDC. SQL, parser detail and stack
 * traces are logged, never returned to the client.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ═══════════════════════════════════════════════════════════════
    // 400 — Validation & bad input
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetails> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, List<String>> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .collect(Collectors.groupingBy(
                        FieldError::getField,
                        LinkedHashMap::new,
                        Collectors.mapping(fe -> fe.getDefaultMessage() != null
                                ? fe.getDefaultMessage() : "invalid", Collectors.toList())));
        return respond(HttpStatus.BAD_REQUEST, "Validation failed", "VALIDATION_ERROR", fieldErrors);
    }

    /**
     * Bean validation on {@code @RequestParam} / {@code @PathVariable}. Spring 6.1+
     * raises this instead of {@link ConstraintViolationException} for controller methods.
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetails> handleHandlerMethodValidation(HandlerMethodValidationException ex) {
        Map<String, List<String>> fieldErrors = new LinkedHashMap<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            collect(fieldErrors, result);
        }
        return respond(HttpStatus.BAD_REQUEST, "Validation failed", "VALIDATION_ERROR", fieldErrors);
    }

    /** Service-detected field error — same shape as bean validation (BE-03). */
    @ExceptionHandler(FieldValidationException.class)
    public ResponseEntity<ProblemDetails> handleFieldValidation(FieldValidationException ex) {
        return respond(HttpStatus.BAD_REQUEST, "Validation failed", "VALIDATION_ERROR", ex.getErrors());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetails> handleConstraintViolation(ConstraintViolationException ex) {
        Map<String, List<String>> fieldErrors = new LinkedHashMap<>();
        if (ex.getConstraintViolations() != null) {
            ex.getConstraintViolations().forEach(violation -> {
                String path = String.valueOf(violation.getPropertyPath());
                int dot = path.lastIndexOf('.');
                String field = dot >= 0 ? path.substring(dot + 1) : path;
                fieldErrors.computeIfAbsent(field, key -> new ArrayList<>()).add(violation.getMessage());
            });
        }
        return respond(HttpStatus.BAD_REQUEST, "Validation failed", "VALIDATION_ERROR", fieldErrors);
    }

    /** A non-numeric id such as {@code /membership-plans/abc} is client error, not a 500. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetails> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        String required = ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "unknown";
        Map<String, List<String>> fieldErrors = Map.of(
                ex.getName(), List.of("Expected a value of type " + required));
        return respond(HttpStatus.BAD_REQUEST,
                "Invalid value for parameter " + ex.getName(), "TYPE_MISMATCH", fieldErrors);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetails> handleMissingParam(MissingServletRequestParameterException ex) {
        Map<String, List<String>> fieldErrors = Map.of(
                ex.getParameterName(), List.of("Required parameter is missing"));
        return respond(HttpStatus.BAD_REQUEST,
                "Required parameter " + ex.getParameterName() + " is missing",
                "MISSING_PARAMETER", fieldErrors);
    }

    /** Malformed body: the parser message can carry payload fragments, so it is only logged. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetails> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.debug("Unreadable request body: {}", ex.getMessage());
        return respond(HttpStatus.BAD_REQUEST, "Request body is missing or malformed", "MALFORMED_REQUEST");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetails> handleIllegalArgument(IllegalArgumentException ex) {
        return respond(HttpStatus.BAD_REQUEST, ex.getMessage(), "BAD_REQUEST");
    }

    @ExceptionHandler(TenantNotFoundException.class)
    public ResponseEntity<ProblemDetails> handleTenantNotFound(TenantNotFoundException ex) {
        return respond(HttpStatus.BAD_REQUEST, ex.getMessage(), "TENANT_NOT_FOUND");
    }

    // ═══════════════════════════════════════════════════════════════
    // 401 — Authentication
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ProblemDetails> handleBadCredentials(BadCredentialsException ex) {
        return respond(HttpStatus.UNAUTHORIZED, "Invalid login or password", "BAD_CREDENTIALS");
    }

    @ExceptionHandler(TokenRefreshException.class)
    public ResponseEntity<ProblemDetails> handleTokenRefresh(TokenRefreshException ex) {
        return respond(HttpStatus.UNAUTHORIZED, ex.getMessage(), "TOKEN_REFRESH_FAILED");
    }

    // ═══════════════════════════════════════════════════════════════
    // 403 — Authorization
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetails> handleAccessDenied(AccessDeniedException ex) {
        return respond(HttpStatus.FORBIDDEN, "Access denied", "ACCESS_DENIED");
    }

    @ExceptionHandler(DisabledException.class)
    public ResponseEntity<ProblemDetails> handleDisabled(DisabledException ex) {
        return respond(HttpStatus.FORBIDDEN, "Account is disabled", "ACCOUNT_DISABLED");
    }

    @ExceptionHandler(InsufficientScopeException.class)
    public ResponseEntity<ProblemDetails> handleInsufficientScope(InsufficientScopeException ex) {
        return respond(HttpStatus.FORBIDDEN, ex.getMessage(), "INSUFFICIENT_PERMISSION");
    }

    // ═══════════════════════════════════════════════════════════════
    // 404 — Not found (missing, or outside tenant/scope)
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ProblemDetails> handleNotFound(ResourceNotFoundException ex) {
        return respond(HttpStatus.NOT_FOUND, ex.getMessage(), ex.getCode());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetails> handleNoResource(NoResourceFoundException ex) {
        return respond(HttpStatus.NOT_FOUND, "No endpoint for this path", "ENDPOINT_NOT_FOUND");
    }

    // ═══════════════════════════════════════════════════════════════
    // 405 / 415 — Request shape
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetails> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return respond(HttpStatus.METHOD_NOT_ALLOWED,
                "Method " + ex.getMethod() + " is not supported for this endpoint", "METHOD_NOT_ALLOWED");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetails> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException ex) {
        return respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Content type is not supported; use application/json", "UNSUPPORTED_MEDIA_TYPE");
    }

    // ═══════════════════════════════════════════════════════════════
    // 409 — Conflict (stale, state, idempotency, constraint)
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(StaleVersionException.class)
    public ResponseEntity<ProblemDetails> handleStaleVersion(StaleVersionException ex) {
        return respond(HttpStatus.CONFLICT, ex.getMessage(), "STALE_VERSION");
    }

    /** JPA/Spring optimistic locking maps onto the same STALE_VERSION contract. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetails> handleOptimisticLocking(OptimisticLockingFailureException ex) {
        log.warn("Optimistic locking failure: {}", ex.getMessage());
        return respond(HttpStatus.CONFLICT,
                "The record has been modified since you last loaded it. Please reload and try again.",
                "STALE_VERSION");
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ProblemDetails> handleIdempotencyConflict(IdempotencyConflictException ex) {
        return respond(HttpStatus.CONFLICT, ex.getMessage(), "IDEMPOTENCY_CONFLICT");
    }

    @ExceptionHandler(StateConflictException.class)
    public ResponseEntity<ProblemDetails> handleStateConflict(StateConflictException ex) {
        return respond(HttpStatus.CONFLICT, ex.getMessage(), ex.getCode());
    }

    /** DB constraint names and SQL stay in the log, never on the wire. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetails> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.error("Data integrity violation: {}", ex.getMessage(), ex);
        return respond(HttpStatus.CONFLICT, "A conflicting record already exists", "DATA_CONFLICT");
    }

    // ═══════════════════════════════════════════════════════════════
    // 422 — Policy violation
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(PolicyViolationException.class)
    public ResponseEntity<ProblemDetails> handlePolicyViolation(PolicyViolationException ex) {
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), ex.getCode());
    }

    // ═══════════════════════════════════════════════════════════════
    // ProblemException — lỗi nghiệp vụ mang sẵn mã trạng thái
    // ═══════════════════════════════════════════════════════════════

    /**
     * Ánh xạ {@link ProblemException} sang envelope {@link ProblemDetails} đã khóa.
     *
     * <p>Nhánh tdq0109 mang theo {@code ProblemException} và một
     * {@code ProblemDetailsHandler} riêng để xử lý nó — nhưng handler đó khai
     * {@code @RestControllerAdvice(assignableTypes = {LeadFlowController.class})}, tức là chỉ
     * áp cho đúng một controller. Sau tích hợp, {@code ContractPricingController} và mọi
     * controller mới dùng cùng lớp ngoại lệ đó sẽ rơi vào catch-all và trả 500 cho những lỗi
     * hoàn toàn bình thường: vượt trần 30% (409), thiếu quyền giảm tay (403), thiếu lý do (422).
     *
     * <p>Handler này lấp chỗ đó mà không đụng vào handler của Lead: hai advice có phạm vi khác
     * nhau, {@code ProblemDetailsHandler} ở {@code HIGHEST_PRECEDENCE} nên vẫn thắng cho
     * {@code LeadFlowController}, còn phần còn lại của ứng dụng có một error contract duy nhất.
     */
    @ExceptionHandler(ProblemException.class)
    public ResponseEntity<ProblemDetails> handleProblem(ProblemException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatus());
        if (status == null) {
            status = HttpStatus.BAD_REQUEST;
        }
        // Mã riêng thắng mã suy từ status — xem ProblemException.code.
        String ma = ex.getCode() != null ? ex.getCode() : maCua(status);
        return respond(status, ex.getMessage(), ma, ex.getErrors());
    }

    /** Mã lỗi theo trạng thái, khớp bộ mã các handler khác đang dùng. */
    private static String maCua(HttpStatus status) {
        return switch (status) {
            case FORBIDDEN -> "FORBIDDEN";
            case NOT_FOUND -> "NOT_FOUND";
            case CONFLICT -> "STATE_CONFLICT";
            case UNPROCESSABLE_ENTITY -> "POLICY_VIOLATION";
            case UNAUTHORIZED -> "UNAUTHENTICATED";
            case GONE -> "GONE";
            default -> "VALIDATION_ERROR";
        };
    }

    // ═══════════════════════════════════════════════════════════════
    // Spring-declared status (keeps ResponseStatusException semantics)
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(ErrorResponseException.class)
    public ResponseEntity<ProblemDetails> handleErrorResponse(ErrorResponseException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return respond(status, status.getReasonPhrase(), "HTTP_" + status.value());
    }

    // ═══════════════════════════════════════════════════════════════
    // 500 — Catch-all (never leak internals)
    // ═══════════════════════════════════════════════════════════════

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetails> handleGeneral(Exception ex) {
        log.error("Unhandled exception: {}", ex.getMessage(), ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR,
                "An unexpected error occurred", "INTERNAL_ERROR");
    }

    // ═══════════════════════════════════════════════════════════════
    // Helpers
    // ═══════════════════════════════════════════════════════════════

    private static void collect(Map<String, List<String>> target, ParameterValidationResult result) {
        String field = result.getMethodParameter().getParameterName();
        if (field == null) {
            field = "parameter" + result.getMethodParameter().getParameterIndex();
        }
        for (MessageSourceResolvable error : result.getResolvableErrors()) {
            target.computeIfAbsent(field, key -> new ArrayList<>())
                    .add(error.getDefaultMessage() != null ? error.getDefaultMessage() : "invalid");
        }
    }

    private ResponseEntity<ProblemDetails> respond(HttpStatus status, String detail, String code) {
        return respond(status, detail, code, null);
    }

    private ResponseEntity<ProblemDetails> respond(HttpStatus status, String detail, String code,
                                                    Map<String, List<String>> errors) {
        ProblemDetails body = ProblemDetails.builder()
                .status(status.value())
                .title(status.getReasonPhrase())
                .detail(detail)
                .code(code)
                .errors(errors)
                .traceId(MDC.get("requestId"))
                .build();
        return ResponseEntity.status(status).body(body);
    }
}
