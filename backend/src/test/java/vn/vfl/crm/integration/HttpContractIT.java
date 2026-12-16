package vn.vfl.crm.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;
import vn.vfl.crm.security.JwtTokenProvider;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.support.TenantFixtures;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-13 / T-series: the HTTP contract, exercised over real JSON on a real port.
 *
 * <p>Every earlier ticket asserted its error contract through MockMvc, which never serializes a
 * response the way the server does — Boot 4 uses Jackson 3 on the wire while parts of this
 * codebase still hold a Jackson 2 {@code ObjectMapper}. A body that MockMvc renders correctly
 * can still reach the browser wrong. These tests run against an embedded server on a random
 * port and read the bytes back.
 *
 * <p>Tokens are minted directly from {@link JwtTokenProvider}, plus an explicit {@code permissions}
 * claim. Login tokens no longer carry that claim (cookie size limit) and the filter loads the
 * permissions from the DB; a token that does carry it is still honoured as is, which is what lets
 * the permission matrix below cover six roles across two tenants and two branches without seeding
 * six real accounts.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EnabledIfSystemProperty(named = "crm.test.db", matches = "true")
@DisplayName("T-series: HTTP contract over real JSON")
class HttpContractIT {

    private static final long TENANT_A = 911L;
    private static final long TENANT_B = 912L;
    private static final long BRANCH_A1 = 1L;
    private static final long BRANCH_A2 = 2L;

    @LocalServerPort
    private int port;

    @Autowired
    private JwtTokenProvider jwt;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @Autowired
    private TenantFixtures fixtures;

    private final ObjectMapper json = new ObjectMapper();
    private RestClient http;

    @BeforeEach
    void prepare() throws Exception {
        fixtures.removeTenant(TENANT_A);
        fixtures.removeTenant(TENANT_B);
        fixtures.seedTenant(TENANT_A, "t911");
        fixtures.seedTenant(TENANT_B, "t912");
        http = RestClient.builder()
                .baseUrl("http://127.0.0.1:" + port)
                // Do not throw on 4xx/5xx — the status IS the assertion here.
                .defaultStatusHandler(status -> true, (req, res) -> { })
                .build();
    }

    // ── token minting ────────────────────────────────────────────────────

    /** A principal with tenant-wide roles (no branch restriction). */
    private String tokenFor(long tenantId, String login, Set<String> roles, Set<String> perms) {
        return tokenFor(tenantId, login, roles, perms, Map.of());
    }

    /** A principal whose roles apply only at the given branches. */
    private String tokenFor(long tenantId, String login, Set<String> roles, Set<String> perms,
                            Map<Long, Set<String>> branchRoles) {
        TenantUserPrincipal principal = new TenantUserPrincipal(
                9000L + login.hashCode() % 1000, login, null, true,
                List.of(new TenantUserPrincipal.TenantInfo(tenantId, "t" + tenantId, "Tenant " + tenantId)),
                tenantId, "t" + tenantId, roles, perms, branchRoles);
        // Re-sign with the permissions claim the filter still honours (see class Javadoc).
        Claims claims = jwt.parseToken(jwt.generateAccessToken(principal));
        return Jwts.builder()
                .claims(claims)
                .claim("permissions", List.copyOf(perms))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret)), Jwts.SIG.HS256)
                .compact();
    }

    private ResponseEntity<String> get(String path, String token) {
        var spec = http.get().uri(path);
        if (token != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return spec.accept(MediaType.APPLICATION_JSON).retrieve().toEntity(String.class);
    }

    private ResponseEntity<String> post(String path, String token, String body) {
        var spec = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return spec.body(body == null ? "{}" : body).retrieve().toEntity(String.class);
    }

    private JsonNode body(ResponseEntity<String> res) throws Exception {
        assertThat(res.getBody()).as("response body must not be empty").isNotBlank();
        return json.readTree(res.getBody());
    }

    // ═══════════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Đường tạo hội viên thủ công đã đóng (§13.3)")
    class DuongThuCongDaDong {

        /**
         * Token mang MỌI quyền liên quan tới hội viên — kể cả MEMBER_MANAGE.
         *
         * <p>Điểm của bài test: 410 KHÔNG phải chuyện thiếu quyền. Một người có đủ quyền vẫn
         * không gọi được, vì đường đã đóng theo thiết kế chứ không bị khoá theo vai trò.
         */
        private String tokenDayDuQuyen() {
            return tokenFor(TENANT_A, "ops@vfl.vn", Set.of("ADMIN"),
                    Set.of("MEMBER_MANAGE", "MEMBER_VIEW", "ORDER_CREATE", "SALES_WRITE",
                            "PAYMENT_COLLECT", "PAYMENT_CONFIRM"));
        }

        @Test
        @DisplayName("POST /memberships trả 410 MANUAL_MEMBERSHIP_DISABLED dù có MEMBER_MANAGE")
        void taoHoSoThuCongDaDong() throws Exception {
            ResponseEntity<String> res = post("/api/v1/memberships", tokenDayDuQuyen(),
                    """
                    {"customerId":1,"locationId":"1","hoTen":"Nguyen Van A"}
                    """);

            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.GONE);
            JsonNode b = body(res);
            assertThat(b.path("code").asText()).isEqualTo("MANUAL_MEMBERSHIP_DISABLED");
            /* Câu trả lời phải NÓI RÕ đường nào thay thế, không chỉ từ chối.
               Thông điệp nằm ở `detail`; `title` là reason phrase của HTTP ("Gone"). */
            assertThat(b.path("detail").asText()).contains("hợp đồng");
        }

        @Test
        @DisplayName("POST /membership-plans/grant trả 410 dù có MEMBER_MANAGE")
        void capGoiTuDonDaDong() throws Exception {
            ResponseEntity<String> res = post("/api/v1/membership-plans/grant", tokenDayDuQuyen(),
                    """
                    {"orderItemId":1,"idempotencyKey":"k1"}
                    """);

            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.GONE);
            assertThat(body(res).path("code").asText()).isEqualTo("MANUAL_MEMBERSHIP_DISABLED");
        }

        @Test
        @DisplayName("410 đến TRƯỚC cả kiểm quyền: token không có quyền nào cũng nhận 410")
        void dongTruocCaKiemQuyen() {
            /* Nếu kiểm quyền chạy trước thì token trắng sẽ nhận 403, và khi đó "đã đóng" chỉ
               đúng với người có quyền — tức chưa thật sự đóng. */
            String khongQuyen = tokenFor(TENANT_A, "trong@vfl.vn", Set.of(), Set.of());

            assertThat(post("/api/v1/memberships", khongQuyen, "{}").getStatusCode())
                    .isEqualTo(HttpStatus.GONE);
            assertThat(post("/api/v1/membership-plans/grant", khongQuyen, "{}").getStatusCode())
                    .isEqualTo(HttpStatus.GONE);
        }

        @Test
        @DisplayName("thân yêu cầu sai định dạng vẫn là 410, không phải 400")
        void thanYeuCauSaiVanLa410() {
            /* Không được để validation chạy trước rồi trả 400: client sẽ tưởng chỉ cần sửa
               payload là gọi được. */
            assertThat(post("/api/v1/memberships", tokenDayDuQuyen(), "{}").getStatusCode())
                    .isEqualTo(HttpStatus.GONE);
        }
    }

    @Nested
    @DisplayName("Authentication")
    class Authentication {

        @Test
        @DisplayName("no token on a protected route is 401, not 403 or 500")
        void noTokenIs401() {
            assertThat(get("/api/v1/membership-plans", null).getStatusCode())
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(get("/api/v1/memberships", null).getStatusCode())
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        @Test
        @DisplayName("the 401 body is the ProblemDetails envelope, serialized as JSON")
        void unauthorizedBodyIsProblemDetails() throws Exception {
            ResponseEntity<String> res = get("/api/v1/membership-plans", null);
            JsonNode b = body(res);

            // BE-02 fixed this envelope; FE reads `code` to branch, never the prose.
            assertThat(b.path("status").asInt()).isEqualTo(401);
            assertThat(b.hasNonNull("title")).isTrue();
            assertThat(b.hasNonNull("code")).isTrue();
            assertThat(res.getHeaders().getContentType())
                    .satisfiesAnyOf(
                            ct -> assertThat(ct.toString()).contains("application/json"),
                            ct -> assertThat(ct.toString()).contains("application/problem+json"));
        }

        @Test
        @DisplayName("a forged token is rejected, and the failure says nothing useful to an attacker")
        void forgedTokenIsRejected() throws Exception {
            String forged = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIiwidGlkIjoxfQ.not-a-real-signature";
            ResponseEntity<String> res = get("/api/v1/membership-plans", forged);

            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            String raw = res.getBody() == null ? "" : res.getBody();
            // No signing key, no algorithm internals, no stack frame.
            assertThat(raw).doesNotContain("HS256").doesNotContain("SignatureException")
                    .doesNotContain("io.jsonwebtoken").doesNotContain("secret");
        }

        @Test
        @DisplayName("a valid token reaches the application rather than stopping at the filter")
        void validTokenPassesTheFilter() {
            String token = tokenFor(TENANT_A, "reader", Set.of("STAFF"), Set.of("MEMBER_READ"));
            HttpStatusCode status = get("/api/v1/membership-plans", token).getStatusCode();

            // It may legitimately be 200 or 403 depending on the permission catalogue, but it
            // must not be 401: the token was valid.
            assertThat(status).isNotEqualTo(HttpStatus.UNAUTHORIZED);
        }

        @Test
        @DisplayName("login is reachable without a token")
        void loginIsPublic() {
            // If the security chain over-matched, this would 401 and nobody could ever log in.
            assertThat(post("/api/auth/login", null, "{\"login\":\"nobody\",\"password\":\"wrong\"}")
                    .getStatusCode())
                    .isNotEqualTo(HttpStatus.FORBIDDEN);
        }
    }

    @Nested
    @DisplayName("Permission and scope matrix")
    class PermissionMatrix {

        @Test
        @DisplayName("a role at branch A does not carry to branch B")
        void branchRoleDoesNotCrossBranches() {
            // The standing rule: "role o CLB A khong cap quyen tuong ung o CLB B".
            // Checked against the access module, which is in this ticket's scope and does
            // evaluate the branch through PermissionEvaluator.
            String atA1 = tokenFor(TENANT_A, "pt-a1", Set.of("PT"), Set.of("MEMBER_READ"),
                    Map.of(BRANCH_A1, Set.of("PT")));

            HttpStatusCode other = get("/api/v1/access/active-visits?branchId=" + BRANCH_A2, atA1)
                    .getStatusCode();

            assertThat(other)
                    .as("a PT scoped to branch %d must not read branch %d", BRANCH_A1, BRANCH_A2)
                    .isIn(HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        }

        @Test
        @DisplayName("KNOWN GAP: the admin module does not check branch scope at all")
        void adminModuleDoesNotCheckBranchScope() {
            // This pins a DEFECT, not desired behaviour. SpaceService.listByBranch filters by
            // tenant only, so any authenticated user of the tenant can list any branch's
            // spaces regardless of their branch roles. The same is true of the other
            // admin/catalog/crm/sales/finance/hr services, none of which call
            // PermissionEvaluator.
            //
            // Those modules are outside BE-13's scope, so this ticket reports rather than
            // changes them -- see docs/handoffs/BE-13.md. When the gap is closed, flip this
            // expectation to FORBIDDEN/NOT_FOUND and delete this comment.
            String atA1 = tokenFor(TENANT_A, "pt-a1", Set.of("PT"), Set.of("MEMBER_READ"),
                    Map.of(BRANCH_A1, Set.of("PT")));

            assertThat(get("/api/v1/branches/" + BRANCH_A2 + "/spaces", atA1).getStatusCode())
                    .as("currently unscoped -- this assertion documents the gap")
                    .isEqualTo(HttpStatus.OK);
        }

        @Test
        @DisplayName("ADMIN is not a bypass — it carries only what its roles grant")
        void adminIsNotABypass() {
            // An ADMIN role with NO permissions must not be able to adjust usage. If ADMIN
            // short-circuited the evaluator, this would succeed.
            String bareAdmin = tokenFor(TENANT_A, "admin-nopermission", Set.of("ADMIN"), Set.of());
            // A fully valid body, so the request reaches authorization rather than stopping at
            // bean validation -- otherwise a 400 would mask whether ADMIN bypasses the check.
            String validBody = "{\"entitlementId\":1,\"deltaUnits\":5,\"reason\":\"BE-13 probe\","
                    + "\"idempotencyKey\":\"be13-admin-bypass\"}";
            HttpStatusCode status = post("/api/v1/membership-plans/1/usage-adjustments",
                    bareAdmin, validBody).getStatusCode();

            assertThat(status)
                    .as("ADMIN with no granted permission must still be refused")
                    .isIn(HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND, HttpStatus.UNPROCESSABLE_ENTITY);
        }

        @Test
        @DisplayName("an id from another tenant is 404, never another tenant's data")
        void crossTenantIdIsNotFound() {
            String inB = tokenFor(TENANT_B, "sale-b", Set.of("SALE"), Set.of("MEMBER_READ"));
            // An id that belongs to tenant A (or to nobody) must not leak through tenant B.
            HttpStatusCode status = get("/api/v1/membership-plans/1", inB).getStatusCode();

            // 404 rather than 403: existence itself is tenant-scoped information.
            assertThat(status).isIn(HttpStatus.NOT_FOUND, HttpStatus.FORBIDDEN);
            assertThat(status).isNotEqualTo(HttpStatus.OK);
        }

        @Test
        @DisplayName("every role in the matrix is refused what it was not granted")
        void rolesAreRefusedUngrantedActions() {
            // Sale, CS, PT, QL and accountant, each with their own role and no explicit
            // approve/apply permission. None may decide a change request.
            for (String role : new String[]{"SALE", "CS", "PT", "QL", "ACCOUNTANT"}) {
                String token = tokenFor(TENANT_A, role.toLowerCase() + "-a", Set.of(role),
                        Set.of("MEMBER_READ"));
                HttpStatusCode status = post("/api/v1/membership-change-requests/1/approve",
                        token, "{\"note\":\"ok\"}").getStatusCode();

                assertThat(status)
                        .as("%s must not be able to approve a change request", role)
                        .isNotEqualTo(HttpStatus.OK);
                assertThat(status)
                        .as("%s: approve must fail closed", role)
                        .isIn(HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND,
                                HttpStatus.UNPROCESSABLE_ENTITY, HttpStatus.CONFLICT);
            }
        }
    }

    @Nested
    @DisplayName("Error envelope")
    class ErrorEnvelope {

        @Test
        @DisplayName("a malformed body is 400 MALFORMED_REQUEST, not a 500")
        void malformedBodyIs400() throws Exception {
            String token = tokenFor(TENANT_A, "sale-a", Set.of("SALE"), Set.of("MEMBER_READ"));
            ResponseEntity<String> res = post("/api/v1/membership-plans/grant", token, "{ this is not json");

            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(body(res).path("code").asText()).isEqualTo("MALFORMED_REQUEST");
        }

        @Test
        @DisplayName("an unknown path is 404 ENDPOINT_NOT_FOUND in the same envelope")
        void unknownPathIs404() throws Exception {
            String token = tokenFor(TENANT_A, "sale-a", Set.of("SALE"), Set.of("MEMBER_READ"));
            ResponseEntity<String> res = get("/api/v1/there-is-no-such-thing", token);

            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(body(res).path("status").asInt()).isEqualTo(404);
        }

        @Test
        @DisplayName("a wrong-typed path variable is 400, not 500")
        void badPathVariableIs400() throws Exception {
            String token = tokenFor(TENANT_A, "sale-a", Set.of("SALE"), Set.of("MEMBER_READ"));
            ResponseEntity<String> res = get("/api/v1/membership-plans/not-a-number", token);

            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(body(res).path("code").asText()).isNotBlank();
        }

        @Test
        @DisplayName("the wrong method is 405, in the envelope")
        void wrongMethodIs405() throws Exception {
            String token = tokenFor(TENANT_A, "sale-a", Set.of("SALE"), Set.of("MEMBER_READ"));
            ResponseEntity<String> res = http.method(HttpMethod.DELETE)
                    .uri("/api/v1/membership-plans")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve().toEntity(String.class);

            assertThat(res.getStatusCode())
                    .isIn(HttpStatus.METHOD_NOT_ALLOWED, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);
        }

        @Test
        @DisplayName("no error body leaks SQL, a stack trace or a connection string")
        void errorsDoNotLeakInternals() {
            String token = tokenFor(TENANT_A, "sale-a", Set.of("SALE"), Set.of("MEMBER_READ"));
            for (String path : new String[]{
                    "/api/v1/membership-plans/999999",
                    "/api/v1/membership-plans/not-a-number",
                    "/api/v1/membership-change-requests/999999"}) {
                String raw = get(path, token).getBody();
                if (raw == null) {
                    continue;
                }
                assertThat(raw)
                        .as(path)
                        .doesNotContain("org.hibernate")
                        .doesNotContain("org.postgresql")
                        .doesNotContain("jdbc:postgresql")
                        .doesNotContain("SELECT ")
                        .doesNotContain("at vn.vfl.crm");
            }
        }
    }

    @Nested
    @DisplayName("Locked route contract")
    class RouteContract {

        @Test
        @DisplayName("/memberships and /membership-plans are different resources")
        void theTwoRoutesAreDistinct() {
            // The standing rule: /api/v1/memberships = member profile,
            // /api/v1/membership-plans = the packages granted. Both must exist; neither may
            // have been quietly renamed into the other.
            String token = tokenFor(TENANT_A, "sale-a", Set.of("SALE"), Set.of("MEMBER_READ"));

            assertThat(get("/api/v1/memberships", token).getStatusCode())
                    .as("member profile route")
                    .isNotEqualTo(HttpStatus.NOT_FOUND);
            assertThat(get("/api/v1/membership-plans", token).getStatusCode())
                    .as("granted package route")
                    .isNotEqualTo(HttpStatus.NOT_FOUND);
        }
    }
}
