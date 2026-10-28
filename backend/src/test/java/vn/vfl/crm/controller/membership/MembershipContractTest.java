package vn.vfl.crm.controller.membership;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import vn.vfl.crm.dto.membership.MembershipFreezeResponse;
import vn.vfl.crm.dto.membership.MembershipResponse;
import vn.vfl.crm.exception.GlobalExceptionHandler;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.exception.PolicyViolationException;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.exception.StaleVersionException;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.service.membership.MembershipActivationService;
import vn.vfl.crm.service.membership.MembershipFreezeService;
import vn.vfl.crm.service.membership.MembershipGrantService;
import vn.vfl.crm.service.membership.MembershipPackageService;
import vn.vfl.crm.service.membership.UsageAdjustmentService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-02 HTTP contract tests for {@code /api/v1/membership-plans}.
 *
 * <p>Asserts the serialized wire format against the locked BE-00 contract
 * (membership.openapi.yaml + examples/): string ids, decimal-string money,
 * ISO-8601 offset timestamps, nullable keys present, and the ProblemDetails
 * status/code mapping for not-found, state conflict, stale version and policy denial.
 *
 * <p>The security filter chain is excluded: authorization is covered by
 * {@code PermissionEvaluatorTest} (BE-01) and the per-endpoint tickets. What is under
 * test here is the response body, not who may call it.
 */
@WebMvcTest(controllers = MembershipController.class,
        excludeAutoConfiguration = {SecurityAutoConfiguration.class,
                ServletWebSecurityAutoConfiguration.class,
                SecurityFilterAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class})
@Import(GlobalExceptionHandler.class)
class MembershipContractTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MembershipGrantService grantService;
    @MockitoBean
    private MembershipActivationService activationService;
    @MockitoBean
    private MembershipFreezeService freezeService;
    @MockitoBean
    private MembershipPackageService packageService;
    @MockitoBean
    private UsageAdjustmentService usageAdjustmentService;
    @MockitoBean
    private vn.vfl.crm.service.membership.renewal.RenewalOrchestrationService renewalService;
    @MockitoBean
    private vn.vfl.crm.service.membership.MembershipStaffAssignmentService staffAssignmentService;
    @MockitoBean
    private vn.vfl.crm.service.membership.MembershipManagementQueryService managementQueryService;

    /** JwtAuthenticationFilter is a @Component Filter, so @WebMvcTest instantiates it. */
    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    private static final OffsetDateTime T_CREATED =
            OffsetDateTime.of(2026, 1, 28, 14, 30, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime T_ACTIVATED =
            OffsetDateTime.of(2026, 2, 1, 9, 0, 0, 0, ZoneOffset.ofHours(7));

    private static MembershipResponse sample() {
        return MembershipResponse.builder()
                // Beyond 2^53: proves the id survives as a string instead of losing precision.
                .id("9007199254740993")
                .membershipNo("MEM-001001")
                .orderItemId("500")
                .productName("Goi Gym 12 Thang - VFL Quan 7")
                .status("active")
                .activatedAt(T_ACTIVATED)
                .validFrom(T_ACTIVATED)
                .validUntil(T_ACTIVATED.plusYears(1))
                .maxParticipants(1)
                .activationPaymentRatio(new BigDecimal("0.500000"))
                .instanceNo(1)
                .notes(null)
                .createdAt(T_CREATED)
                .build();
    }

    // ── Success payloads ────────────────────────────────────────────────

    @Test
    @DisplayName("detail: ids are strings, money is a decimal string, timestamps keep their offset")
    void detailMatchesContract() throws Exception {
        given(grantService.getById(anyLong())).willReturn(sample());

        mockMvc.perform(get("/api/v1/membership-plans/1001"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.id").isString())
                .andExpect(jsonPath("$.data.orderItemId").isString())
                .andExpect(jsonPath("$.data.activationPaymentRatio").isString())
                .andExpect(jsonPath("$.data.activationPaymentRatio").value("0.500000"))
                .andExpect(jsonPath("$.data.activatedAt").value("2026-02-01T09:00:00+07:00"))
                .andExpect(jsonPath("$.data.createdAt").value("2026-01-28T14:30:00+07:00"))
                .andExpect(jsonPath("$.data.status").value("active"))
                .andExpect(jsonPath("$.data.maxParticipants").value(1));
    }

    @Test
    @DisplayName("detail: nullable keys stay present so FE key access is stable")
    void nullableFieldsArePresent() throws Exception {
        given(grantService.getById(anyLong())).willReturn(sample());

        mockMvc.perform(get("/api/v1/membership-plans/1001"))
                .andExpect(status().isOk())
                // jsonPath() treats a JSON null as absent, so assert the raw body: the key
                // must be emitted with a null value, not dropped.
                .andExpect(content().string(containsString("\"notes\":null")));
    }

    @Test
    @DisplayName("detail: no entity internals leak (tenant, snapshots, order graph)")
    void noEntityInternalsLeak() throws Exception {
        given(grantService.getById(anyLong())).willReturn(sample());

        mockMvc.perform(get("/api/v1/membership-plans/1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tenant").doesNotExist())
                .andExpect(jsonPath("$.data.orderItem").doesNotExist())
                .andExpect(jsonPath("$.data.maxParticipantsSnapshot").doesNotExist())
                .andExpect(jsonPath("$.data.cancelCutoffMinutesSnapshot").doesNotExist())
                .andExpect(jsonPath("$.data.previousMembership").doesNotExist())
                .andExpect(jsonPath("$.data.updatedAt").doesNotExist());
    }

    @Test
    @DisplayName("list: PageResponse envelope keeps the locked 0-based page shape")
    void listEnvelopeMatchesContract() throws Exception {
        // The controller now takes an optional customerId; null means "the whole tenant",
        // which is the shape this envelope test is about.
        given(grantService.list(any(), any())).willReturn(
                new PageImpl<>(List.of(sample()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/membership-plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content[0].id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.last").value(true));
    }

    @Test
    @DisplayName("freeze: returns FreezeResponse DTO, never the JPA entity")
    void freezeReturnsDto() throws Exception {
        given(freezeService.requestFreeze(anyLong(), any())).willReturn(
                MembershipFreezeResponse.builder()
                        .id("77")
                        .membershipId("1001")
                        .startsAt(T_ACTIVATED)
                        .endsAt(T_ACTIVATED.plusDays(30))
                        .status("pending")
                        .reason("Chan thuong")
                        .requestedByName("Nguyen Thi Hong")
                        .approvedByName(null)
                        .approvedAt(null)
                        .createdAt(T_CREATED)
                        .build());

        mockMvc.perform(post("/api/v1/membership-plans/1001/freezes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"freezeFrom\":\"2026-02-01T09:00:00+07:00\","
                                + "\"freezeTo\":\"2026-03-03T09:00:00+07:00\",\"reason\":\"Chan thuong\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").isString())
                .andExpect(jsonPath("$.data.membershipId").value("1001"))
                .andExpect(jsonPath("$.data.startsAt").value("2026-02-01T09:00:00+07:00"))
                .andExpect(jsonPath("$.data.tenant").doesNotExist())
                .andExpect(jsonPath("$.data.membership").doesNotExist())
                .andExpect(jsonPath("$.data.requestedBy").doesNotExist())
                .andExpect(jsonPath("$.data.updatedAt").doesNotExist());
    }

    // ── Error contract ──────────────────────────────────────────────────

    @Test
    @DisplayName("not found -> 404 ProblemDetails with a resource-specific code")
    void notFoundIsProblemDetails() throws Exception {
        willThrow(new ResourceNotFoundException("Membership", 1001L))
                .given(grantService).getById(anyLong());

        mockMvc.perform(get("/api/v1/membership-plans/1001"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("Membership 1001 not found"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.errors").doesNotExist());
    }

    @Test
    @DisplayName("wrong state -> 409, distinct from 404 and from stale version")
    void stateConflictIsConflict() throws Exception {
        willThrow(new StateConflictException("MEMBERSHIP_NOT_PENDING",
                "Only pending memberships can be activated. Current status: active"))
                .given(activationService).activate(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-plans/1001/activate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("MEMBERSHIP_NOT_PENDING"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("stale version -> 409 STALE_VERSION")
    void staleVersionIsConflict() throws Exception {
        willThrow(new StaleVersionException(T_ACTIVATED, T_CREATED))
                .given(activationService).activate(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-plans/1001/activate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    @DisplayName("policy denial -> 422, not 400 and not 409")
    void policyViolationIsUnprocessable() throws Exception {
        willThrow(new PolicyViolationException("FREEZE_COUNT_LIMIT_REACHED", "Freeze count limit reached: 2"))
                .given(freezeService).requestFreeze(anyLong(), any());

        mockMvc.perform(post("/api/v1/membership-plans/1001/freezes")
                        .contentType(MediaType.APPLICATION_JSON)
                        // BE-08 made `reason` required (the column is NOT NULL), so the body
                        // must carry one for the request to reach the service at all.
                        .content("{\"freezeFrom\":\"2026-02-01T09:00:00+07:00\","
                                + "\"freezeTo\":\"2026-03-03T09:00:00+07:00\","
                                + "\"reason\":\"Chan thuong\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.code").value("FREEZE_COUNT_LIMIT_REACHED"));
    }

    @Test
    @DisplayName("bean validation -> 400 with errors keyed by request field")
    void validationErrorsAreKeyedByField() throws Exception {
        mockMvc.perform(post("/api/v1/membership-plans/1001/freezes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.freezeFrom").isArray())
                .andExpect(jsonPath("$.errors.freezeTo").isArray())
                .andExpect(jsonPath("$.errors.reason").isArray())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    @DisplayName("non-numeric path id -> 400 TYPE_MISMATCH, not 500")
    void badPathVariableIsBadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/membership-plans/not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("TYPE_MISMATCH"))
                .andExpect(jsonPath("$.errors.id").isArray());
    }

    @Test
    @DisplayName("malformed JSON body -> 400 without echoing the parser detail")
    void malformedBodyIsBadRequest() throws Exception {
        mockMvc.perform(post("/api/v1/membership-plans/1001/freezes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("Request body is missing or malformed"));
    }

    @Test
    @DisplayName("X-Request-Id is echoed into traceId for correlation")
    void traceIdComesFromRequestHeader() throws Exception {
        willThrow(new ResourceNotFoundException("Membership", 1001L))
                .given(grantService).getById(anyLong());

        mockMvc.perform(get("/api/v1/membership-plans/1001").header("X-Request-Id", "req-be02-check"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.traceId").value("req-be02-check"));
    }
}
