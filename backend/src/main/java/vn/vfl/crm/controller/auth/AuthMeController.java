package vn.vfl.crm.controller.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.vfl.crm.dto.auth.EffectiveGrantsResponse;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.EffectiveGrant;
import vn.vfl.crm.security.authorization.PermissionEvaluator;

import java.util.List;
import java.util.Map;

/**
 * Auth endpoints for the current user's context.
 * Separated from AuthController to avoid touching the login/refresh flow.
 */
@RestController
@RequestMapping("/api/v1/auth/me")
@RequiredArgsConstructor
public class AuthMeController {

    private final PermissionEvaluator permissionEvaluator;

    /**
     * Return the effective permission grants for the authenticated user.
     * Includes full provenance (which role at which scope/branch) and a
     * per-branch permission summary for FE capability checks.
     */
    @GetMapping("/grants")
    public ResponseEntity<EffectiveGrantsResponse> getEffectiveGrants(
            @AuthenticationPrincipal TenantUserPrincipal principal) {

        List<EffectiveGrant> grants = permissionEvaluator.resolveEffectiveGrants(principal);
        Map<String, List<String>> branchPermissions =
                permissionEvaluator.resolveBranchPermissions(principal);

        List<EffectiveGrantsResponse.GrantEntry> grantEntries = grants.stream()
                .map(g -> EffectiveGrantsResponse.GrantEntry.builder()
                        .permission(g.permissionCode())
                        .scope(g.scopeLevel().name())
                        .branchId(g.branchId() != null ? String.valueOf(g.branchId()) : null)
                        .role(g.roleCode())
                        .build())
                .toList();

        EffectiveGrantsResponse response = EffectiveGrantsResponse.builder()
                .grants(grantEntries)
                .branchPermissions(branchPermissions)
                .build();

        return ResponseEntity.ok(response);
    }
}
