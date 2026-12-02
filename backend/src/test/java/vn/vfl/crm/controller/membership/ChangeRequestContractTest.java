package vn.vfl.crm.controller.membership;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.vfl.crm.dto.membership.ChangeRequestResponse;
import vn.vfl.crm.exception.GlobalExceptionHandler;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.service.membership.ChangeRequestService;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-02 HTTP contract tests for {@code /api/v1/membership-change-requests}.
 *
 * <p>The controller used to serialize {@code MembershipChangeRequest} straight from JPA.
 * These tests pin the replacement DTO: contract field set, string ids, offset timestamps,
 * nullable keys present, and no tenant/user/membership object graph on the wire.
 */
@WebMvcTest(controllers = ChangeRequestController.class,
        excludeAutoConfiguration = {SecurityAutoConfiguration.class,
                ServletWebSecurityAutoConfiguration.class,
                SecurityFilterAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class})
@Import(GlobalExceptionHandler.class)
class ChangeRequestContractTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ChangeRequestService changeRequestService;
    @MockitoBean
    private vn.vfl.crm.service.membership.apply.ChangeRequestApplyDispatcher applyDispatcher;
    @MockitoBean
    private vn.vfl.crm.service.membership.NangCapGoiService nangCapGoiService;
    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    private static final OffsetDateTime REQUESTED_AT =
            OffsetDateTime.of(2026, 9, 15, 14, 30, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime DECIDED_AT =
            OffsetDateTime.of(2026, 9, 16, 10, 0, 0, 0, ZoneOffset.ofHours(7));

    /** Mirrors the locked fixture docs/contracts/examples/change-request-response.json. */
    private static ChangeRequestResponse sample() {
        return ChangeRequestResponse.builder()
                .id("300")
                .membershipId("1001")
                .requestType("extension")
                .status("approved")
                .reason("Khach hang yeu cau gia han them 3 thang")
                .requestedByName("Nguyen Thi Hong (Sale)")
                .requestedAt(REQUESTED_AT)
                .effectiveAt(OffsetDateTime.of(2027, 2, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7)))
                .proposedValidUntil(OffsetDateTime.of(2027, 5, 1, 0, 0, 0, 0, ZoneOffset.ofHours(7)))
                .newCustomerId(null)
                .oldParticipantId(null)
                .targetProductVersionId(null)
                .decidedByName("Tran Van Minh (QL CLB)")
                .decidedAt(DECIDED_AT)
                .decisionReason("Phe duyet theo policy gia han")
                .appliedAt(null)
                .updatedAt(DECIDED_AT)
                .idempotencyKey("ext:1001:b2c3d4e5-f6a7-8901-bcde-f12345678901")
                .build();
    }

    private static final String VALID_BODY =
            "{\"requestType\":\"extension\",\"membershipId\":1001,\"reason\":\"Gia han\","
                    + "\"expectedVersion\":\"2026-09-01T10:00:00+07:00\","
                    + "\"idempotencyKey\":\"ext:1001:abc\"}";

    // ── Success payloads ────────────────────────────────────────────────

    @Test
    @DisplayName("submit: response matches the locked change-request fixture")
    void submitMatchesFixture() throws Exception {
        given(changeRequestService.submit(any())).willReturn(sample());

        mockMvc.perform(post("/api/v1/membership-change-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value("300"))
                .andExpect(jsonPath("$.data.membershipId").value("1001"))
                .andExpect(jsonPath("$.data.requestType").value("extension"))
                .andExpect(jsonPath("$.data.status").value("approved"))
                .andExpect(jsonPath("$.data.requestedAt").value("2026-09-15T14:30:00+07:00"))
                .andExpect(jsonPath("$.data.proposedValidUntil").value("2027-05-01T00:00:00+07:00"))
                .andExpect(jsonPath("$.data.decidedByName").value("Tran Van Minh (QL CLB)"))
                .andExpect(jsonPath("$.data.idempotencyKey")
                        .value("ext:1001:b2c3d4e5-f6a7-8901-bcde-f12345678901"));
    }

    @Test
    @DisplayName("submit: contract-declared but unpopulated keys are emitted as null, not dropped")
    void nullableContractKeysArePresent() throws Exception {
        given(changeRequestService.submit(any())).willReturn(sample());

        mockMvc.perform(post("/api/v1/membership-change-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"newCustomerId\":null")))
                .andExpect(content().string(containsString("\"oldParticipantId\":null")))
                .andExpect(content().string(containsString("\"targetProductVersionId\":null")))
                .andExpect(content().string(containsString("\"appliedAt\":null")));
    }

    @Test
    @DisplayName("submit: no entity graph, no raw proposal JSONB, no internal version token")
    void noEntityGraphLeaks() throws Exception {
        given(changeRequestService.submit(any())).willReturn(sample());

        mockMvc.perform(post("/api/v1/membership-change-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tenant").doesNotExist())
                .andExpect(jsonPath("$.data.membership").doesNotExist())
                .andExpect(jsonPath("$.data.requestedBy").doesNotExist())
                .andExpect(jsonPath("$.data.decidedBy").doesNotExist())
                .andExpect(jsonPath("$.data.newCustomer").doesNotExist())
                .andExpect(jsonPath("$.data.appliedChange").doesNotExist())
                .andExpect(jsonPath("$.data.proposal").doesNotExist())
                .andExpect(jsonPath("$.data.expectedMembershipUpdatedAt").doesNotExist())
                .andExpect(jsonPath("$.data.replacementMembership").doesNotExist());
    }

    @Test
    @DisplayName("list: ApiResponse + PageResponse envelope is unchanged")
    void listEnvelope() throws Exception {
        given(changeRequestService.list(any(), any(), any())).willReturn(
                new PageImpl<>(List.of(sample()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/membership-change-requests").param("status", "approved"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value("300"))
                .andExpect(jsonPath("$.data.content[0].tenant").doesNotExist())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    // ── Error contract ──────────────────────────────────────────────────

    @Test
    @DisplayName("forbidden is 403 INSUFFICIENT_PERMISSION, distinct from 404")
    void forbiddenIsDistinctFromNotFound() throws Exception {
        willThrow(new InsufficientScopeException("MEMBERSHIP_APPROVE", 7L))
                .given(changeRequestService).approve(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-change-requests/300/approve"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.title").value("Forbidden"))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_PERMISSION"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("out-of-tenant id is 404, not 403 — existence is not disclosed")
    void outOfTenantIsNotFound() throws Exception {
        willThrow(new ResourceNotFoundException("ChangeRequest", 300L))
                .given(changeRequestService).approve(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-change-requests/300/approve"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("CHANGEREQUEST_NOT_FOUND"));
    }

    @Test
    @DisplayName("approving a decided request is 409, not 500")
    void wrongStateIsConflictNotServerError() throws Exception {
        willThrow(new StateConflictException("CHANGE_REQUEST_NOT_PENDING",
                "Only requested changes can be approved. Current status: rejected"))
                .given(changeRequestService).approve(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-change-requests/300/approve"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CHANGE_REQUEST_NOT_PENDING"))
                .andExpect(jsonPath("$.detail")
                        .value("Only requested changes can be approved. Current status: rejected"));
    }

    @Test
    @DisplayName("missing body fields produce field-keyed 400 errors")
    void validationErrorKeys() throws Exception {
        mockMvc.perform(post("/api/v1/membership-change-requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.requestType").isArray())
                .andExpect(jsonPath("$.errors.membershipId").isArray())
                .andExpect(jsonPath("$.errors.expectedVersion").isArray())
                .andExpect(jsonPath("$.errors.idempotencyKey").isArray());
    }

    @Test
    @DisplayName("reject without a reason is a 400 field error (BE-09 moved reason into the body)")
    void missingRejectReasonIsBadRequest() throws Exception {
        // BE-00 registered the move of `reason` from a query param into the body; BE-09 did it.
        // The service now raises a `reason` field error instead of MISSING_PARAMETER.
        willThrow(new vn.vfl.crm.exception.FieldValidationException(
                "reason", "Lý do là bắt buộc khi từ chối"))
                .given(changeRequestService).reject(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-change-requests/300/reject"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.reason").isArray());
    }

    @Test
    @DisplayName("error bodies never carry SQL or stack traces")
    void errorsDoNotLeakInternals() throws Exception {
        willThrow(new IllegalStateException("could not execute statement; SQL [insert into memberships]"))
                .given(changeRequestService).approve(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-change-requests/300/approve").param("reason", "ok"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("SQL"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("insert into"))));
    }
}
