package vn.vfl.crm.service.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.admin.*;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.Space;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.repository.SpaceRepository;
import vn.vfl.crm.service.AuditService;

@Service
@RequiredArgsConstructor
public class SpaceService {

    private final SpaceRepository spaceRepository;
    private final BranchRepository branchRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('BRANCH_MANAGE')")
    public SpaceResponse create(CreateSpaceRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Branch branch = branchRepository.findById(req.getBranchId())
                .orElseThrow(() -> new IllegalArgumentException("Branch not found"));

        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Space space = Space.builder()
                .tenant(tenant)
                .branch(branch)
                .code(req.getCode())
                .name(req.getName())
                .capacity(req.getCapacity() != null ? req.getCapacity() : 0)
                .exclusiveBooking(req.getExclusiveBooking())
                .isActive(req.getIsActive())
                .build();

        space = spaceRepository.save(space);
        auditService.log("Space", space.getId(), "CREATE", null, req, branch.getId());
        return toResponse(space);
    }

    @Transactional(readOnly = true)
    public Page<SpaceResponse> listByBranch(Long branchId, Pageable pageable) {
        return spaceRepository.findByTenantIdAndBranchId(
                TenantContext.getCurrentTenantId(), branchId, pageable)
                .map(this::toResponse);
    }

    private SpaceResponse toResponse(Space s) {
        return SpaceResponse.builder()
                .id(s.getId()).branchId(s.getBranch().getId())
                .branchName(s.getBranch().getName())
                .code(s.getCode()).name(s.getName())
                .capacity(s.getCapacity())
                .exclusiveBooking(s.getExclusiveBooking())
                .isActive(s.getIsActive())
                .createdAt(s.getCreatedAt()).build();
    }
}
