package vn.vfl.crm.controller.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.auth.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.service.auth.AuthService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final BranchRepository branchRepository;

    public AuthController(AuthService authService, BranchRepository branchRepository) {
        this.authService = authService;
        this.branchRepository = branchRepository;
    }

    /**
     * Login with login + password.
     * Returns access token, refresh token, and user info (including all tenants).
     * If user belongs to multiple tenants, optionally pass tenantId to select one.
     */
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request,
                                                HttpServletRequest httpRequest) {
        TokenResponse response = authService.login(
                request,
                getClientIp(httpRequest),
                httpRequest.getHeader("User-Agent"));
        return ResponseEntity.ok(response);
    }

    /**
     * Refresh access token using a valid refresh token.
     * Implements token rotation: old refresh token is revoked, new pair is issued.
     */
    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(@RequestBody RefreshRequest request,
                                                  HttpServletRequest httpRequest) {
        TokenResponse response = authService.refresh(
                request.getRefreshToken(),
                getClientIp(httpRequest),
                httpRequest.getHeader("User-Agent"));
        return ResponseEntity.ok(response);
    }

    /**
     * Logout — revokes the refresh token and its entire family.
     */
    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(@RequestBody RefreshRequest request) {
        authService.logout(request.getRefreshToken());
        return ResponseEntity.ok(Map.of("message", "Logged out successfully"));
    }

    /**
     * Register a new user (Admin only).
     * Creates the user account and assigns tenant-level roles.
     */
    @PostMapping("/register")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<TokenResponse.UserInfo> register(@Valid @RequestBody RegisterRequest request) {
        TokenResponse.UserInfo userInfo = authService.register(request);
        return ResponseEntity.ok(userInfo);
    }

    /**
     * Get current authenticated user info.
     */
    @GetMapping("/me")
    public ResponseEntity<TokenResponse.UserInfo> me(@AuthenticationPrincipal TenantUserPrincipal principal) {
        // Build locations from branchRoles
        List<TokenResponse.LocationSummary> locations = List.of();
        if (principal.getBranchRoles() != null && !principal.getBranchRoles().isEmpty()) {
            List<Long> branchIds = List.copyOf(principal.getBranchRoles().keySet());
            List<Branch> branches = branchRepository.findAllById(branchIds);
            locations = branches.stream()
                    .map(b -> TokenResponse.LocationSummary.builder()
                            .id(String.valueOf(b.getId()))
                            .name(b.getName())
                            .shortName(b.getCode())
                            .build())
                    .toList();
        }

        TokenResponse.UserInfo userInfo = TokenResponse.UserInfo.builder()
                .id(principal.getUserId())
                .login(principal.getLogin())
                .activeTenantId(principal.getActiveTenantId())
                .activeTenantCode(principal.getActiveTenantCode())
                .tenants(principal.getTenants().stream()
                        .map(t -> TokenResponse.TenantSummary.builder()
                                .id(t.id())
                                .code(t.code())
                                .name(t.name())
                                .build())
                        .toList())
                .roles(List.copyOf(principal.getRoles()))
                .permissions(List.copyOf(principal.getPermissions()))
                .locations(locations)
                .build();
        return ResponseEntity.ok(userInfo);
    }

    private String getClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
