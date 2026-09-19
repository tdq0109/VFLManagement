package vn.vfl.crm.controller.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.vfl.crm.dto.access.AccessTokenResponse;
import vn.vfl.crm.dto.access.AccessVisitResponse;
import vn.vfl.crm.dto.access.CheckInResponse;
import vn.vfl.crm.exception.GlobalExceptionHandler;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.service.access.AccessTokenService;
import vn.vfl.crm.service.access.CheckInService;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-02 HTTP contract tests for {@code /api/v1/access}.
 *
 * <p>The token and visit endpoints used to serialize JPA entities directly, which put
 * {@code tokenHash} — credential material — on the wire. These tests pin the DTO
 * whitelist and the error contract.
 */
@WebMvcTest(controllers = AccessController.class,
        excludeAutoConfiguration = {SecurityAutoConfiguration.class,
                ServletWebSecurityAutoConfiguration.class,
                SecurityFilterAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class})
@Import(GlobalExceptionHandler.class)
class AccessContractTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AccessTokenService tokenService;
    @MockitoBean
    private CheckInService checkInService;
    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    private static final OffsetDateTime ISSUED_AT =
            OffsetDateTime.of(2026, 9, 18, 8, 15, 0, 0, ZoneOffset.ofHours(7));

    @Test
    @DisplayName("issue token: returns the DTO and never the token hash")
    void issueTokenNeverLeaksHash() throws Exception {
        given(tokenService.issueToken(any())).willReturn(
                AccessTokenResponse.builder()
                        .id("9007199254740993")
                        .participantId("42")
                        .tokenType("qr")
                        .issuedAt(ISSUED_AT)
                        .expiresAt(ISSUED_AT.plusDays(30))
                        .build());

        mockMvc.perform(post("/api/v1/access/tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"participantId\":42,\"tokenType\":\"qr\",\"tokenValue\":\"secret-qr-value\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").isString())
                .andExpect(jsonPath("$.data.id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.participantId").value("42"))
                .andExpect(jsonPath("$.data.tokenType").value("qr"))
                .andExpect(jsonPath("$.data.issuedAt").value("2026-09-18T08:15:00+07:00"))
                .andExpect(jsonPath("$.data.tokenHash").doesNotExist())
                .andExpect(jsonPath("$.data.tenant").doesNotExist())
                .andExpect(jsonPath("$.data.participant").doesNotExist())
                // The submitted secret must not be reflected back in any form.
                .andExpect(content().string(not(containsString("secret-qr-value"))));
    }

    @Test
    @DisplayName("check-in: visitId and participantId are strings")
    void checkInIdsAreStrings() throws Exception {
        given(checkInService.checkIn(any())).willReturn(
                CheckInResponse.builder()
                        .allowed(true)
                        .visitId("9007199254740993")
                        .participantId("42")
                        .membershipNo("MEM-001001")
                        .checkedInAt(ISSUED_AT)
                        .build());

        mockMvc.perform(post("/api/v1/access/check-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenValue\":\"abc\",\"branchId\":7,\"deviceCode\":\"GATE-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed").value(true))
                .andExpect(jsonPath("$.data.visitId").isString())
                .andExpect(jsonPath("$.data.visitId").value("9007199254740993"))
                .andExpect(jsonPath("$.data.participantId").isString())
                .andExpect(jsonPath("$.data.checkedInAt").value("2026-09-18T08:15:00+07:00"));
    }

    @Test
    @DisplayName("check-in denied: still 200 with allowed=false and a reason (not an HTTP error)")
    void deniedCheckInIsBusinessOutcomeNotHttpError() throws Exception {
        given(checkInService.checkIn(any())).willReturn(
                CheckInResponse.builder().allowed(false).reason("Token revoked")
                        .reasonCode("TOKEN_REVOKED").build());

        mockMvc.perform(post("/api/v1/access/check-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tokenValue\":\"abc\",\"branchId\":7}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allowed").value(false))
                .andExpect(jsonPath("$.data.reason").value("Token revoked"))
                // [BE-11] The reception screen branches on reasonCode, not on the text.
                .andExpect(jsonPath("$.data.reasonCode").value("TOKEN_REVOKED"));
    }

    @Test
    @DisplayName("active visits: paginated DTOs, no branch/customer/entitlement graph")
    void activeVisitsReturnDtoList() throws Exception {
        // [BE-11] Paginated: a busy club's open visits are unbounded.
        given(checkInService.activeVisits(anyLong(), any())).willReturn(
                new org.springframework.data.domain.PageImpl<>(List.of(
                        AccessVisitResponse.builder()
                                .id("501")
                                .participantId("42")
                                .branchId("7")
                                .entitlementId(null)
                                .checkedInAt(ISSUED_AT)
                                .checkedOutAt(null)
                                .build()),
                        org.springframework.data.domain.PageRequest.of(0, 50), 1));

        mockMvc.perform(get("/api/v1/access/active-visits").param("branchId", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value("501"))
                .andExpect(jsonPath("$.data.content[0].branchId").value("7"))
                .andExpect(jsonPath("$.data.content[0].tenant").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].branch").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].customer").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].token").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].checkinBy").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(content().string(containsString("\"checkedOutAt\":null")));
    }

    @Test
    @DisplayName("active visits without branchId is 400 MISSING_PARAMETER, not 500")
    void missingBranchIdIsBadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/access/active-visits"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_PARAMETER"))
                .andExpect(jsonPath("$.errors.branchId").isArray());
    }

    @Test
    @DisplayName("revoking another tenant's token is 404, not 200")
    void revokeOutOfTenantIsNotFound() throws Exception {
        willThrow(new ResourceNotFoundException("AccessToken", 999L))
                .given(tokenService).revokeToken(anyLong());

        mockMvc.perform(delete("/api/v1/access/tokens/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("ACCESSTOKEN_NOT_FOUND"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }
}
