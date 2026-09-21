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
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.ProductRepository;
import vn.vfl.crm.repository.ProductVersionRepository;
import vn.vfl.crm.service.AuditService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class ProductVersionService {

    private final ProductVersionRepository versionRepository;
    private final ProductRepository productRepository;
    private final AuditService auditService;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('CATALOG_MANAGE')")
    public ProductVersionResponse create(Long productId, CreateVersionRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found"));

        // Auto-increment version number
        int nextVersion = versionRepository.countByProductId(productId) + 1;

        ProductVersion pv = ProductVersion.builder()
                .tenant(tenant)
                .product(product)
                .versionNo(nextVersion)
                .validFrom(req.getValidFrom() != null ? req.getValidFrom() : OffsetDateTime.now())
                .validTo(req.getValidTo())
                .listPriceGross(req.getListPriceGross())
                .taxRate(req.getTaxRate() != null ? req.getTaxRate() : BigDecimal.ZERO)
                .durationMonths(req.getDurationMonths())
                .durationDays(req.getDurationDays())
                .maxParticipants(req.getMaxParticipants())
                .activationPaymentRatio(req.getActivationPaymentRatio())
                .maxFreezeCount(req.getMaxFreezeCount())
                .maxFreezeDays(req.getMaxFreezeDays())
                .cancelCutoffMinutes(req.getCancelCutoffMinutes())
                .deductLateCancel(req.getDeductLateCancel())
                .deductNoShow(req.getDeductNoShow())
                .terms(req.getTerms())
                .maxDiscountRate(req.getMaxDiscountRate())
                .sessionMinutes(req.getSessionMinutes())
                .purchaseLimitPerCustomer(req.getPurchaseLimitPerCustomer())
                .eligibilityNote(req.getEligibilityNote())
                .build(); // các giá trị null còn lại được gán mặc định trong @PrePersist

        pv = versionRepository.save(pv);
        auditService.log("ProductVersion", pv.getId(), "CREATE", null, req);
        return toResponse(pv);
    }

    @Transactional(readOnly = true)
    public Page<ProductVersionResponse> listByProduct(Long productId, Pageable pageable) {
        return versionRepository.findByTenantIdAndProductId(
                TenantContext.getCurrentTenantId(), productId, pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public ProductVersionResponse getById(Long id) {
        return versionRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Version not found"));
    }

    private ProductVersionResponse toResponse(ProductVersion pv) {
        return ProductVersionResponse.builder()
                .id(pv.getId())
                .productId(pv.getProduct().getId())
                .productCode(pv.getProduct().getCode())
                .productName(pv.getProduct().getName())
                .versionNo(pv.getVersionNo())
                .listPriceGross(pv.getListPriceGross())
                .taxRate(pv.getTaxRate())
                .validFrom(pv.getValidFrom())
                .validTo(pv.getValidTo())
                .durationMonths(pv.getDurationMonths())
                .durationDays(pv.getDurationDays())
                .maxParticipants(pv.getMaxParticipants())
                .activationPaymentRatio(pv.getActivationPaymentRatio())
                .maxFreezeCount(pv.getMaxFreezeCount())
                .maxFreezeDays(pv.getMaxFreezeDays())
                .cancelCutoffMinutes(pv.getCancelCutoffMinutes())
                .deductLateCancel(pv.getDeductLateCancel())
                .deductNoShow(pv.getDeductNoShow())
                .terms(pv.getTerms())
                .maxDiscountRate(pv.getMaxDiscountRate())
                .sessionMinutes(pv.getSessionMinutes())
                .purchaseLimitPerCustomer(pv.getPurchaseLimitPerCustomer())
                .eligibilityNote(pv.getEligibilityNote())
                .status(pv.getValidTo() == null || pv.getValidTo().isAfter(OffsetDateTime.now())
                        ? "active" : "superseded")
                .createdAt(pv.getCreatedAt())
                .updatedAt(pv.getUpdatedAt())
                .build();
    }
}
