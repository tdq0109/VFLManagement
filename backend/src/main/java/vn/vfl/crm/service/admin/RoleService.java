package vn.vfl.crm.service.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.admin.*;
import vn.vfl.crm.entity.platform.*;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.tenant.TenantUserRole;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.service.AuditService;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RoleService {

    private final AppRoleRepository appRoleRepository;
    private final PermissionRepository permissionRepository;
    private final AppRolePermissionRepository appRolePermissionRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public RoleResponse createRole(CreateRoleRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        AppRole role = AppRole.builder()
                .tenant(tenant)
                .code(req.getCode())
                .name(req.getName())
                .build();
        role = appRoleRepository.save(role);
        auditService.log("AppRole", role.getId(), "CREATE", null, req);

        return RoleResponse.builder()
                .id(role.getId()).code(role.getCode()).name(role.getName())
                .permissions(List.of()).build();
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public RoleResponse assignPermissions(Long roleId, AssignPermissionsRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        AppRole role = appRoleRepository.findById(roleId)
                .orElseThrow(() -> new IllegalArgumentException("Role not found"));

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        // Clear existing and reassign
        List<AppRolePermission> existing = appRolePermissionRepository
                .findByTenantIdAndRoleIdInWithPermission(tenantId, List.of(roleId));
        appRolePermissionRepository.deleteAll(existing);

        for (Long permId : req.getPermissionIds()) {
            Permission perm = new Permission();
            perm.setId(permId);
            AppRolePermission arp = AppRolePermission.builder()
                    .tenant(tenant).role(role).permission(perm).build();
            appRolePermissionRepository.save(arp);
        }

        auditService.log("AppRole", roleId, "ASSIGN_PERMISSIONS", null, req);
        return getRoleWithPermissions(roleId, tenantId);
    }

    @Transactional(readOnly = true)
    public Page<RoleResponse> listRoles(Pageable pageable) {
        Long tenantId = TenantContext.getCurrentTenantId();
        return appRoleRepository.findByTenantId(tenantId, pageable)
                .map(r -> getRoleWithPermissions(r.getId(), tenantId));
    }

    @Transactional(readOnly = true)
    public List<Permission> listPermissions() {
        return permissionRepository.findAll();
    }

    private RoleResponse getRoleWithPermissions(Long roleId, Long tenantId) {
        AppRole role = appRoleRepository.findById(roleId).orElseThrow();
        List<String> perms = appRolePermissionRepository
                .findByTenantIdAndRoleIdInWithPermission(tenantId, List.of(roleId))
                .stream()
                .map(arp -> arp.getPermission().getCode())
                .toList();

        return RoleResponse.builder()
                .id(role.getId()).code(role.getCode()).name(role.getName())
                .permissions(perms).build();
    }
}
