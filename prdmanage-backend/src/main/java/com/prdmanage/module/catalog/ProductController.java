package com.prdmanage.module.catalog;

import static com.prdmanage.module.catalog.CatalogTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
class ProductController {

    private final ProductService products;
    private final CatalogLinks links;

    private final NumberSequenceService numbers;

    ProductController(ProductService products, CatalogLinks links, NumberSequenceService numbers) {
        this.numbers = numbers;
        this.products = products;
        this.links = links;
    }

    @GetMapping("/api/products")
    Result<PageResult<Product>> list(@AuthenticationPrincipal CurrentUser actor, @ModelAttribute ProductFilters filters,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(defaultValue = "1") int pageNum,
                                    @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(products.list(actor, filters, sort, pageNum, pageSize));
    }

    @GetMapping({"/api/products/hardware", "/api/software-products"})
    Result<PageResult<Product>> byType(@AuthenticationPrincipal CurrentUser actor, @ModelAttribute ProductFilters filters,
                                       @RequestParam(required = false) String sort,
                                       @RequestParam(defaultValue = "1") int pageNum,
                                       @RequestParam(defaultValue = "10") int pageSize, jakarta.servlet.http.HttpServletRequest request) {
        var selected = new ProductFilters(filters.q(), type(request), filters.softwareType(), filters.status());
        return Result.ok(products.list(actor, selected, sort, pageNum, pageSize));
    }

    @GetMapping({"/api/products/hardware/{id}", "/api/software-products/{id}"})
    Result<Product> detail(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                           jakarta.servlet.http.HttpServletRequest request) {
        return Result.ok(products.detail(actor, type(request), id));
    }

    @PostMapping({"/api/products/hardware", "/api/software-products"})
    Result<Product> create(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody ProductWrite data,
                           jakarta.servlet.http.HttpServletRequest request) {
        return Result.ok(products.create(actor, type(request), data, numbers.next(SequenceKey.OA_HARDWARE)));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping({"/api/products/hardware/{id}", "/api/software-products/{id}"})
    Result<Product> update(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                           @Valid @RequestBody ProductWrite data, jakarta.servlet.http.HttpServletRequest request) {
        return Result.ok(products.update(actor, type(request), id, data));
    }

    @GetMapping({"/api/products/hardware/{id}/related", "/api/software-products/{id}/related"})
    Result<List<Product>> related(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                  jakarta.servlet.http.HttpServletRequest request) {
        return Result.ok(links.related(actor, type(request), id));
    }

    @GetMapping({"/api/products/hardware/{id}/issues", "/api/software-products/{id}/issues"})
    Result<PageResult<IssueLink>> issues(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                        @RequestParam(defaultValue = "1") int pageNum,
                                        @RequestParam(defaultValue = "10") int pageSize, jakarta.servlet.http.HttpServletRequest request) {
        return Result.ok(links.issues(actor, type(request).target, id, pageNum, pageSize));
    }

    @GetMapping("/api/software-products/{id}/versions")
    Result<List<SoftwareVersion>> versions(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(products.versions(actor, id));
    }

    @PostMapping("/api/software-products/{id}/versions")
    Result<SoftwareVersion> createVersion(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                          @Valid @RequestBody VersionWrite data) {
        return Result.ok(products.createVersion(actor, id, data));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/api/software-products/{id}/versions/{versionId}")
    Result<SoftwareVersion> editVersion(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                                        @PathVariable @Positive long versionId, @Valid @RequestBody VersionWrite data) {
        return Result.ok(products.editVersion(actor, id, versionId, data));
    }

    @PostMapping("/api/software-products/{id}/versions/{versionId}/publish")
    Result<Product> publish(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id,
                            @PathVariable @Positive long versionId, @Valid @RequestBody PublishVersion data) {
        return Result.ok(products.publish(actor, id, versionId, data));
    }

    private static ProductType type(jakarta.servlet.http.HttpServletRequest request) {
        return request.getServletPath().startsWith("/api/software-products") ? ProductType.SOFTWARE : ProductType.HARDWARE;
    }
}
