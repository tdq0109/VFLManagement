package vn.vfl.crm.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import vn.vfl.crm.dto.common.ProblemDetails;

import java.io.IOException;

/**
 * 401 for unauthenticated requests.
 *
 * <p>This runs in the security filter chain, before {@code @RestControllerAdvice}, so the
 * ProblemDetails body is written here by hand to keep the 401 shape identical to every
 * other error (BE-02, membership-decisions.md § 9).
 *
 * <p>The {@link AuthenticationException} message is deliberately not echoed: it can name
 * the failing token or filter internals. The caller gets a fixed detail; the specific
 * cause belongs in the log.
 */
@Component
public class JwtAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    public JwtAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        ProblemDetails body = ProblemDetails.builder()
                .status(HttpServletResponse.SC_UNAUTHORIZED)
                .title("Unauthorized")
                .detail("Authentication is required to access this resource")
                .code("UNAUTHENTICATED")
                .traceId(MDC.get("requestId"))
                .build();

        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
