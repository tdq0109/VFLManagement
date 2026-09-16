package vn.vfl.crm.controller.catalog;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.vfl.crm.dto.catalog.*;
import vn.vfl.crm.dto.common.ApiResponse;
import vn.vfl.crm.dto.common.PageResponse;
import vn.vfl.crm.service.catalog.ProductService;
import vn.vfl.crm.service.catalog.ProductVersionService;

@RestController
@RequestMapping("/api/v1/catalog")
@RequiredArgsConstructor
public class CatalogController {

    private final ProductService productService;
    private final ProductVersionService versionService;

    // ═══ Products ═══

    @PostMapping("/products")
    public ResponseEntity<ApiResponse<ProductResponse>> createProduct(
            @Valid @RequestBody CreateProductRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(productService.create(req)));
    }

    @GetMapping("/products")
    public ResponseEntity<ApiResponse<PageResponse<ProductResponse>>> listProducts(
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(productService.list(pageable))));
    }

    @GetMapping("/products/{id}")
    public ResponseEntity<ApiResponse<ProductResponse>> getProduct(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(productService.getById(id)));
    }

    @PatchMapping("/products/{id}")
    public ResponseEntity<ApiResponse<ProductResponse>> updateProduct(
            @PathVariable Long id,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.ok(productService.update(id, name, status)));
    }

    // ═══ Product Versions ═══

    @PostMapping("/products/{productId}/versions")
    public ResponseEntity<ApiResponse<ProductVersionResponse>> createVersion(
            @PathVariable Long productId, @Valid @RequestBody CreateVersionRequest req) {
        return ResponseEntity.ok(ApiResponse.ok(versionService.create(productId, req)));
    }

    @GetMapping("/products/{productId}/versions")
    public ResponseEntity<ApiResponse<PageResponse<ProductVersionResponse>>> listVersions(
            @PathVariable Long productId, @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.ok(PageResponse.of(versionService.listByProduct(productId, pageable))));
    }

    @GetMapping("/product-versions/{id}")
    public ResponseEntity<ApiResponse<ProductVersionResponse>> getVersion(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok(versionService.getById(id)));
    }
}
