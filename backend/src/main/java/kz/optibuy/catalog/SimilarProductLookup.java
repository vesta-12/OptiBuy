package kz.optibuy.catalog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.persistence.Product;
import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.catalog.persistence.ProductRepository;
import kz.optibuy.catalog.persistence.ProductSearch;
import kz.optibuy.catalog.service.SupplierScope;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.reference.CategoryRef.AttributeDef;

/**
 * The products similar to a product, for the "similar products" of the product card and the "alternatives" of the optimizer
 * (D-35). It does not check the access of a user: the caller has called {@code OrganizationAccess#require} first.
 * <p>
 * Only what a cafe may see counts: products that are not archived and {@code VERIFIED}, of the same category and the same
 * base unit, that have an offer this cafe may see (a published supplier that the cafe did not block). The product itself is
 * not in the answer. The rule of similarity is {@link ProductSimilarity}.
 */
@Service
public class SimilarProductLookup {

    /** A similar product and how similar it is ({@link ProductSimilarity#score}); higher is more similar. */
    public record SimilarProduct(UUID productId, int score) {
    }

    private final ProductSearch search;
    private final ProductRepository products;
    private final CategoryDirectory categories;
    private final SupplierScope scope;

    SimilarProductLookup(ProductSearch search, ProductRepository products, CategoryDirectory categories, SupplierScope scope) {
        this.search = search;
        this.products = products;
        this.categories = categories;
        this.scope = scope;
    }

    /**
     * The most similar products first, then by name (Russian); at most {@code limit}. Empty when the product does not exist
     * or nothing is similar.
     *
     * @param onlyMySuppliers only products that have an offer of a supplier the cafe marked as its own
     */
    @Transactional(readOnly = true)
    public List<SimilarProduct> similarProducts(UUID cafeOrganizationId, UUID productId, int limit, boolean onlyMySuppliers) {
        Product source = products.findById(productId).orElse(null);
        if (source == null || limit < 1) {
            return List.of();
        }
        Set<UUID> suppliers = scope.visible(cafeOrganizationId, onlyMySuppliers);
        List<UUID> candidateIds = search.similarCandidates(cafeOrganizationId, suppliers, source.getCategoryId(),
                source.getBaseUnit(), productId);
        if (candidateIds.isEmpty()) {
            return List.of();
        }
        CategoryRef category = categories.findAll(Set.of(source.getCategoryId())).get(source.getCategoryId());
        Set<String> relevantKeys = new HashSet<>();
        if (category != null) {
            category.attributeDefs().stream().filter(AttributeDef::matchRelevant).forEach(def -> relevantKeys.add(def.key()));
        }
        ProductSimilarity.Candidate wanted = candidate(source, relevantKeys);
        List<Scored> scored = new ArrayList<>();
        for (Product other : products.findAllById(candidateIds)) {
            int score = ProductSimilarity.score(wanted, candidate(other, relevantKeys));
            if (score > 0) {
                scored.add(new Scored(other, score));
            }
        }
        scored.sort(Comparator.comparingInt(Scored::score).reversed()
                .thenComparing((Scored item) -> item.product().getNameRu().toLowerCase(Locale.ROOT))
                .thenComparing(item -> item.product().getId()));
        return scored.stream().limit(limit).map(item -> new SimilarProduct(item.product().getId(), item.score())).toList();
    }

    private record Scored(Product product, int score) {
    }

    private static ProductSimilarity.Candidate candidate(Product product, Set<String> relevantKeys) {
        Map<String, String> relevant = new HashMap<>();
        for (StoredAttribute attribute : product.getAttributes()) {
            if (relevantKeys.contains(attribute.key()) && attribute.value() != null && !attribute.value().isBlank()) {
                relevant.put(attribute.key(), attribute.value());
            }
        }
        return new ProductSimilarity.Candidate(product.getNameRu(), product.getBrand(), relevant);
    }
}
