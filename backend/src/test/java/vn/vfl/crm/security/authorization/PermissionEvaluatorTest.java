package vn.vfl.crm.security.authorization;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.vfl.crm.entity.platform.AppRole;
import vn.vfl.crm.entity.platform.AppRolePermission;
import vn.vfl.crm.entity.platform.Permission;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.repository.AppRolePermissionRepository;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for PermissionEvaluator.
 * Uses mock principal and repository — no DB required.
 *
 * Test matrix (from plan):
 * - Tenant-level role grants permission at any branch
 * - Branch-level role grants permission only at that branch
 * - Permission at branch A does NOT grant at branch B
 * - No principal → exception
 * - ADMIN role without specific permission → denied
 * - Multiple roles, one granting and one not → allowed
 * - Disabled user → denied
 */
@ExtendWith(MockitoExtension.class)
class PermissionEvaluatorTest {

    private static final Long TENANT_ID = 1L;
    private static final Long USER_ID = 10L;
    private static final Long BRANCH_Q1 = 1L;
    private static final Long BRANCH_Q7 = 2L;

    @Mock
    private AppRolePermissionRepository appRolePermissionRepository;

    @InjectMocks
    private PermissionEvaluator evaluator;

    // ═══════════════════════════════════════════════════════════════
    // Helpers to build test data
    // ═══════════════════════════════════════════════════════════════

    private TenantUserPrincipal buildPrincipal(boolean active,
                                                Set<String> roles,
                                                Map<Long, Set<String>> branchRoles) {
        return new TenantUserPrincipal(
                USER_ID, "testuser", null, active,
                List.of(), TENANT_ID, "VFL",
                roles, Set.of(), // permissions flat set not used by evaluator
                branchRoles
        );
    }

    private AppRolePermission buildRolePerm(String roleCode, String permCode) {
        Tenant tenant = new Tenant();
        tenant.setId(TENANT_ID);

        AppRole role = AppRole.builder()
                .id((long) roleCode.hashCode())
                .tenant(tenant)
                .code(roleCode)
                .name(roleCode)
                .build();

        Permission perm = Permission.builder()
                .id((long) permCode.hashCode())
                .code(permCode)
                .build();

        return AppRolePermission.builder()
                .id((long) (roleCode + permCode).hashCode())
                .tenant(tenant)
                .role(role)
                .permission(perm)
                .build();
    }

    private void stubRolePermissions(String roleCode, String... permCodes) {
        List<AppRolePermission> perms = new ArrayList<>();
        for (String pc : permCodes) {
            perms.add(buildRolePerm(roleCode, pc));
        }
        when(appRolePermissionRepository.findByTenantIdAndRoleCodesWithPermission(
                eq(TENANT_ID), anySet()))
                .thenReturn(perms);
    }

    private void stubMultiRolePermissions(Map<String, List<String>> rolesToPerms) {
        List<AppRolePermission> all = new ArrayList<>();
        rolesToPerms.forEach((role, perms) ->
                perms.forEach(p -> all.add(buildRolePerm(role, p))));
        when(appRolePermissionRepository.findByTenantIdAndRoleCodesWithPermission(
                eq(TENANT_ID), anySet()))
                .thenReturn(all);
    }

    // ═══════════════════════════════════════════════════════════════
    // Tests
    // ═══════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Tenant-level role grants")
    class TenantLevelGrants {

        @Test
        @DisplayName("Tenant-level DIRECTOR grants MEMBER_VIEW at any branch")
        void tenantRoleGrantsAtAnyBranch() {
            // DIRECTOR is a tenant-level role (NOT in branchRoles)
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("DIRECTOR"),
                    Map.of()); // no branch roles → DIRECTOR is tenant-level

            stubRolePermissions("DIRECTOR", "MEMBER_VIEW", "MEMBER_MANAGE");

            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q1)).isTrue();
            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q7)).isTrue();
            assertThat(evaluator.hasPermission(principal, "MEMBER_MANAGE", BRANCH_Q1)).isTrue();
        }

        @Test
        @DisplayName("Tenant-level role without specific permission → denied")
        void tenantRoleWithoutPermissionDenies() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("COACH"),
                    Map.of());

            stubRolePermissions("COACH", "SCHEDULE_VIEW");

            assertThat(evaluator.hasPermission(principal, "MEMBER_MANAGE", BRANCH_Q1)).isFalse();
        }
    }

    @Nested
    @DisplayName("Branch-level role grants")
    class BranchLevelGrants {

        @Test
        @DisplayName("Branch role at Q1 grants permission at Q1 only")
        void branchRoleGrantsAtOwnBranchOnly() {
            // STAFF only at Q1 (branch-level), not a tenant-level role
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("STAFF"), // all roles merged
                    Map.of(BRANCH_Q1, Set.of("STAFF"))); // only Q1

            stubRolePermissions("STAFF", "MEMBER_VIEW", "LEAD_VIEW");

            // Q1 → allowed (via branch role)
            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q1)).isTrue();
            // Q7 → denied (STAFF not at Q7)
            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q7)).isFalse();
        }

        @Test
        @DisplayName("Permission at branch A does NOT leak to branch B")
        void permissionDoesNotLeakAcrossBranches() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("LEADER"),
                    Map.of(BRANCH_Q7, Set.of("LEADER"))); // only Q7

            stubRolePermissions("LEADER", "MEMBER_MANAGE", "LEAD_ASSIGN");

            assertThat(evaluator.hasPermission(principal, "MEMBER_MANAGE", BRANCH_Q7)).isTrue();
            assertThat(evaluator.hasPermission(principal, "MEMBER_MANAGE", BRANCH_Q1)).isFalse();
        }
    }

    @Nested
    @DisplayName("Mixed tenant + branch roles")
    class MixedRoles {

        @Test
        @DisplayName("Tenant ACCOUNTANT + Branch STAFF: ACCOUNTANT perms at all branches, STAFF perms at Q1 only")
        void mixedTenantAndBranchRoles() {
            // ACCOUNTANT is tenant-level, STAFF is branch-level at Q1
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("ACCOUNTANT", "STAFF"),
                    Map.of(BRANCH_Q1, Set.of("STAFF")));

            stubMultiRolePermissions(Map.of(
                    "ACCOUNTANT", List.of("PAYMENT_CONFIRM", "MEMBER_VIEW"),
                    "STAFF", List.of("LEAD_VIEW", "MEMBER_VIEW")
            ));

            // ACCOUNTANT perms → both branches
            assertThat(evaluator.hasPermission(principal, "PAYMENT_CONFIRM", BRANCH_Q1)).isTrue();
            assertThat(evaluator.hasPermission(principal, "PAYMENT_CONFIRM", BRANCH_Q7)).isTrue();

            // STAFF-only perms → Q1 only
            assertThat(evaluator.hasPermission(principal, "LEAD_VIEW", BRANCH_Q1)).isTrue();
            assertThat(evaluator.hasPermission(principal, "LEAD_VIEW", BRANCH_Q7)).isFalse();

            // MEMBER_VIEW from both → both branches
            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q1)).isTrue();
            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q7)).isTrue();
        }
    }

    @Nested
    @DisplayName("ADMIN has no bypass")
    class AdminNoBypass {

        @Test
        @DisplayName("ADMIN role without MEMBER_MANAGE permission → denied")
        void adminWithoutPermissionDenied() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("ADMIN"),
                    Map.of());

            // ADMIN role has only DASHBOARD_VIEW, not MEMBER_MANAGE
            stubRolePermissions("ADMIN", "DASHBOARD_VIEW");

            assertThat(evaluator.hasPermission(principal, "MEMBER_MANAGE", BRANCH_Q1)).isFalse();
        }

        @Test
        @DisplayName("ADMIN role WITH the specific permission → allowed (via normal mapping)")
        void adminWithPermissionAllowed() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("ADMIN"),
                    Map.of());

            stubRolePermissions("ADMIN", "MEMBER_MANAGE", "MEMBER_VIEW");

            assertThat(evaluator.hasPermission(principal, "MEMBER_MANAGE", BRANCH_Q1)).isTrue();
        }
    }

    @Nested
    @DisplayName("Edge cases")
    class EdgeCases {

        @Test
        @DisplayName("Null principal → NullPointerException")
        void nullPrincipalThrows() {
            assertThatThrownBy(() -> evaluator.hasPermission(null, "MEMBER_VIEW", BRANCH_Q1))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("Null permission code → NullPointerException")
        void nullPermissionThrows() {
            TenantUserPrincipal principal = buildPrincipal(true, Set.of("STAFF"), Map.of());
            assertThatThrownBy(() -> evaluator.hasPermission(principal, null, BRANCH_Q1))
                    .isInstanceOf(NullPointerException.class);
        }

        @Test
        @DisplayName("Disabled user → denied regardless of permissions")
        void disabledUserDenied() {
            TenantUserPrincipal principal = buildPrincipal(false, // disabled
                    Set.of("DIRECTOR"),
                    Map.of());

            // Should not even query repository
            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q1)).isFalse();
            verifyNoInteractions(appRolePermissionRepository);
        }

        @Test
        @DisplayName("No roles at all → denied")
        void noRolesDenied() {
            TenantUserPrincipal principal = buildPrincipal(true, Set.of(), Map.of());

            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q1)).isFalse();
        }

        @Test
        @DisplayName("Null branchRoles map → treated as empty")
        void nullBranchRolesMap() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("DIRECTOR"),
                    null); // null branchRoles

            stubRolePermissions("DIRECTOR", "MEMBER_VIEW");

            // DIRECTOR is tenant-level (not in any branch), should still work
            assertThat(evaluator.hasPermission(principal, "MEMBER_VIEW", BRANCH_Q1)).isTrue();
        }
    }

    @Nested
    @DisplayName("requirePermission")
    class RequirePermission {

        @Test
        @DisplayName("Denied → throws InsufficientScopeException")
        void deniedThrows() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("COACH"),
                    Map.of(BRANCH_Q1, Set.of("COACH")));

            stubRolePermissions("COACH", "SCHEDULE_VIEW");

            assertThatThrownBy(() ->
                    evaluator.requirePermission(principal, "MEMBER_MANAGE", BRANCH_Q7))
                    .isInstanceOf(InsufficientScopeException.class)
                    .extracting("permissionCode")
                    .isEqualTo("MEMBER_MANAGE");
        }

        @Test
        @DisplayName("Allowed → no exception")
        void allowedNoException() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("DIRECTOR"),
                    Map.of());

            stubRolePermissions("DIRECTOR", "MEMBER_MANAGE");

            assertThatCode(() ->
                    evaluator.requirePermission(principal, "MEMBER_MANAGE", BRANCH_Q1))
                    .doesNotThrowAnyException();
        }
    }

    @Nested
    @DisplayName("resolveEffectiveGrants")
    class ResolveEffectiveGrants {

        @Test
        @DisplayName("Returns grants with correct provenance")
        void grantsHaveProvenance() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("DIRECTOR", "STAFF"),
                    Map.of(BRANCH_Q1, Set.of("STAFF")));

            stubMultiRolePermissions(Map.of(
                    "DIRECTOR", List.of("MEMBER_VIEW", "MEMBER_MANAGE"),
                    "STAFF", List.of("MEMBER_VIEW", "LEAD_VIEW")
            ));

            List<EffectiveGrant> grants = evaluator.resolveEffectiveGrants(principal);

            // DIRECTOR grants at TENANT level
            assertThat(grants).anySatisfy(g -> {
                assertThat(g.permissionCode()).isEqualTo("MEMBER_VIEW");
                assertThat(g.scopeLevel()).isEqualTo(ScopeLevel.TENANT);
                assertThat(g.roleCode()).isEqualTo("DIRECTOR");
                assertThat(g.branchId()).isNull();
            });

            // STAFF LEAD_VIEW at BRANCH level
            assertThat(grants).anySatisfy(g -> {
                assertThat(g.permissionCode()).isEqualTo("LEAD_VIEW");
                assertThat(g.scopeLevel()).isEqualTo(ScopeLevel.BRANCH);
                assertThat(g.roleCode()).isEqualTo("STAFF");
                assertThat(g.branchId()).isEqualTo(BRANCH_Q1);
            });

            // MEMBER_VIEW from STAFF at branch should NOT be duplicated
            // (already granted at TENANT level by DIRECTOR)
            long memberViewCount = grants.stream()
                    .filter(g -> "MEMBER_VIEW".equals(g.permissionCode()))
                    .count();
            assertThat(memberViewCount).isEqualTo(1); // only TENANT-level grant
        }
    }

    @Nested
    @DisplayName("resolveBranchPermissions")
    class ResolveBranchPermissions {

        @Test
        @DisplayName("Tenant perms appear at all branches, branch perms only at their branch")
        void branchPermissionMap() {
            TenantUserPrincipal principal = buildPrincipal(true,
                    Set.of("DIRECTOR", "STAFF"),
                    Map.of(BRANCH_Q1, Set.of("STAFF"),
                           BRANCH_Q7, Set.of())); // Q7 has no branch roles

            stubMultiRolePermissions(Map.of(
                    "DIRECTOR", List.of("MEMBER_VIEW"),
                    "STAFF", List.of("LEAD_VIEW")
            ));

            Map<String, List<String>> result = evaluator.resolveBranchPermissions(principal);

            // Q1: MEMBER_VIEW (from tenant DIRECTOR) + LEAD_VIEW (from branch STAFF)
            assertThat(result.get(String.valueOf(BRANCH_Q1)))
                    .contains("MEMBER_VIEW", "LEAD_VIEW");

            // Q7: MEMBER_VIEW (from tenant DIRECTOR) only, no LEAD_VIEW
            assertThat(result.get(String.valueOf(BRANCH_Q7)))
                    .contains("MEMBER_VIEW")
                    .doesNotContain("LEAD_VIEW");
        }
    }

    @Nested
    @DisplayName("Role held at tenant level and at a branch")
    class RoleAtBothLevels {

        private TenantUserPrincipal directorAtBoth(Set<String> tenantRoles) {
            return new TenantUserPrincipal(
                    USER_ID, "director", null, true,
                    List.of(), TENANT_ID, "VFL",
                    Set.of("DIRECTOR"), Set.of(),
                    Map.of(BRANCH_Q1, Set.of("DIRECTOR")),
                    false, Set.of(), tenantRoles);
        }

        @Test
        @DisplayName("Session listing the tenant roles keeps the tenant-wide grant")
        void tenantRolesClaimGrantsTenantWide() {
            stubRolePermissions("DIRECTOR", "RECONCILIATION_VIEW");
            TenantUserPrincipal principal = directorAtBoth(Set.of("DIRECTOR"));

            assertThat(evaluator.hasPermission(principal, "RECONCILIATION_VIEW", null)).isTrue();
            assertThat(evaluator.hasPermission(principal, "RECONCILIATION_VIEW", BRANCH_Q7)).isTrue();
            assertThat(evaluator.resolveEffectiveGrants(principal))
                    .anyMatch(g -> g.permissionCode().equals("RECONCILIATION_VIEW")
                            && g.scopeLevel() == ScopeLevel.TENANT);
        }

        @Test
        @DisplayName("Branch-only role stays branch-only even when the session lists tenant roles")
        void branchOnlyRoleStaysBranchOnly() {
            stubRolePermissions("DIRECTOR", "RECONCILIATION_VIEW");
            TenantUserPrincipal principal = directorAtBoth(Set.of());

            assertThat(evaluator.hasPermission(principal, "RECONCILIATION_VIEW", null)).isFalse();
            assertThat(evaluator.hasPermission(principal, "RECONCILIATION_VIEW", BRANCH_Q1)).isTrue();
            assertThat(evaluator.hasPermission(principal, "RECONCILIATION_VIEW", BRANCH_Q7)).isFalse();
        }

        @Test
        @DisplayName("Older session without the claim keeps the previous inference")
        void missingClaimKeepsInference() {
            stubRolePermissions("DIRECTOR", "RECONCILIATION_VIEW");
            TenantUserPrincipal principal = directorAtBoth(null);

            assertThat(evaluator.hasPermission(principal, "RECONCILIATION_VIEW", null)).isFalse();
            assertThat(evaluator.hasPermission(principal, "RECONCILIATION_VIEW", BRANCH_Q1)).isTrue();
        }
    }
}
