package vn.vfl.crm.service.catalog;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.catalog.*;
import vn.vfl.crm.entity.platform.ServiceType;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.ProductRepository;
import vn.vfl.crm.repository.ServiceTypeRepository;
import vn.vfl.crm.service.AuditService;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final ServiceTypeRepository serviceTypeRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CATALOG_MANAGE')")
    public ProductResponse create(CreateProductRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        ServiceType st = serviceTypeRepository.findById(req.getServiceTypeId())
                .orElseThrow(() -> new IllegalArgumentException("Service type not found"));

        Product product = Product.builder()
                .tenant(tenant)
                .code(req.getCode())
                .name(req.getName())
                .productType(req.getProductType())
                .revenueCategory(req.getProductType()) // default same as type
                .isActive(true)
                .build();
        product = productRepository.save(product);
        auditService.log("Product", product.getId(), "CREATE", null, req);
        return toResponse(product, st.getName());
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CATALOG_MANAGE')")
    public ProductResponse update(Long id, String name, String status) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));
        if (name != null) product.setName(name);
        if (status != null) product.setIsActive("active".equals(status));
        product = productRepository.save(product);
        auditService.log("Product", product.getId(), "UPDATE", null, null);
        return toResponse(product, null);
    }

    @Transactional(readOnly = true)
    public Page<ProductResponse> list(Pageable pageable) {
        return productRepository.findByTenantId(TenantContext.getCurrentTenantId(), pageable)
                .map(p -> toResponse(p, null));
    }

    @Transactional(readOnly = true)
    public ProductResponse getById(Long id) {
        return productRepository.findById(id)
                .map(p -> toResponse(p, null))
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));
    }

    private ProductResponse toResponse(Product p, String serviceTypeName) {
        return ProductResponse.builder()
                .id(p.getId()).code(p.getCode()).name(p.getName())
                .productType(p.getProductType())
                .status(p.getIsActive() ? "active" : "discontinued")
                .createdAt(p.getCreatedAt())
                .serviceTypeName(serviceTypeName)
                .build();
    }
}
