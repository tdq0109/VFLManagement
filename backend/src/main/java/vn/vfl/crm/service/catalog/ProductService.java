package vn.vfl.crm.service.catalog;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.catalog.*;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.ProductRepository;
import vn.vfl.crm.service.AuditService;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('PRODUCT_MANAGE')")
    public ProductResponse create(CreateProductRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Product product = Product.builder()
                .tenant(tenant)
                .code(req.getCode())
                .name(req.getName())
                /* Tên cũ `membership_plan` (Supabase) → `membership` của V0 / ck_products_1. */
                .productType("membership_plan".equals(req.getProductType()) ? "membership" : req.getProductType())
                .revenueCategory(req.getRevenueCategory() != null
                        ? req.getRevenueCategory() : defaultRevenueCategory(req.getProductType()))
                .isActive(req.getIsActive() != null ? req.getIsActive() : true)
                .build();
        /* BR-51 (V36): thẻ hội viên và gói PT cần hợp đồng; loại khác thì không. */
        product.setRequiresContract(java.util.Set.of("membership", "pt_package").contains(product.getProductType()));
        product = productRepository.save(product);
        auditService.log("Product", product.getId(), "CREATE", null, req);
        return toResponse(product);
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('PRODUCT_MANAGE')")
    public ProductResponse update(Long id, String name, String status) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));
        if (name != null) product.setName(name);
        if (status != null) product.setIsActive("active".equals(status));
        product = productRepository.save(product);
        auditService.log("Product", product.getId(), "UPDATE", null, null);
        return toResponse(product);
    }

    @Transactional(readOnly = true)
    public Page<ProductResponse> list(Pageable pageable) {
        return productRepository.findByTenantId(TenantContext.getCurrentTenantId(), pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public ProductResponse getById(Long id) {
        return productRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));
    }

    /** revenue_category theo ck_products_2 của V0: MBS | PT | RETAIL. */
    private String defaultRevenueCategory(String productType) {
        return switch (productType) {
            case "membership_plan", "membership" -> "MBS";
            case "pt_package" -> "PT";
            default -> "RETAIL";
        };
    }

    private ProductResponse toResponse(Product p) {
        return ProductResponse.builder()
                .id(p.getId()).code(p.getCode()).name(p.getName())
                .productType(p.getProductType())
                .revenueCategory(p.getRevenueCategory())
                .isActive(p.getIsActive())
                .status(Boolean.TRUE.equals(p.getIsActive()) ? "active" : "discontinued")
                .createdAt(p.getCreatedAt())
                .updatedAt(p.getUpdatedAt())
                .build();
    }
}
