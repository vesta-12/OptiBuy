package kz.optibuy.catalog.service;

import static kz.optibuy.identity.Permission.CATALOG_READ;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.ProductNames;
import kz.optibuy.catalog.SimilarProductLookup;
import kz.optibuy.catalog.SimilarProductLookup.SimilarProduct;
import kz.optibuy.catalog.persistence.Offer;
import kz.optibuy.catalog.persistence.OfferRepository;
import kz.optibuy.catalog.persistence.Product;
import kz.optibuy.catalog.persistence.Product.ReviewStatus;
import kz.optibuy.catalog.persistence.ProductRepository;
import kz.optibuy.catalog.persistence.ProductSearch;
import kz.optibuy.catalog.persistence.ProductSearch.Found;
import kz.optibuy.catalog.persistence.ProductSearch.Order;
import kz.optibuy.catalog.persistence.ProductSearch.ProductFilter;
import kz.optibuy.delivery.DeliveryCoverage;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.reference.CategoryRef.AttributeType;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.i18n.ApiLanguages;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The product list and the product card of a café (F-CAT-01, F-CAT-02; C-02, C-03).
 * <p>
 * Every method starts with the access check. What a café sees is decided here and in the queries, not in the screen:
 * <ul>
 *   <li>products that are not archived and {@code VERIFIED} (D-32: one that a supplier made stays hidden, with its
 *       offers, until an operator verifies or merges it); a hidden product is "not found", like a missing one;</li>
 *   <li>offers that are published, from a published supplier, and public or from this café's own private price list.
 *       Another café's private offer is never counted.</li>
 * </ul>
 * Unknown prices never count towards "from …" and are never zero.
 */
@Service
public class CatalogProducts {

    static final int MAX_QUERY_LENGTH = 200;
    static final int MAX_ATTRIBUTE_VALUE_LENGTH = 200;

    private static final Pattern ATTRIBUTE_KEY = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final Map<String, String> SORTABLE = Map.of("relevance", "relevance", "name", "name");

    /** A product of the list, as in the contract ({@code ProductSummary}). Texts are in the language of the request. */
    public record ProductSummary(UUID id, String name, String displayName, UUID categoryId, String categoryName, String brand,
            List<AttributeValue> attributes, MeasureUnit baseUnit, String imageUrl, ReviewStatus reviewStatus,
            boolean isDemo, Offers offers) {
    }

    /** The card of a product ({@code ProductDetail}): the summary and what the category says about its characteristics. */
    public record ProductDetail(UUID id, String name, String displayName, UUID categoryId, String categoryName, String brand,
            List<AttributeValue> attributes, MeasureUnit baseUnit, String imageUrl, ReviewStatus reviewStatus,
            boolean isDemo, Offers offers, String description, List<AttributeDefinition> attributeDefs) {
    }

    /** {@code inZoneCount} is {@code null} when no branch was asked about. */
    public record Offers(int count, Integer inZoneCount, PriceFrom priceFrom, boolean hasPrivate) {
    }

    /** The lowest known price per unit of the product, and the offer it comes from. */
    public record PriceFrom(Money amount, MeasureUnit per, UUID offerId) {
    }

    public record AttributeValue(String key, String name, String value, String display) {
    }

    public record AttributeDefinition(String key, String name, AttributeType type, String unit,
            List<OptionLabel> options, boolean filterable, boolean matchRelevant) {
    }

    public record OptionLabel(String value, String label) {
    }

    /**
     * What the user asked for. {@code attributes} maps a key to the values that are alternatives of each other.
     * {@code onlyMySuppliers} (D-35): only products that have an offer of a supplier on the café's "my suppliers" list.
     */
    public record ProductQuery(String text, UUID categoryId, List<String> brands, Map<String, List<String>> attributes,
            UUID branchId, boolean onlyWithOffers, boolean onlyMySuppliers) {
    }

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final DeliveryCoverage delivery;
    private final CategoryDirectory categories;
    private final ProductSearch search;
    private final ProductRepository products;
    private final OfferRepository offers;
    private final AttributeLabels attributeLabels;
    private final SupplierScope scope;
    private final SimilarProductLookup similar;

    CatalogProducts(OrganizationAccess access, CafeBranches cafes,
            DeliveryCoverage delivery, CategoryDirectory categories, ProductSearch search, ProductRepository products,
            OfferRepository offers, AttributeLabels attributeLabels, SupplierScope scope,
            SimilarProductLookup similar) {
        this.access = access;
        this.cafes = cafes;
        this.delivery = delivery;
        this.categories = categories;
        this.search = search;
        this.products = products;
        this.offers = offers;
        this.attributeLabels = attributeLabels;
        this.scope = scope;
        this.similar = similar;
    }

    /**
     * @throws ApiException 404 for an organization that is not the user's or not a café, and for a branch that is
     *         not the café's; 403 without the permission; 400 {@code INVALID_SORT}
     */
    @Transactional(readOnly = true)
    public Page<ProductSummary> list(UUID organizationId, UUID userId, ProductQuery query, Pageable pageable,
            Locale language) {
        access.require(organizationId, userId, CATALOG_READ);
        cafes.requireCafe(organizationId);
        BranchRef branch = query.branchId() == null ? null : cafes.requireBranch(organizationId, query.branchId());

        String text = normalized(query.text());
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by(text == null ? "name" : "relevance"));
        // D-35: the suppliers this café may see: published, not blocked by it, and with "only mine" only its own
        Set<UUID> published = scope.visible(organizationId, query.onlyMySuppliers());
        Order order = order(page.getSort(), text != null);
        Found found = search.find(new ProductFilter(organizationId, published, null, text, query.categoryId(),
                nonBlank(query.brands()), checkedAttributes(query.attributes()),
                query.onlyWithOffers() || query.onlyMySuppliers(), order,
                ApiLanguages.KK.getLanguage().equals(language.getLanguage())), page);

        List<ProductSummary> items = cards(found.ids(), organizationId, published, branch, language).stream()
                .map(Card::summary).toList();
        return new PageImpl<>(items, page, found.total());
    }

    /** @throws ApiException 404 for a product that is missing or hidden from cafés, with the same answer */
    @Transactional(readOnly = true)
    public ProductDetail get(UUID organizationId, UUID userId, UUID productId, UUID branchId, Locale language) {
        access.require(organizationId, userId, CATALOG_READ);
        cafes.requireCafe(organizationId);
        BranchRef branch = branchId == null ? null : cafes.requireBranch(organizationId, branchId);

        Set<UUID> published = scope.visible(organizationId, false);
        // the same search as the list, narrowed to one id: one place decides what a café may see
        Found found = search.find(new ProductFilter(organizationId, published, productId, null, null, List.of(),
                Map.of(), false, Order.NAME_ASC, false), Pageable.ofSize(1));
        if (found.ids().isEmpty()) {
            throw ApiException.notFound("Product not found").withMessage("NOT_FOUND.product");
        }
        return cards(found.ids(), organizationId, published, branch, language).getFirst().detail();
    }

    static final int DEFAULT_SIMILAR = 8;
    static final int MAX_SIMILAR = 12;

    /**
     * D-35: the products similar to this one, most similar first (same category and base unit, a similar name, the same value
     * of the characteristics that matter), only those with an offer this café may see. The suppliers the café blocked do not
     * count. {@code size} is at most {@value #MAX_SIMILAR} (more is cut), {@value #DEFAULT_SIMILAR} when {@code null}.
     *
     * @throws ApiException 404 for a product that is missing or hidden from cafés; 400 for a {@code size} below 1
     */
    @Transactional(readOnly = true)
    public List<ProductSummary> similar(UUID organizationId, UUID userId, UUID productId, UUID branchId, Integer size,
            Locale language) {
        access.require(organizationId, userId, CATALOG_READ);
        cafes.requireCafe(organizationId);
        BranchRef branch = branchId == null ? null : cafes.requireBranch(organizationId, branchId);
        if (size != null && size < 1) {
            throw new FieldValidationException("size", "VALIDATION.invalid");
        }
        int limit = size == null ? DEFAULT_SIMILAR : Math.min(size, MAX_SIMILAR);
        Set<UUID> visible = scope.visible(organizationId, false);
        Found found = search.find(new ProductFilter(organizationId, visible, productId, null, null, List.of(), Map.of(), false,
                Order.NAME_ASC, false), Pageable.ofSize(1));
        if (found.ids().isEmpty()) {
            throw ApiException.notFound("Product not found").withMessage("NOT_FOUND.product");
        }
        List<UUID> ids = similar.similarProducts(organizationId, productId, limit, false).stream().map(SimilarProduct::productId)
                .toList();
        return cards(ids, organizationId, visible, branch, language).stream().map(Card::summary).toList();
    }

    private static Order order(Sort sort, boolean hasText) {
        for (Sort.Order requested : sort) {
            if (requested.getProperty().equals("relevance")) {
                return hasText ? Order.RELEVANCE : Order.NAME_ASC;
            }
            if (requested.getProperty().equals("name")) {
                return requested.isDescending() ? Order.NAME_DESC : Order.NAME_ASC;
            }
        }
        return hasText ? Order.RELEVANCE : Order.NAME_ASC;
    }

    /** Lower case, ё as е and single spaces: what the generated {@code search_text} of a product looks like. */
    private static String normalized(String text) {
        if (text == null) {
            return null;
        }
        String value = text.strip().toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ");
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > MAX_QUERY_LENGTH) {
            throw new FieldValidationException("q", "VALIDATION.tooLong");
        }
        return value;
    }

    private static List<String> nonBlank(List<String> values) {
        return values.stream().filter(value -> !value.isBlank()).map(String::strip).toList();
    }

    private static Map<String, List<String>> checkedAttributes(Map<String, List<String>> attributes) {
        Map<String, List<String>> checked = new LinkedHashMap<>();
        attributes.forEach((key, values) -> {
            if (!ATTRIBUTE_KEY.matcher(key).matches()) {
                throw new FieldValidationException("attr." + key, "VALIDATION.invalid");
            }
            List<String> clean = nonBlank(values);
            if (clean.isEmpty() || clean.stream().anyMatch(value -> value.length() > MAX_ATTRIBUTE_VALUE_LENGTH)) {
                throw new FieldValidationException("attr." + key, "VALIDATION.invalid");
            }
            checked.put(key, clean);
        });
        return checked;
    }

    // ------------------------------------------------------------------------------------------ building the answer

    private List<Card> cards(List<UUID> ids, UUID organizationId, Set<UUID> published, BranchRef branch, Locale language) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<UUID, Product> byId = new HashMap<>();
        products.findAllById(ids).forEach(product -> byId.put(product.getId(), product));
        Map<UUID, CategoryRef> categoryById = categories.findAll(
                byId.values().stream().map(Product::getCategoryId).collect(java.util.stream.Collectors.toSet()));

        Map<UUID, List<Offer>> offersByProduct = visibleOffers(ids, organizationId, published);
        Map<UUID, Tri> coverage = branch == null ? null : delivery.coverage(
                offersByProduct.values().stream().flatMap(Collection::stream).map(Offer::getSupplierId)
                        .collect(java.util.stream.Collectors.toSet()), branch.deliveryZoneId());

        List<Card> cards = new ArrayList<>();
        for (UUID id : ids) {
            Product product = byId.get(id);
            cards.add(new Card(product, categoryById.get(product.getCategoryId()),
                    offerStats(product, offersByProduct.getOrDefault(id, List.of()), coverage), language));
        }
        return cards;
    }

    private Map<UUID, List<Offer>> visibleOffers(List<UUID> productIds, UUID organizationId, Set<UUID> published) {
        Map<UUID, List<Offer>> byProduct = new HashMap<>();
        if (published.isEmpty()) {
            return byProduct;
        }
        for (Offer offer : offers.findVisible(productIds, published, organizationId)) {
            byProduct.computeIfAbsent(offer.getProductId(), id -> new ArrayList<>()).add(offer);
        }
        return byProduct;
    }

    private static Offers offerStats(Product product, List<Offer> visible, Map<UUID, Tri> coverage) {
        boolean hasPrivate = visible.stream().anyMatch(Offer::isPrivate);
        Integer inZone = coverage == null ? null
                : (int) visible.stream().filter(offer -> coverage.get(offer.getSupplierId()) == Tri.YES).count();
        return new Offers(visible.size(), inZone, priceFrom(product.getBaseUnit(), visible), hasPrivate);
    }

    /**
     * The lowest known price per unit of the product. An offer counts only when its price is known and the unit of its
     * pack converts to the unit of the product (litres and millilitres, kilograms and grams): a price per bottle of
     * a product counted in kilograms says nothing here. A price that comes out as zero after the conversion does not
     * count either: a price is never zero.
     */
    private static PriceFrom priceFrom(MeasureUnit base, List<Offer> visible) {
        PriceFrom best = null;
        for (Offer offer : visible) {
            Price price = offer.price();
            if (price == null) {
                continue;
            }
            Money perUnit;
            try {
                perUnit = price.perUnit(base, offer.pack(), RoundingMode.HALF_UP).map(Price::amount).orElse(null);
            } catch (IllegalArgumentException differentUnits) {
                continue;
            }
            if (perUnit == null || !perUnit.isPositive()) {
                continue;
            }
            if (best == null || perUnit.compareTo(best.amount()) < 0
                    || perUnit.compareTo(best.amount()) == 0 && offer.getId().compareTo(best.offerId()) < 0) {
                best = new PriceFrom(perUnit, base, offer.getId());
            }
        }
        return best;
    }

    /** A product with what is needed to show it: its category, its offers' summary and the language. */
    private final class Card {

        private final Product product;
        private final CategoryRef category;
        private final Offers offers;
        private final Locale language;

        Card(Product product, CategoryRef category, Offers offers, Locale language) {
            this.product = product;
            this.category = category;
            this.offers = offers;
            this.language = language;
        }

        ProductSummary summary() {
            return new ProductSummary(product.getId(), name(), displayName(), product.getCategoryId(), categoryName(), product.getBrand(),
                    attributes(), product.getBaseUnit(), product.getImageUrl(), product.getReviewStatus(),
                    product.isDemo(), offers);
        }

        ProductDetail detail() {
            return new ProductDetail(product.getId(), name(), displayName(), product.getCategoryId(), categoryName(), product.getBrand(),
                    attributes(), product.getBaseUnit(), product.getImageUrl(), product.getReviewStatus(),
                    product.isDemo(), offers, localized(product.getDescriptionRu(), product.getDescriptionKk()),
                    definitions());
        }

        private String name() {
            return localized(product.getNameRu(), product.getNameKk());
        }

        private String displayName() {
            return ProductNames.display(name(), product.getBrand());
        }

        private String localized(String ru, String kk) {
            if (ru == null) {
                return null;
            }
            return new LocalizedText(ru, kk == null || kk.isBlank() ? null : kk).in(language);
        }

        private String categoryName() {
            return category == null ? "" : category.name(language);
        }

        private List<AttributeValue> attributes() {
            return attributeLabels.of(product.getAttributes(), category, language);
        }

        private List<AttributeDefinition> definitions() {
            return CatalogProducts.definitions(category, language);
        }
    }

    /** What the category says about its characteristics, in the language of the request; shared with the supplier's cabinet. */
    static List<AttributeDefinition> definitions(CategoryRef category, Locale language) {
        if (category == null) {
            return List.of();
        }
        return category.attributeDefs().stream().map(def -> new AttributeDefinition(def.key(), def.name().in(language),
                def.type(), def.unit(),
                def.type() == AttributeType.ENUM
                        ? def.options().stream().map(o -> new OptionLabel(o.value(), o.label().in(language))).toList()
                        : null,
                def.filterable(), def.matchRelevant())).toList();
    }
}
