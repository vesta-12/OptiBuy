package kz.optibuy.catalog.api;

import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.catalog.service.AdminProducts;
import kz.optibuy.catalog.service.AdminProducts.AdminProduct;
import kz.optibuy.catalog.service.AdminProducts.ProductMergeResult;
import kz.optibuy.catalog.service.AdminProducts.ProductQuery;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.PageResponse;

/**
 * The moderation of products that suppliers made ({@code docs/api/08-admin.md}, "Товары"; D-32). Only the operator reaches
 * these paths; anybody else gets {@code 404}. The staff check is the first thing the service does.
 */
@RestController
@RequestMapping("/api/admin/products")
class AdminProductController {

    private final AdminProducts products;

    AdminProductController(AdminProducts products) {
        this.products = products;
    }

    /** {@code sort=name|createdAt|updatedAt|offersCount}, {@code name,asc} by default; the queue is {@code reviewStatus=UNREVIEWED&sort=createdAt}. */
    @GetMapping
    PageResponse<AdminProduct> list(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "reviewStatus", required = false) String reviewStatus,
            @RequestParam(name = "originKind", required = false) String originKind,
            @RequestParam(name = "archived", defaultValue = "false") boolean archived, Pageable pageable) {
        return PageResponse.from(products.list(user.id(), new ProductQuery(q, categoryId, reviewStatus, originKind, archived),
                pageable));
    }

    @PostMapping("/{id}/verify")
    AdminProduct verify(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return products.verify(user.id(), id);
    }

    @PostMapping("/{id}/merge")
    ProductMergeResult merge(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @RequestBody MergeRequest body) {
        return products.merge(user.id(), id, body.intoProductId(), body.version());
    }

    /** {@code {intoProductId, version}}; a missing field is judged by the service, after the user is known to be an operator. */
    record MergeRequest(UUID intoProductId, Long version) {
    }
}
