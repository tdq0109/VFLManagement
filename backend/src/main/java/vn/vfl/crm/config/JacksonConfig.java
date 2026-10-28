package vn.vfl.crm.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Jackson 2 ObjectMapper used by code that serializes JSON by hand:
 * {@code AuditService} payloads, {@code TenantSettingsService} tenant settings,
 * refresh-token records in {@code AuthService}, and the 401 body written by
 * {@code JwtAuthenticationEntryPoint}.
 *
 * <p>HTTP request/response bodies do <strong>not</strong> go through this bean.
 * Both Jackson 2 and Jackson 3 ({@code tools.jackson}) are on the classpath and
 * Spring Boot 4 prefers Jackson 3 for message conversion, so controller payloads
 * are written by the auto-configured Jackson 3 {@code JsonMapper}.
 *
 * <p>BE-02: a bare {@code new ObjectMapper()} writes {@code OffsetDateTime} as a
 * numeric timestamp, which contradicts the ISO-8601-with-offset rule in
 * membership-decisions.md § 5. The date features below are set explicitly so the
 * hand-written JSON matches the wire contract.
 */
@Configuration
public class JacksonConfig {

    @Bean
    public ObjectMapper objectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.findAndRegisterModules();
        mapper.disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);
        // ISO-8601 strings, not epoch numbers, and keep the original offset.
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.disable(SerializationFeature.WRITE_DATE_TIMESTAMPS_AS_NANOSECONDS);
        mapper.disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE);
        return mapper;
    }
}
