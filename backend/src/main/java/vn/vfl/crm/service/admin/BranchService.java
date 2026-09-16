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
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.BranchRepository;
import vn.vfl.crm.service.AuditService;

@Service
@RequiredArgsConstructor
public class BranchService {

    private final BranchRepository branchRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('BRANCH_MANAGE')")
    public BranchResponse create(CreateBranchRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Branch branch = Branch.builder()
                .tenant(tenant)
                .code(req.getCode())
                .name(req.getName())
                .address(req.getAddress())
                .phone(req.getPhone())
                .timezone(req.getTimezone() != null ? req.getTimezone() : "Asia/Ho_Chi_Minh")
                .isActive(true)
                .build();

        branch = branchRepository.save(branch);
        auditService.log("Branch", branch.getId(), "CREATE", null, req);
        return toResponse(branch);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('BRANCH_MANAGE')")
    public BranchResponse update(Long id, UpdateBranchRequest req) {
        Branch branch = branchRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Branch not found"));
        BranchResponse before = toResponse(branch);

        if (req.getName() != null) branch.setName(req.getName());
        if (req.getAddress() != null) branch.setAddress(req.getAddress());
        if (req.getPhone() != null) branch.setPhone(req.getPhone());
        if (req.getTimezone() != null) branch.setTimezone(req.getTimezone());
        if (req.getIsActive() != null) branch.setIsActive(req.getIsActive());

        branch = branchRepository.save(branch);
        auditService.log("Branch", branch.getId(), "UPDATE", before, toResponse(branch));
        return toResponse(branch);
    }

    @Transactional(readOnly = true)
    public BranchResponse getById(Long id) {
        return branchRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Branch not found"));
    }

    @Transactional(readOnly = true)
    public Page<BranchResponse> list(Pageable pageable) {
        return branchRepository.findByTenantId(TenantContext.getCurrentTenantId(), pageable)
                .map(this::toResponse);
    }

    private BranchResponse toResponse(Branch b) {
        return BranchResponse.builder()
                .id(b.getId()).code(b.getCode()).name(b.getName())
                .address(b.getAddress()).phone(b.getPhone())
                .timezone(b.getTimezone()).isActive(b.getIsActive())
                .createdAt(b.getCreatedAt()).build();
    }
}
