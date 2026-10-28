package vn.vfl.crm.config;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.UUID;

/**
 * Sets MDC "requestId" for every request so ProblemDetails.traceId
 * is always populated. Reads X-Request-Id header if present, otherwise
 * generates a short UUID.
 */
@Component
@Order(1)
public class RequestIdFilter implements Filter {

    private static final String MDC_KEY = "requestId";
    private static final String HEADER = "X-Request-Id";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response,
                         FilterChain chain) throws IOException, ServletException {
        try {
            String requestId = null;
            if (request instanceof HttpServletRequest http) {
                requestId = http.getHeader(HEADER);
            }
            if (requestId == null || requestId.isBlank()) {
                requestId = UUID.randomUUID().toString().substring(0, 8);
            }
            MDC.put(MDC_KEY, requestId);
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }
}
