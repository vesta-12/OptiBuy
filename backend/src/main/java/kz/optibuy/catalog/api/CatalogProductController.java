package kz.optibuy.catalog.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.catalog.service.CatalogProducts;
import kz.optibuy.catalog.service.CatalogProducts.ProductDetail;
import kz.optibuy.catalog.service.CatalogProducts.ProductQuery;
import kz.optibuy.catalog.service.CatalogProducts.ProductSummary;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.PageResponse;

/** The catalog of a café: search, filters and the product card ({@code docs/api/03-catalog.md}). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/catalog/products")
class CatalogProductController {

    private static final String ATTRIBUTE_PREFIX = "attr.";

    private final CatalogProducts catalog;

    CatalogProductController(CatalogProducts catalog) {
        this.catalog = catalog;
    }

    /**
     * {@code sort=relevance|name,asc}; {@code attr.<key>=<value>} filters by a characteristic, {@code brand} may be
     * repeated. The category is matched exactly: its subcategories are not included.
     */
    @GetMapping
    PageResponse<ProductSummary> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "brand", required = false) List<String> brand,
            @RequestParam(name = "branchId", required = false) UUID branchId,
            @RequestParam(name = "onlyWithOffers", defaultValue = "false") boolean onlyWithOffers,
            @RequestParam(name = "onlyMySuppliers", defaultValue = "false") boolean onlyMySuppliers,
            @RequestParam MultiValueMap<String, String> allParameters, Pageable pageable, Locale language) {
        ProductQuery query = new ProductQuery(q, categoryId, brand == null ? List.of() : brand,
                attributes(allParameters), branchId, onlyWithOffers, onlyMySuppliers);
        return PageResponse.from(catalog.list(organizationId, user.id(), query, pageable, language));
    }

    @GetMapping("/{productId}")
    ProductDetail get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID productId, @RequestParam(name = "branchId", required = false) UUID branchId,
            Locale language) {
        return catalog.get(organizationId, user.id(), productId, branchId, language);
    }

    /** D-35: "similar products", {@code size} at most 12 (8 by default); a plain list, not a page. */
    @GetMapping("/{productId}/similar")
    List<ProductSummary> similar(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID productId, @RequestParam(name = "branchId", required = false) UUID branchId,
            @RequestParam(name = "size", required = false) Integer size, Locale language) {
        return catalog.similar(organizationId, user.id(), productId, branchId, size, language);
    }

    private static Map<String, List<String>> attributes(MultiValueMap<String, String> parameters) {
        Map<String, List<String>> attributes = new LinkedHashMap<>();
        parameters.forEach((name, values) -> {
            if (name.startsWith(ATTRIBUTE_PREFIX)) {
                attributes.put(name.substring(ATTRIBUTE_PREFIX.length()), values);
            }
        });
        return attributes;
    }
}
