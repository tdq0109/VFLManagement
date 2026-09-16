package vn.vfl.crm.controller.admin;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.admin.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.entity.platform.Permission;
import vn.vfl.crm.service.admin.RoleService;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;

    @PostMapping("/roles")
    public ResponseEntity<ApiResponse<RoleResponse>> createRole(@Valid @RequestBody CreateRoleRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(roleService.createRole(req)));
    }

    @GetMapping("/roles")
    public ResponseEntity<ApiResponse<PageResponse<RoleResponse>>> listRoles(
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(roleService.listRoles(pageable))));
    }

    @PostMapping("/roles/{id}/permissions")
    public ResponseEntity<ApiResponse<RoleResponse>> assignPermissions(
            @PathVariable Long id, @Valid @RequestBody AssignPermissionsRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(roleService.assignPermissions(id, req)));
    }

    @GetMapping("/permissions")
    public ResponseEntity<ApiResponse<List<Permission>>> listPermissions() {
        return ResponseEntity.ok(ApiResponse.ok(roleService.listPermissions()));
    }
}
