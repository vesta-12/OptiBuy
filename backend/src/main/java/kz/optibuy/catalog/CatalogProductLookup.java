package kz.optibuy.catalog;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.persistence.Product;
import kz.optibuy.catalog.persistence.ProductRepository;
import kz.optibuy.catalog.persistence.ProductSearch;
import kz.optibuy.catalog.persistence.ProductSearch.Order;
import kz.optibuy.catalog.persistence.ProductSearch.ProductFilter;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * Read-only questions about products for other modules (M-05: the need of a café takes products from the catalog).
 * It does not check the access of a user: the caller has called {@code OrganizationAccess#require} first.
 * <p>
 * What a café may see is decided by the same query as the product list ({@link ProductSearch}), so there is one rule:
 * a hidden product is simply not found.
 */
@Service
public class CatalogProductLookup {

    private final ProductSearch search;
    private final ProductRepository products;
    private final SupplierDirectory suppliers;

    CatalogProductLookup(ProductSearch search, ProductRepository products, SupplierDirectory suppliers) {
        this.search = search;
        this.products = products;
        this.suppliers = suppliers;
    }

    /** The product, if this café may see it; empty for a missing product and for one that is hidden from cafés. */
    @Transactional(readOnly = true)
    public Optional<ProductRef> findVisible(UUID cafeOrganizationId, UUID productId) {
        ProductSearch.Found found = search.find(new ProductFilter(cafeOrganizationId, suppliers.publishedIds(), productId,
                null, null, List.of(), Map.of(), false, Order.NAME_ASC, false), Pageable.ofSize(1));
        if (found.ids().isEmpty()) {
            return Optional.empty();
        }
        return products.findById(productId).map(CatalogProductLookup::ref);
    }

    /**
     * The products that exist, by id, visible or not: for the names of items that are already in a need, which stay
     * readable if the product is hidden later. An id without a product is not in the map.
     */
    @Transactional(readOnly = true)
    public Map<UUID, ProductRef> findAll(Iterable<UUID> productIds) {
        Map<UUID, ProductRef> found = new HashMap<>();
        products.findAllById(productIds).forEach(product -> found.put(product.getId(), ref(product)));
        return found;
    }

    private static ProductRef ref(Product product) {
        String kazakh = product.getNameKk() == null || product.getNameKk().isBlank() ? null : product.getNameKk();
        return new ProductRef(product.getId(), new LocalizedText(product.getNameRu(), kazakh), product.getCategoryId(),
                product.getBaseUnit());
    }
}
