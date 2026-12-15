package vn.vfl.crm.security.authorization;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import vn.vfl.crm.entity.platform.AppRolePermission;
import vn.vfl.crm.exception.InsufficientScopeException;
import vn.vfl.crm.repository.AppRolePermissionRepository;
import vn.vfl.crm.security.TenantUserPrincipal;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Branch-aware permission evaluator.
 *
 * <p>Resolution rules (from {@code membership-permissions.md § 4}):
 * <ol>
 *   <li>Collect role IDs from {@code tenant_user_roles} (scope=TENANT, effective at all branches).</li>
 *   <li>Collect role IDs from {@code user_branch_roles} for the target branch only (scope=BRANCH).</li>
 *   <li>Resolve permissions for each role via {@code app_role_permissions}.</li>
 *   <li>Permission at branch A does NOT grant access at branch B.</li>
 *   <li>ADMIN role has no bypass — permissions come only from role→permission mapping.</li>
 * </ol>
 *
 * <p>The evaluator operates on data already loaded in {@link TenantUserPrincipal} (from JWT claims
 * or login-time DB queries). It does NOT query the database at evaluation time — the principal
 * carries {@code roles}, {@code permissions}, and {@code branchRoles} from authentication.
 *
 * <p>For fine-grained per-branch permission resolution, the evaluator needs the role→permission
 * mapping. Since the JWT carries flat {@code permissions} (union of all roles) and
 * {@code branchRoles} (branchId → role codes), we resolve per-branch permissions by:
 * <ol>
 *   <li>Tenant-level permissions: all permissions from roles in {@code principal.roles}
 *       that are NOT branch-specific (i.e., present in tenant_user_roles).</li>
 *   <li>Branch-specific permissions: permissions from roles listed under
 *       {@code principal.branchRoles.get(branchId)}.</li>
 * </ol>
 *
 * <p>However, the current JWT does not distinguish which roles are tenant-level vs branch-level.
 * The principal's {@code roles} field is a merge of both. To correctly resolve, we use the
 * repository to fetch role→permission mappings at evaluation time when needed.
 *
 * <p><strong>Performance note:</strong> For hot-path checks (every request), use
 * {@link #hasPermission(TenantUserPrincipal, String, Long)} which uses cached principal data.
 * For the full effective grants DTO (rare, on /me/grants), use
 * {@link #resolveEffectiveGrants(TenantUserPrincipal)} which may query the repository.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PermissionEvaluator {

    private final AppRolePermissionRepository appRolePermissionRepository;

    /**
     * Check if the principal has a specific permission at a specific branch.
     *
     * <p>Algorithm:
     * <ol>
     *   <li>Check tenant-level roles: roles NOT in any branchRoles set.
     *       If any tenant-level role has the permission → ALLOW (scope=TENANT).</li>
     *   <li>Check branch-level roles: roles from branchRoles[branchId].
     *       If any branch-level role has the permission → ALLOW (scope=BRANCH).</li>
     *   <li>Otherwise → DENY.</li>
     * </ol>
     *
     * <p>This uses the repository to resolve role→permission mapping precisely,
     * rather than relying on the flattened permissions set in the principal (which
     * loses branch provenance).
     *
     * @param principal       authenticated user
     * @param permissionCode  permission to check (e.g., "MEMBER_READ")
     * @param resourceBranchId branch ID of the resource being accessed; null for tenant-wide ops
     * @return true if permission is granted at the given branch
     */
    public boolean hasPermission(TenantUserPrincipal principal,
                                  String permissionCode,
                                  Long resourceBranchId) {
        Objects.requireNonNull(principal, "Principal required");
        Objects.requireNonNull(permissionCode, "Permission code required");

        if (!principal.isEnabled()) {
            return false;
        }

        Long tenantId = principal.getActiveTenantId();
        Map<Long, Set<String>> branchRoles = principal.getBranchRoles();
        Set<String> allRoleCodes = principal.getRoles();

        // Determine which roles are tenant-level (not in any branch) vs branch-level
        Set<String> branchOnlyRoleCodes = new HashSet<>();
        if (branchRoles != null) {
            branchRoles.values().forEach(branchOnlyRoleCodes::addAll);
        }

        // Tenant-level roles: roles that exist in principal.roles but NOT exclusively from branches
        // Since AuthService merges branch roles into the total roles set, we identify tenant-level
        // roles as those assigned via tenant_user_roles. The simplest heuristic without an extra
        // DB call: a role is tenant-level if it appears in principal.roles. But we also need to
        // check if it provides the permission. So we load all role→permission mappings once.
        List<AppRolePermission> allRolePerms = loadRolePermissions(tenantId, allRoleCodes);

        // Build: roleCode → set of permission codes
        Map<String, Set<String>> roleToPermissions = buildRolePermissionMap(allRolePerms);

        // 1. Check tenant-level roles (roles not exclusively from branches)
        //    A role is tenant-level if it is NOT in any branchRoles values,
        //    OR if it is in tenant_user_roles (which we can't distinguish here without extra data).
        //    Conservative approach: check all roles that are NOT in branchRoles for this specific branch.
        //    Then check branch-specific roles.
        //
        //    Actually, we need to be precise. The principal.branchRoles tells us which roles
        //    the user has at each branch. A role NOT listed under any branch is a tenant-level role.
        //    A role listed under a branch is a branch-level role FOR THAT BRANCH.
        //    BUT: AuthService merges branch role codes into principal.roles, so a role could be
        //    both tenant-level AND branch-level (e.g., DIRECTOR at tenant + DIRECTOR at branch).
        //
        //    Correct resolution: roles that appear in principal.roles but not in branchOnlyRoleCodes
        //    are purely tenant-level. Roles in branchOnlyRoleCodes may also be tenant-level if
        //    they came from tenant_user_roles too — but we can't tell from JWT alone.
        //
        //    For correctness WITHOUT extra DB call: treat roles NOT in branchOnlyRoleCodes as
        //    tenant-level. For roles in branchOnlyRoleCodes, they provide branch-level access
        //    only at the branch where they're assigned. If they're ALSO tenant-level, the
        //    tenant-level path catches them already (since the permission would be in the flat set).

        // Tenant-level roles: from the session when it carries them, else the inference above.
        Set<String> tenantLevelRoles = tenantLevelRoles(principal, allRoleCodes, branchOnlyRoleCodes);

        // Check tenant-level roles for the permission
        for (String roleCode : tenantLevelRoles) {
            Set<String> perms = roleToPermissions.getOrDefault(roleCode, Set.of());
            if (perms.contains(permissionCode)) {
                log.debug("Permission '{}' granted via tenant-level role '{}' for branch {}",
                        permissionCode, roleCode, resourceBranchId);
                return true;
            }
        }

        /* 1a. V55 — quyền riêng của tài khoản: có hiệu lực ở mọi CLB tài khoản làm việc (CLB có vai trò, hoặc mọi
           CLB khi có vai trò cấp công ty) và ở thao tác không gắn CLB. Không mở CLB mà tài khoản không làm việc. */
        if (principal.getQuyenRieng().contains(permissionCode)
                && (resourceBranchId == null || !tenantLevelRoles.isEmpty()
                    || (branchRoles != null && branchRoles.containsKey(resourceBranchId)))) {
            log.debug("Permission '{}' granted via per-account grant at branch {}", permissionCode, resourceBranchId);
            return true;
        }

        /* 1b. V53 — "Làm việc ở mọi CLB": thao tác KHÔNG gắn CLB (người dùng chọn "Tất cả CLB") được tính
           theo các vai trò có mặt ở MỌI CLB trong phiên (đã mở rộng lúc đăng nhập). Không có cờ này thì vai trò
           cấp CLB không bao giờ cho qua thao tác cấp công ty — giữ nguyên như trước. */
        if (resourceBranchId == null && principal.isMoiClb() && branchRoles != null && !branchRoles.isEmpty()) {
            Set<String> oMoiClb = null;
            for (Set<String> vaiTro : branchRoles.values()) {
                if (oMoiClb == null) oMoiClb = new HashSet<>(vaiTro);
                else oMoiClb.retainAll(vaiTro);
            }
            for (String roleCode : oMoiClb) {
                if (roleToPermissions.getOrDefault(roleCode, Set.of()).contains(permissionCode)) {
                    log.debug("Permission '{}' granted via all-branch role '{}' (no branch)", permissionCode, roleCode);
                    return true;
                }
            }
        }

        // 2. Check branch-level roles for the specific branch
        if (resourceBranchId != null && branchRoles != null) {
            Set<String> rolesAtBranch = branchRoles.getOrDefault(resourceBranchId, Set.of());
            for (String roleCode : rolesAtBranch) {
                Set<String> perms = roleToPermissions.getOrDefault(roleCode, Set.of());
                if (perms.contains(permissionCode)) {
                    log.debug("Permission '{}' granted via branch-level role '{}' at branch {}",
                            permissionCode, roleCode, resourceBranchId);
                    return true;
                }
            }
        }

        log.debug("Permission '{}' DENIED for user {} at branch {}",
                permissionCode, principal.getUserId(), resourceBranchId);
        return false;
    }

    /**
     * Check permission and throw {@link InsufficientScopeException} if denied.
     */
    public void requirePermission(TenantUserPrincipal principal,
                                   String permissionCode,
                                   Long resourceBranchId) {
        if (!hasPermission(principal, permissionCode, resourceBranchId)) {
            throw new InsufficientScopeException(permissionCode, resourceBranchId);
        }
    }

    /**
     * Resolve all effective grants for the principal, with full provenance.
     * Used for the /auth/me/grants endpoint and for building allowedActions.
     *
     * @return list of grants, each tracking which role at which scope/branch provided it
     */
    public List<EffectiveGrant> resolveEffectiveGrants(TenantUserPrincipal principal) {
        Objects.requireNonNull(principal, "Principal required");

        Long tenantId = principal.getActiveTenantId();
        Set<String> allRoleCodes = principal.getRoles();
        Map<Long, Set<String>> branchRoles = principal.getBranchRoles();

        List<AppRolePermission> allRolePerms = loadRolePermissions(tenantId, allRoleCodes);
        Map<String, Set<String>> roleToPermissions = buildRolePermissionMap(allRolePerms);

        List<EffectiveGrant> grants = new ArrayList<>();

        // Determine tenant-level roles
        Set<String> branchOnlyRoleCodes = new HashSet<>();
        if (branchRoles != null) {
            branchRoles.values().forEach(branchOnlyRoleCodes::addAll);
        }
        Set<String> tenantLevelRoles = tenantLevelRoles(principal, allRoleCodes, branchOnlyRoleCodes);

        // Tenant-level grants
        for (String roleCode : tenantLevelRoles) {
            Set<String> perms = roleToPermissions.getOrDefault(roleCode, Set.of());
            for (String permCode : perms) {
                grants.add(new EffectiveGrant(permCode, ScopeLevel.TENANT, null, roleCode));
            }
        }

        // Branch-level grants
        if (branchRoles != null) {
            for (Map.Entry<Long, Set<String>> entry : branchRoles.entrySet()) {
                Long branchId = entry.getKey();
                for (String roleCode : entry.getValue()) {
                    Set<String> perms = roleToPermissions.getOrDefault(roleCode, Set.of());
                    for (String permCode : perms) {
                        // Don't duplicate if already granted at tenant level
                        boolean alreadyTenantGranted = grants.stream()
                                .anyMatch(g -> g.permissionCode().equals(permCode)
                                        && g.scopeLevel() == ScopeLevel.TENANT);
                        if (!alreadyTenantGranted) {
                            grants.add(new EffectiveGrant(permCode, ScopeLevel.BRANCH, branchId, roleCode));
                        }
                    }
                }
            }
        }

        /* V55 — quyền riêng của tài khoản: cùng phạm vi như hasPermission (bước 1a) — cấp công ty khi tài khoản có
           vai trò cấp công ty, nếu không thì ở từng CLB tài khoản có vai trò. Vai trò nguồn ghi "USER". */
        for (String permCode : principal.getQuyenRieng()) {
            boolean daCoCongTy = grants.stream()
                    .anyMatch(g -> g.permissionCode().equals(permCode) && g.scopeLevel() == ScopeLevel.TENANT);
            if (daCoCongTy) continue;
            if (!tenantLevelRoles.isEmpty()) {
                grants.add(new EffectiveGrant(permCode, ScopeLevel.TENANT, null, "USER"));
            } else if (branchRoles != null) {
                for (Long branchId : branchRoles.keySet()) {
                    grants.add(new EffectiveGrant(permCode, ScopeLevel.BRANCH, branchId, "USER"));
                }
            }
        }

        return Collections.unmodifiableList(grants);
    }

    /**
     * Build a per-branch permission map for the principal.
     * Key: branch ID (as string). Value: set of permission codes effective at that branch.
     * Includes tenant-level permissions at every branch.
     */
    public Map<String, List<String>> resolveBranchPermissions(TenantUserPrincipal principal) {
        List<EffectiveGrant> grants = resolveEffectiveGrants(principal);
        Map<Long, Set<String>> branchRoles = principal.getBranchRoles();

        // Collect tenant-level permissions (apply to all branches)
        Set<String> tenantPerms = grants.stream()
                .filter(g -> g.scopeLevel() == ScopeLevel.TENANT)
                .map(EffectiveGrant::permissionCode)
                .collect(Collectors.toSet());

        // Collect per-branch permissions
        Map<String, Set<String>> result = new LinkedHashMap<>();
        if (branchRoles != null) {
            for (Long branchId : branchRoles.keySet()) {
                Set<String> branchPerms = new LinkedHashSet<>(tenantPerms);
                grants.stream()
                        .filter(g -> g.scopeLevel() == ScopeLevel.BRANCH
                                && branchId.equals(g.branchId()))
                        .map(EffectiveGrant::permissionCode)
                        .forEach(branchPerms::add);
                result.put(String.valueOf(branchId), branchPerms);
            }
        }

        // Convert sets to sorted lists for deterministic output
        Map<String, List<String>> output = new LinkedHashMap<>();
        result.forEach((k, v) -> {
            List<String> sorted = new ArrayList<>(v);
            Collections.sort(sorted);
            output.put(k, sorted);
        });
        return output;
    }

    // ═══════════════════════════════════════════════════════════════
    // INTERNAL
    // ═══════════════════════════════════════════════════════════════

    /**
     * Roles that grant at tenant level. Sessions issued since the {@code tenantRoles} claim carry the
     * exact list from {@code tenant_user_roles}, so a role held both at tenant level and at a branch
     * (e.g. DIRECTOR for the company and for one club) keeps its tenant-wide grants. Older sessions
     * fall back to "held in no branch", which dropped such a role to branch-only.
     */
    private static Set<String> tenantLevelRoles(TenantUserPrincipal principal, Set<String> allRoleCodes,
                                                Set<String> branchRoleCodes) {
        Set<String> exact = principal.getTenantRoles();
        if (exact != null) {
            Set<String> out = new HashSet<>(exact);
            out.retainAll(allRoleCodes);
            return out;
        }
        Set<String> inferred = new HashSet<>(allRoleCodes);
        inferred.removeAll(branchRoleCodes);
        return inferred;
    }

    /**
     * Load role→permission mappings from DB for the given role codes.
     * Uses the AppRolePermissionRepository which fetches by tenant and role IDs.
     * We need to map role codes → role IDs first, which requires the AppRolePermission
     * to carry role entity with code.
     */
    private List<AppRolePermission> loadRolePermissions(Long tenantId, Set<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return List.of();
        }
        // The existing repository method takes role IDs, not codes.
        // We cannot change it here without affecting AuthService.
        // For now, we load ALL role-permissions for the tenant that match the role codes.
        // The existing query fetches by tenantId + roleIds, but we have codes.
        // We use the existing findByTenantIdAndRoleIdInWithPermission by first resolving codes to IDs.
        //
        // However, we can optimize: the principal was built from these same roles at login time.
        // The JWT carries role codes but not IDs. We need to query.
        //
        // Alternative: load all role-permissions for the tenant (bounded by tenant size)
        // and filter by role code. This is acceptable for small tenants.
        return appRolePermissionRepository.findByTenantIdAndRoleCodesWithPermission(tenantId, roleCodes);
    }

    private Map<String, Set<String>> buildRolePermissionMap(List<AppRolePermission> rolePerms) {
        Map<String, Set<String>> map = new HashMap<>();
        for (AppRolePermission rp : rolePerms) {
            String roleCode = rp.getRole().getCode();
            String permCode = rp.getPermission().getCode();
            map.computeIfAbsent(roleCode, k -> new HashSet<>()).add(permCode);
        }
        // GĐ 1 (SRS v1.0): mỗi vai trò giữ mã cũ được tính là giữ luôn mã SRS thay thế nó.
        // Cùng quy tắc với AuthService, nên kiểm theo CLB và kiểm phẳng cho cùng một kết quả.
        map.replaceAll((role, perms) -> MaQuyenSrs.moRong(perms));
        return map;
    }
}
