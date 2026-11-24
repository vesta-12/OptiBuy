package kz.optibuy.catalog.service;

import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import kz.optibuy.catalog.OffersShown;
import kz.optibuy.catalog.SaleUnit;

import kz.optibuy.catalog.persistence.OfferQueries;
import kz.optibuy.catalog.persistence.OfferQueries.Found;
import kz.optibuy.catalog.persistence.OfferQueries.OfferRow;
import kz.optibuy.catalog.persistence.OfferQueries.Scope;
import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.catalog.persistence.ProductSearch;
import kz.optibuy.catalog.persistence.ProductSearch.Order;
import kz.optibuy.catalog.persistence.ProductSearch.ProductFilter;
import kz.optibuy.catalog.service.CatalogProducts.AttributeValue;
import kz.optibuy.delivery.DeliveryCoverage;
import kz.optibuy.delivery.DeliveryTermsDirectory;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierDirectory;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The offers of a café's catalog (F-CAT-02, F-CAT-03, F-CAT-06; C-02, C-03, C-05, C-08).
 * <p>
 * What a café sees is decided in {@link OfferQueries}: a published offer of a published supplier, public or from the
 * café's own private price list. Another café's private offer is "not found". Unknown is never zero: a price that is
 * not known has no unit price, and a price whose pack cannot be counted in the unit of the product has none either.
 */
@Service
public class CatalogOffers {

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private static final int MAX_QUERY_LENGTH = 200;
    private static final Map<String, String> SORTABLE = Map.of("unitPrice", "unitPrice", "supplierName", "supplierName",
            "priceUpdatedAt", "priceUpdatedAt");

    /** {@code Offer} of {@code docs/api/03-catalog.md}. */
    public record OfferView(UUID id, SupplierRef supplier, UUID productId, String title, String brand,
            String imageUrl, List<AttributeValue> attributes, Match match, PackSpec pack, Price price, UnitPrice unitPrice,
            String priceStatus, Instant priceUpdatedAt, LocalDate priceValidUntil, String availability,
            Instant availabilityUpdatedAt, Tri zoneCoverage, String visibility, DataSource source, boolean isDemo,
            SaleUnit saleUnit, Money saleUnitPrice, SupplierAddressView supplierAddress, boolean pickupAvailable,
            @JsonIgnore String saleUnitKey) {
    }

    /** How the offer fits the product of the catalog. */
    public record Match(String status, List<MatchDifference> differences) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MatchDifference(String key, String name, String expected, String actual) {
    }

    /** The price for one unit of the product, counted by the server. */
    public record UnitPrice(Money amount, MeasureUnit per) {
    }

    /**
     * {@code onlyMySuppliers} (D-35): only the offers of the suppliers on the café's "my suppliers" list.
     */
    public record ProductOffersQuery(UUID branchId, boolean includeUnsuitable, boolean onlyMySuppliers) {
    }

    private final CatalogDoor door;
    private final SupplierDirectory suppliers;
    private final DeliveryCoverage delivery;
    private final DeliveryTermsDirectory deliveryTerms;
    private final CategoryDirectory categories;
    private final ProductSearch products;
    private final OfferQueries offers;
    private final AttributeLabels attributeLabels;
    private final SaleUnits saleUnits;
    private final JsonMapper json;
    private final SupplierScope scope;
    private final ApplicationEventPublisher events;

    CatalogOffers(CatalogDoor door, SupplierDirectory suppliers, DeliveryCoverage delivery, DeliveryTermsDirectory deliveryTerms,
            CategoryDirectory categories,
            ProductSearch products, OfferQueries offers, AttributeLabels attributeLabels, SaleUnits saleUnits, JsonMapper json,
            SupplierScope scope, ApplicationEventPublisher events) {
        this.events = events;
        this.door = door;
        this.suppliers = suppliers;
        this.delivery = delivery;
        this.deliveryTerms = deliveryTerms;
        this.categories = categories;
        this.products = products;
        this.offers = offers;
        this.attributeLabels = attributeLabels;
        this.saleUnits = saleUnits;
        this.json = json;
        this.scope = scope;
    }

    /**
     * The offers for a product, by {@code unitPrice} (default; offers whose price is unknown, or whose pack cannot be
     * counted in the unit of the product, come last), {@code supplierName} or {@code priceUpdatedAt}.
     *
     * @throws ApiException 404 for a product that is missing or hidden from cafés, for an organization that is not the
     *         user's or not a café, and for a branch that is not the café's; 400 {@code INVALID_SORT}
     */
    @Transactional(readOnly = true)
    public Page<OfferView> ofProduct(UUID organizationId, UUID userId, UUID productId, ProductOffersQuery query,
            Pageable pageable, Locale language) {
        BranchRef branch = door.enter(organizationId, userId, query.branchId());
        // D-35: without the café's blocked suppliers; with "only mine", only its own
        Set<UUID> published = scope.visible(organizationId, query.onlyMySuppliers());
        // the same search as the product card: one place decides which products a café may see
        if (products.find(new ProductFilter(organizationId, published, productId, null, null, List.of(), Map.of(), false,
                Order.NAME_ASC, false), Pageable.ofSize(1)).ids().isEmpty()) {
            throw ApiException.notFound("Product not found").withMessage("NOT_FOUND.product");
        }
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by("unitPrice"));
        List<OfferRow> rows = offers.ofProduct(new Scope(organizationId, published), productId, query.includeUnsuitable());
        List<OfferView> views = new ArrayList<>(views(organizationId, rows, branch, language));
        views.sort(order(page.getSort()));
        Page<OfferView> shown = slice(views, page);
        announceShown(organizationId, shown.getContent());
        return shown;
    }

    /** D-40: the offers of the page a cafe was shown. A failure of a listener never fails the read. */
    private void announceShown(UUID cafeOrganizationId, List<OfferView> shown) {
        if (shown.isEmpty()) {
            return;
        }
        try {
            Map<UUID, Set<UUID>> bySupplier = new HashMap<>();
            shown.forEach(offer -> bySupplier.computeIfAbsent(offer.supplier().id(), id -> new HashSet<>()).add(offer.id()));
            events.publishEvent(new OffersShown(cafeOrganizationId, bySupplier));
        } catch (RuntimeException ignored) {
            // statistics are never worth a failed read
        }
    }

    /**
     * M-08: the offers a calculation may use for these products, in the view a café reads (the same rule of what is
     * visible, the same builder: one place decides). No access check: the caller has made it. The branch gives the
     * zone for {@code zoneCoverage}.
     */
    @Transactional(readOnly = true)
    public List<OfferView> visibleFor(UUID organizationId, Set<UUID> productIds, BranchRef branch, Locale language) {
        List<OfferRow> rows = offers.ofProductsForCalculation(new Scope(organizationId, suppliers.publishedIds()), productIds);
        return views(organizationId, rows, branch, language);
    }

    /**
     * D-33: the visible offers among these ids (the cart of a café). An id that is not visible to this café is simply not
     * in the answer. No access check: the caller has made it.
     */
    @Transactional(readOnly = true)
    public List<OfferView> visibleByIds(UUID organizationId, Set<UUID> offerIds, BranchRef branch, Locale language) {
        List<OfferRow> rows = offers.byIds(new Scope(organizationId, suppliers.publishedIds()), offerIds);
        return views(organizationId, rows, branch, language);
    }

    /** @throws ApiException 404 for an offer that is missing or that this café may not see, with the same answer */
    @Transactional(readOnly = true)
    public OfferView get(UUID organizationId, UUID userId, UUID offerId, UUID branchId, Locale language) {
        BranchRef branch = door.enter(organizationId, userId, branchId);
        OfferRow row = offers.find(new Scope(organizationId, scope.visible(organizationId, false)), offerId)
                .orElseThrow(() -> ApiException.notFound("Offer not found").withMessage("NOT_FOUND.offer"));
        return views(organizationId, List.of(row), branch, language).getFirst();
    }

    /**
     * The visible offers of one published supplier by title; {@code text} looks in the title and the brand.
     *
     * @throws ApiException 404 for a supplier whose profile is not published or does not exist
     */
    @Transactional(readOnly = true)
    public Page<OfferView> ofSupplier(UUID organizationId, UUID userId, UUID supplierId, String text, UUID categoryId,
            UUID branchId, Pageable pageable, Locale language) {
        BranchRef branch = door.enter(organizationId, userId, branchId);
        Set<UUID> published = suppliers.publishedIds();
        if (!published.contains(supplierId)) {
            throw ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier");
        }
        Pageable page = Pageable.ofSize(pageable.getPageSize()).withPage(pageable.getPageNumber());
        if (scope.blocked(organizationId).contains(supplierId)) {
            // D-35: the profile of a blocked supplier opens, its offers are hidden
            return new PageImpl<>(List.of(), page, 0);
        }
        Found found = offers.ofSupplier(new Scope(organizationId, published), supplierId, normalized(text), categoryId, page);
        return new PageImpl<>(views(organizationId, found.rows(), branch, language), page, found.total());
    }

    // ------------------------------------------------------------------------------------------ building the answer

    private List<OfferView> views(UUID organizationId, List<OfferRow> rows, BranchRef branch, Locale language) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<UUID> supplierIds = new HashSet<>();
        Set<UUID> categoryIds = new HashSet<>();
        for (OfferRow row : rows) {
            supplierIds.add(row.supplierId());
            if (row.effectiveCategoryId() != null) {
                categoryIds.add(row.effectiveCategoryId());
            }
        }
        Map<UUID, SupplierCard> cards = suppliers.findAll(supplierIds);
        Map<UUID, CategoryRef> categoryById = categories.findAll(categoryIds);
        Map<UUID, Tri> coverage = branch == null ? null : delivery.coverage(supplierIds, branch.deliveryZoneId());
        Set<UUID> pickup = deliveryTerms.pickupAvailable(supplierIds);
        LocalDate today = LocalDate.now(ALMATY);
        Set<UUID> mine = scope.mine(organizationId);
        List<OfferView> views = new ArrayList<>();
        for (OfferRow row : rows) {
            SupplierCard card = cards.get(row.supplierId());
            views.add(view(row, SupplierRef.of(card, mine.contains(row.supplierId())), categoryById.get(row.effectiveCategoryId()),
                    coverage == null ? null : coverage.getOrDefault(row.supplierId(), Tri.UNKNOWN), today, language,
                    SupplierAddressView.of(card.address(), language), pickup.contains(row.supplierId())));
        }
        return views;
    }

    private OfferView view(OfferRow row, SupplierRef supplier, CategoryRef category, Tri coverage, LocalDate today,
            Locale language, SupplierAddressView supplierAddress, boolean pickupAvailable) {
        return new OfferView(row.id(), supplier, row.productId(), row.title(), row.brand(),
                row.imageUrl(), attributeLabels.of(storedAttributes(row.attributesJson()), category, language), match(row), row.pack(),
                row.price(), unitPrice(row), priceStatus(row, today), row.priceUpdatedAt(), row.priceValidUntil(),
                row.availability(), row.availabilityUpdatedAt(), coverage, row.visibility(), row.source(), row.demo(),
                saleUnits.of(row.pack(), row.price(), row.soldByWeight(), row.weightStep(), row.weightMin(), language),
                SaleUnits.unitPrice(row.pack(), row.price(), row.soldByWeight()), supplierAddress, pickupAvailable,
                SaleUnits.key(row.pack(), row.soldByWeight(), row.price().per()));
    }

    /** The status the supplier gave, but a price past its valid-until date needs an update (D-09). */
    private static String priceStatus(OfferRow row, LocalDate today) {
        boolean expired = row.priceValidUntil() != null && row.priceValidUntil().isBefore(today);
        return expired && !"UNKNOWN".equals(row.priceStatus()) ? "NEEDS_UPDATE" : row.priceStatus();
    }

    /**
     * The price for one unit of the product. {@code null} when the price is unknown, the offer is not bound to a
     * product, the pack cannot be counted in the unit of the product, or the result is not above zero: never zero.
     */
    private static UnitPrice unitPrice(OfferRow row) {
        MeasureUnit base = row.productBaseUnit();
        if (base == null || !row.price().isKnown()) {
            return null;
        }
        try {
            Money perUnit = row.price().perUnit(base, row.pack(), RoundingMode.HALF_UP).map(Price::amount).orElse(null);
            return perUnit == null || !perUnit.isPositive() ? null : new UnitPrice(perUnit, base);
        } catch (IllegalArgumentException differentUnits) {
            return null;
        }
    }

    private Match match(OfferRow row) {
        if (row.matchStatus() == null) {
            return null;
        }
        List<MatchDifference> differences;
        try {
            differences = row.matchDifferencesJson() == null ? List.of()
                    : json.readValue(row.matchDifferencesJson(), new TypeReference<List<MatchDifference>>() { });
        } catch (JacksonException unreadable) {
            differences = List.of();
        }
        return new Match(row.matchStatus(), differences);
    }

    private List<StoredAttribute> storedAttributes(String text) {
        if (text == null) {
            return List.of();
        }
        try {
            return json.readValue(text, new TypeReference<List<StoredAttribute>>() { });
        } catch (JacksonException unreadable) {
            return List.of();
        }
    }

    // ------------------------------------------------------------------------------------------ order and paging

    /** The first requested order that is not the tie-breaker; {@code id} always breaks a tie. */
    private static Comparator<OfferView> order(Sort sort) {
        Comparator<OfferView> byId = Comparator.comparing(OfferView::id);
        for (Sort.Order requested : sort) {
            Comparator<OfferView> chosen = switch (requested.getProperty()) {
                case "unitPrice" -> byUnitPrice(requested.isDescending());
                case "supplierName" -> direction(Comparator.comparing(
                        (OfferView view) -> view.supplier().name().toLowerCase(Locale.ROOT)), requested.isDescending());
                case "priceUpdatedAt" -> byInstant(requested.isDescending());
                default -> null;
            };
            if (chosen != null) {
                return chosen.thenComparing(byId);
            }
        }
        return byId;
    }

    private static Comparator<OfferView> direction(Comparator<OfferView> ascending, boolean descending) {
        return descending ? ascending.reversed() : ascending;
    }

    /** Offers with a unit price first, then known prices that do not convert, then unknown prices. */
    private static Comparator<OfferView> byUnitPrice(boolean descending) {
        Comparator<OfferView> amount = Comparator.comparing((OfferView view) -> view.unitPrice().amount().amount());
        Comparator<OfferView> group = Comparator.comparingInt(CatalogOffers::priceGroup);
        return group.thenComparing((first, second) -> priceGroup(first) != 0 ? 0
                : (descending ? -amount.compare(first, second) : amount.compare(first, second)));
    }

    private static int priceGroup(OfferView view) {
        return view.unitPrice() != null ? 0 : view.price().isKnown() ? 1 : 2;
    }

    private static Comparator<OfferView> byInstant(boolean descending) {
        return (first, second) -> {
            if (first.priceUpdatedAt() == null || second.priceUpdatedAt() == null) {
                return first.priceUpdatedAt() == second.priceUpdatedAt() ? 0 : first.priceUpdatedAt() == null ? 1 : -1;
            }
            int result = first.priceUpdatedAt().compareTo(second.priceUpdatedAt());
            return descending ? -result : result;
        };
    }

    private static <T> Page<T> slice(List<T> all, Pageable page) {
        int from = (int) Math.min(page.getOffset(), all.size());
        int to = Math.min(from + page.getPageSize(), all.size());
        return new PageImpl<>(new ArrayList<>(all.subList(from, to)), page, all.size());
    }

    /** Lower case, ё as е and single spaces; {@code null} for nothing to look for. */
    static String normalized(String text) {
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
}
