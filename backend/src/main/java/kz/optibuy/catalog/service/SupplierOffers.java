package kz.optibuy.catalog.service;

import static kz.optibuy.identity.Permission.CATALOG_MANAGE;
import static kz.optibuy.identity.Permission.SUPPLIER_DATA_READ;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.persistence.Offer;
import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.ProductNames;
import kz.optibuy.catalog.persistence.OfferProducts;
import kz.optibuy.catalog.persistence.OfferRepository;
import kz.optibuy.catalog.persistence.OfferSpecifications;
import kz.optibuy.catalog.persistence.OfferSpecifications.OwnOffers;
import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.reference.CategoryRef.AttributeDef;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;
import kz.optibuy.supplier.OwnSupplier;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * The offers of a supplier in its cabinet (F-SUP-04, F-SUP-05; S-02, S-03). Every method starts with
 * {@link SupplierDirectory#authorizeOwn}: the user is a member of the supplier organization and has the permission;
 * only then the offers of that supplier are read or written. An offer of another supplier is "not found", like a
 * missing one, and in a bulk call it is simply not among the results.
 * <p>
 * What is sent is what is stored: a price per box never becomes a price per piece. An unknown price is {@code null}
 * and never zero; it does not block publication ("цена по запросу"). Saved calculations are never touched: they keep
 * their own snapshots.
 */
@Service
public class SupplierOffers {

    /** The product belongs to another supplier and no operator has checked it yet (U-05). */
    static final String PRODUCT_NOT_REVIEWED = "PRODUCT_NOT_REVIEWED";

    static final int MAX_TITLE = 300;
    static final int MAX_SKU = 100;
    static final int MAX_BRAND = 200;
    static final int MAX_LABEL = 100;
    static final int MAX_ATTRIBUTES = 50;
    static final int MAX_ATTRIBUTE_VALUE = 200;
    static final int MAX_INNER_COUNT = 100_000;
    public static final int MAX_BULK = 500;

    private static final Pattern ATTRIBUTE_KEY = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final Set<String> STATUSES = Set.of(Offer.STATUS_DRAFT, Offer.STATUS_PUBLISHED, Offer.STATUS_ARCHIVED);
    private static final Map<String, String> SORTABLE = Map.of("title", "title", "priceUpdatedAt", "priceUpdatedAt",
            "status", "status");

    public record AttributeInput(String key, String value) {
    }

    /** What a new offer is made of ({@code OfferInput}). Optional texts that are blank are stored as nothing. */
    public record NewOffer(String title, String sku, String brand, UUID categoryId, UUID productId,
            List<AttributeInput> attributes, PackSpec pack, Price price, LocalDate priceValidUntil,
            Availability availability, boolean soldByWeight, BigDecimal weightStep, BigDecimal weightMin) {
    }

    /**
     * What a PATCH changes. {@code null} means "not sent, leave as it is"; for the fields that can be cleared an
     * empty {@code Optional} means "sent as null, clear it".
     */
    public record OfferChanges(String title, Optional<String> sku, Optional<String> brand, Optional<UUID> categoryId,
            Optional<UUID> productId, List<AttributeInput> attributes, PackSpec pack, Price price,
            Optional<LocalDate> priceValidUntil, Availability availability, Boolean soldByWeight, Optional<BigDecimal> weightStep,
            Optional<BigDecimal> weightMin) {
    }

    /** What the list asks for. */
    public record OfferQuery(String text, String status, UUID categoryId, boolean needsUpdate, boolean unmatched) {
    }

    public record Rejection(UUID offerId, String code) {
    }

    public record PublishResult(List<UUID> published, List<Rejection> rejected) {
    }

    // ---- the answer, as in the contract ({@code SupplierOffer}); the texts are in the language of the request ----

    public record SupplierOfferView(UUID id, UUID productId, String title, String brand, List<AttributeView> attributes,
            MatchView match, PackSpec pack, Price price, UnitPriceView unitPrice, String priceStatus,
            Instant priceUpdatedAt, LocalDate priceValidUntil, Availability availability,
            Instant availabilityUpdatedAt, DataSource source, boolean isDemo, String status, String sku,
            UUID categoryId, String matchReview, String productReviewStatus, List<String> missingDocuments, long version,
            boolean soldByWeight,
            @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal weightStep,
            @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal weightMin,
            kz.optibuy.catalog.SaleUnit saleUnit, Money saleUnitPrice) {
    }

    public record AttributeView(String key, String name, String value, String display) {
    }

    public record MatchView(String status, List<Map<String, String>> differences) {
    }

    public record UnitPriceView(Money amount, MeasureUnit per) {
    }

    private final SupplierDirectory suppliers;
    private final OfferRepository offers;
    private final OfferProducts products;
    private final CategoryDirectory categories;
    private final ApiMessages messages;
    private final SaleUnits saleUnits;
    private final Clock clock;

    SupplierOffers(SupplierDirectory suppliers, OfferRepository offers, OfferProducts products,
            CategoryDirectory categories, ApiMessages messages, SaleUnits saleUnits, ObjectProvider<Clock> clock) {
        this.suppliers = suppliers;
        this.offers = offers;
        this.products = products;
        this.categories = categories;
        this.messages = messages;
        this.saleUnits = saleUnits;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    // ------------------------------------------------------------------------------------------------- reading

    /** @throws ApiException 404 for an organization that is not the user's or not a supplier; 403; 400 {@code INVALID_SORT} */
    @Transactional
    public Page<SupplierOfferView> list(UUID organizationId, UUID userId, OfferQuery query, Pageable pageable,
            Locale language) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, SUPPLIER_DATA_READ);
        String status = query.status() == null ? null : query.status().strip();
        if (status != null && !STATUSES.contains(status)) {
            throw new FieldValidationException("status", "VALIDATION.invalid");
        }
        String text = query.text() == null || query.text().isBlank() ? null : query.text().strip();
        if (text != null && text.length() > MAX_TITLE) {
            throw new FieldValidationException("q", "VALIDATION.tooLong");
        }
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by("title"));
        Page<Offer> found = offers.findAll(OfferSpecifications.of(new OwnOffers(own.id(), text, status,
                query.categoryId(), query.needsUpdate(), query.unmatched(), today())), page);
        Views views = views(found.getContent(), language);
        return found.map(views::of);
    }

    /** @throws ApiException 404 for an offer that is missing or another supplier's, with the same answer */
    @Transactional
    public SupplierOfferView get(UUID organizationId, UUID userId, UUID offerId, Locale language) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, SUPPLIER_DATA_READ);
        return view(requireOwn(offerId, own), language);
    }

    // ------------------------------------------------------------------------------------------------- writing

    /**
     * @throws ApiException 403 without {@code CATALOG_MANAGE}; 409 {@code PRODUCT_NOT_REVIEWED}
     * @throws FieldValidationException 400 for a category that cannot be chosen, a product that does not exist and
     *         the fields that Bean Validation cannot judge
     */
    @Transactional
    public SupplierOfferView create(UUID organizationId, UUID userId, NewOffer input, Locale language) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, CATALOG_MANAGE);
        Instant now = clock.instant();
        String title = checkedTitle(input.title());
        List<StoredAttribute> attributes = checkedAttributes(input.attributes());
        PackSpec pack = checkedPack(input.pack());
        Price price = checkedPrice(input.price(), pack);
        if (input.categoryId() != null) {
            requireSelectable(input.categoryId());
        }
        OfferProducts.Bound product = input.productId() == null ? null : requireBindable(input.productId(), own.id());

        Offer offer = Offer.draft(own.id(), title, pack, price, input.availability(), now);
        // D-32: the article is made here from the title, the brand and the pack; what the client sent as "sku" is ignored
        // D-34: an offer on a product has the brand of the product; its supplier does not name one
        String brand = product != null ? offerBrandOfProduct(product, input.brand()) : cleanBrand(input.brand());
        String sku = SkuGenerator.generate(title, brand, pack, candidate -> offers.existsBySupplierIdAndSku(own.id(), candidate));
        offer.describe(title, sku, brand, input.categoryId(), attributes, now);
        if (input.productId() != null) {
            offer.matchTo(input.productId(), now);
        }
        offer.changePriceValidUntil(input.priceValidUntil(), today(), now);
        BigDecimal[] weight = checkedWeight(input.soldByWeight(), input.weightStep(), input.weightMin(), price);
        offer.sellBy(input.soldByWeight(), weight[0], weight[1], now);
        return view(offers.saveAndFlush(offer), language);
    }

    /**
     * Only what is sent changes. A price or a pack that changes moves {@code priceUpdatedAt}; an availability that
     * changes moves {@code availabilityUpdatedAt}; the words do not move either. A published offer stays published.
     *
     * @throws ApiException 404; 409 {@code CONCURRENT_MODIFICATION} for a stale version; 409 {@code CONFLICT} for
     *         an archived offer; 409 {@code PRODUCT_NOT_REVIEWED}
     */
    @Transactional
    public SupplierOfferView update(UUID organizationId, UUID userId, UUID offerId, OfferChanges changes,
            long clientVersion, Locale language) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, CATALOG_MANAGE);
        Offer offer = requireOwn(offerId, own);
        VersionCheck.require(clientVersion, offer.getVersion());
        if (Offer.STATUS_ARCHIVED.equals(offer.getStatus())) {
            throw ApiException.conflict(ErrorCodes.CONFLICT, "An archived offer cannot be changed")
                    .withMessage("CONFLICT.offerArchived");
        }
        Instant now = clock.instant();
        LocalDate today = today();

        String title = changes.title() == null ? offer.getTitle() : checkedTitle(changes.title());
        // D-32: the article is made once, at creation; a "sku" in the request is ignored
        String sku = offer.getSku();
        String brand = offer.getBrand();
        UUID categoryId = offer.getCategoryId();
        if (changes.categoryId() != null) {
            categoryId = changes.categoryId().orElse(null);
            if (categoryId != null && !categoryId.equals(offer.getCategoryId())) {
                requireSelectable(categoryId);
            }
        }
        List<StoredAttribute> attributes = changes.attributes() == null ? offer.getAttributes()
                : checkedAttributes(changes.attributes());

        PackSpec pack = changes.pack() == null ? null : checkedPack(changes.pack());
        Price price = changes.price() == null ? null : checkedPrice(changes.price(), pack == null ? offer.pack() : pack);
        if (price == null && pack != null) {
            // a new pack must still fit the basis of the price that stays
            checkedPrice(offer.price() != null ? offer.price() : Price.unknown(offer.getPricePer()), pack);
        }
        OfferProducts.Bound product = null;
        UUID productId = offer.getProductId();
        if (changes.productId() != null) {
            productId = changes.productId().orElse(null);
            if (productId != null && !productId.equals(offer.getProductId())) {
                product = requireBindable(productId, own.id());
            }
            if (!java.util.Objects.equals(productId, offer.getProductId())) {
                offer.matchTo(productId, now);
            }
        }
        if (productId != null) {
            // D-34: the brand is the product's; a product that cannot be read any more (archived) leaves the stored one
            if (product == null) {
                product = products.find(productId).orElse(null);
            }
            if (product != null) {
                brand = offerBrandOfProduct(product, changes.brand() == null ? null : changes.brand().orElse(null));
            } else {
                brand = offer.getBrand();
            }
        } else if (changes.brand() != null) {
            brand = cleanBrand(changes.brand().orElse(null));
        }

        offer.describe(title, sku, brand, categoryId, attributes, now);
        if (pack != null) {
            offer.changePack(pack, now);
        }
        if (price != null) {
            offer.changePrice(price, now);
        }
        if (changes.priceValidUntil() != null) {
            offer.changePriceValidUntil(changes.priceValidUntil().orElse(null), today, now);
        }
        if (changes.availability() != null) {
            offer.changeAvailability(changes.availability(), now);
        }
        boolean byWeight = changes.soldByWeight() == null ? offer.isSoldByWeight() : changes.soldByWeight();
        BigDecimal step = changes.weightStep() == null ? offer.getWeightStep() : changes.weightStep().orElse(null);
        BigDecimal min = changes.weightMin() == null ? offer.getWeightMin() : changes.weightMin().orElse(null);
        BigDecimal[] weight = checkedWeight(byWeight, step, min, price != null ? price
                : offer.price() != null ? offer.price() : Price.unknown(offer.getPricePer()));
        offer.sellBy(byWeight, weight[0], weight[1], now);
        return view(offers.saveAndFlush(offer), language);
    }

    /**
     * Publishes what can be published and says why the rest cannot. An offer that is already published stays
     * published and is in the answer. An unknown price does not block ("цена по запросу"). A supplier that is not
     * verified publishes nothing. An id that is not this supplier's is rejected as {@code NOT_FOUND}.
     */
    @Transactional
    public PublishResult publish(UUID organizationId, UUID userId, List<UUID> offerIds) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, CATALOG_MANAGE);
        List<UUID> ids = distinct(offerIds);
        List<UUID> published = new ArrayList<>();
        List<Rejection> rejected = new ArrayList<>();
        if (!own.verified()) {
            ids.forEach(id -> rejected.add(new Rejection(id, "NOT_VERIFIED")));
            return new PublishResult(published, rejected);
        }
        Map<UUID, Offer> mine = byId(offers.findOwnAll(ids, own.id()));
        Instant now = clock.instant();
        for (UUID id : ids) {
            Offer offer = mine.get(id);
            String code = offer == null ? "NOT_FOUND" : blocker(offer);
            if (code != null) {
                rejected.add(new Rejection(id, code));
            } else {
                if (!Offer.STATUS_PUBLISHED.equals(offer.getStatus())) {
                    offer.publish(now);
                }
                published.add(id);
            }
        }
        offers.flush();
        return new PublishResult(published, rejected);
    }

    /** Idempotent; an id that is not this supplier's is not in the answer. */
    @Transactional
    public List<UUID> archive(UUID organizationId, UUID userId, List<UUID> offerIds) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, CATALOG_MANAGE);
        List<UUID> ids = distinct(offerIds);
        Map<UUID, Offer> found = byId(offers.findOwnAll(ids, own.id()));
        Instant now = clock.instant();
        List<UUID> archived = new ArrayList<>();
        for (UUID id : ids) {
            Offer offer = found.get(id);
            if (offer != null) {
                if (!Offer.STATUS_ARCHIVED.equals(offer.getStatus())) {
                    offer.archive(now);
                }
                archived.add(id);
            }
        }
        offers.flush();
        return archived;
    }

    /**
     * "The data are up to date today" (S-03): the dates of the price and the availability move to now and the values
     * stay. Archived offers and ids that are not this supplier's are not in the answer. With {@code availability}
     * or {@code priceValidUntil} those are set too.
     */
    @Transactional
    public List<UUID> confirmActuality(UUID organizationId, UUID userId, List<UUID> offerIds, Availability availability,
            LocalDate priceValidUntil) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, CATALOG_MANAGE);
        List<UUID> ids = distinct(offerIds);
        Map<UUID, Offer> found = byId(offers.findOwnAll(ids, own.id()));
        Instant now = clock.instant();
        LocalDate today = today();
        List<UUID> confirmed = new ArrayList<>();
        for (UUID id : ids) {
            Offer offer = found.get(id);
            if (offer == null || Offer.STATUS_ARCHIVED.equals(offer.getStatus())) {
                continue;
            }
            if (availability != null) {
                offer.changeAvailability(availability, now);
            }
            if (priceValidUntil != null) {
                offer.changePriceValidUntil(priceValidUntil, today, now);
            }
            offer.confirmActuality(now);
            confirmed.add(id);
        }
        offers.flush();
        return confirmed;
    }

    // ------------------------------------------------------------------------------------------------- rules

    /** The first reason an offer cannot be published, or {@code null}. */
    private String blocker(Offer offer) {
        if (Offer.STATUS_ARCHIVED.equals(offer.getStatus())) {
            return "ARCHIVED";
        }
        if (offer.getCategoryId() == null) {
            return "CATEGORY_REQUIRED";
        }
        PackSpec pack;
        try {
            pack = offer.pack();
        } catch (IllegalArgumentException invalid) {
            return "PACK_INVALID";
        }
        if (offer.hasKnownPrice() && !basisFits(offer.getPricePer(), pack)) {
            return "PRICE_BASIS_MISSING";
        }
        return null;
    }

    private static boolean basisFits(PriceBasis per, PackSpec pack) {
        return per.unit().map(unit -> unit.isConvertibleTo(pack.content().unit())).orElse(true);
    }

    String checkedTitle(String title) {
        String text = title == null ? "" : title.strip();
        if (text.isEmpty()) {
            throw new FieldValidationException("title", "VALIDATION.required");
        }
        if (text.length() > MAX_TITLE) {
            throw new FieldValidationException("title", "VALIDATION.tooLong");
        }
        return text;
    }

    static String blankToNull(String text, String field, int max) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String stripped = text.strip();
        if (stripped.length() > max) {
            throw new FieldValidationException(field, "VALIDATION.tooLong");
        }
        return stripped;
    }

    static List<StoredAttribute> checkedAttributes(List<AttributeInput> attributes) {
        if (attributes == null) {
            return List.of();
        }
        if (attributes.size() > MAX_ATTRIBUTES) {
            throw new FieldValidationException("attributes", "VALIDATION.tooMany");
        }
        List<StoredAttribute> checked = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < attributes.size(); i++) {
            AttributeInput attribute = attributes.get(i);
            String where = "attributes[" + i + "]";
            if (attribute == null || attribute.key() == null || !ATTRIBUTE_KEY.matcher(attribute.key()).matches()) {
                throw new FieldValidationException(where + ".key", "VALIDATION.invalid");
            }
            if (attribute.value() == null || attribute.value().isBlank()) {
                throw new FieldValidationException(where + ".value", "VALIDATION.required");
            }
            if (attribute.value().length() > MAX_ATTRIBUTE_VALUE) {
                throw new FieldValidationException(where + ".value", "VALIDATION.tooLong");
            }
            if (!keys.add(attribute.key())) {
                throw new FieldValidationException(where + ".key", "VALIDATION.duplicate");
            }
            checked.add(new StoredAttribute(attribute.key(), attribute.value().strip()));
        }
        return checked;
    }

    static PackSpec checkedPack(PackSpec pack) {
        if (pack.innerCount() > MAX_INNER_COUNT) {
            throw new FieldValidationException("pack.innerCount", "VALIDATION.invalid");
        }
        if (pack.label() != null && pack.label().length() > MAX_LABEL) {
            throw new FieldValidationException("pack.label", "VALIDATION.tooLong");
        }
        return pack;
    }

    /** A decimal sent as a string (Decimal of the contract); anything else is VALIDATION.invalid on the field. */
    public static BigDecimal decimal(String field, String text) {
        if (text == null) {
            return null;
        }
        try {
            return kz.optibuy.shared.money.DecimalText.parse(field, text);
        } catch (kz.optibuy.shared.api.InvalidValueException notADecimal) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
    }

    static final BigDecimal MAX_WEIGHT = new BigDecimal("9999");

    /**
     * D-33: by weight the price must be per KG or L; the step (default 0.1) is above zero, the minimum (default the step) is
     * not below it, both have at most three decimals and fit 9999. Not by weight: no step and no minimum.
     *
     * @return {step, min}, both null when not sold by weight
     */
    static BigDecimal[] checkedWeight(boolean soldByWeight, BigDecimal step, BigDecimal min, Price price) {
        if (!soldByWeight) {
            return new BigDecimal[] {null, null};
        }
        if (price.per() != PriceBasis.KG && price.per() != PriceBasis.L) {
            throw new FieldValidationException("soldByWeight", "VALIDATION.weightNeedsKgOrL");
        }
        BigDecimal checkedStep = step == null ? SaleUnits.DEFAULT_STEP : step;
        if (checkedStep.signum() <= 0 || checkedStep.stripTrailingZeros().scale() > 3 || checkedStep.compareTo(MAX_WEIGHT) > 0) {
            throw new FieldValidationException("weightStep", "VALIDATION.invalid");
        }
        BigDecimal checkedMin = min == null ? checkedStep : min;
        if (checkedMin.compareTo(checkedStep) < 0 || checkedMin.stripTrailingZeros().scale() > 3
                || checkedMin.compareTo(MAX_WEIGHT) > 0) {
            throw new FieldValidationException("weightMin", "VALIDATION.invalid");
        }
        return new BigDecimal[] {kz.optibuy.catalog.SaleUnit.plain(checkedStep), kz.optibuy.catalog.SaleUnit.plain(checkedMin)};
    }

    /** A known price is above zero, and a price per unit is in a unit that the content of the pack converts to. */
    static Price checkedPrice(Price price, PackSpec pack) {
        if (price.isKnown() && !price.amount().isPositive()) {
            throw new FieldValidationException("price.amount", "VALIDATION.amountNotPositive");
        }
        if (!basisFits(price.per(), pack)) {
            throw new FieldValidationException("price.per", "VALIDATION.priceBasisMismatch");
        }
        return price;
    }

    void requireSelectable(UUID categoryId) {
        if (!categories.selectableIds(Set.of(categoryId)).contains(categoryId)) {
            throw new FieldValidationException("categoryId", "VALIDATION.categoryNotAvailable");
        }
    }

    /**
     * A product that is not archived. One that no operator has checked can be bound only by the supplier that
     * created it (U-05): for another supplier it is {@code 409 PRODUCT_NOT_REVIEWED}.
     */
    OfferProducts.Bound requireBindable(UUID productId, UUID supplierId) {
        OfferProducts.Bound product = products.find(productId)
                .orElseThrow(() -> new FieldValidationException("productId", "VALIDATION.productNotAvailable"));
        if (!product.reviewed() && !supplierId.equals(product.createdBySupplierId())) {
            throw ApiException.conflict(PRODUCT_NOT_REVIEWED, "The product is not reviewed and belongs to another supplier");
        }
        return product;
    }

    /**
     * D-34: the brand of an offer bound to a product is the brand of the product. A brand in the request is a mistake of the
     * client ({@code 400} on {@code brand}), not something to correct silently.
     */
    static String offerBrandOfProduct(OfferProducts.Bound product, String requested) {
        if (requested != null && !requested.isBlank()) {
            throw new FieldValidationException("brand", "VALIDATION.brandOfProduct");
        }
        return product.brand();
    }

    /** The brand of an offer without a product: cleaned like the brand of a product, at most {@value #MAX_BRAND} long. */
    static String cleanBrand(String value) {
        String brand = ProductNames.cleanBrand(value);
        if (brand != null && brand.length() > MAX_BRAND) {
            throw new FieldValidationException("brand", "VALIDATION.tooLong");
        }
        return brand;
    }

    /** The product an offer is bound to, empty when it does not exist or is archived; for the price list import. */
    Optional<OfferProducts.Bound> boundProduct(UUID productId) {
        return products.find(productId);
    }

    private Offer requireOwn(UUID offerId, OwnSupplier own) {
        return offers.findOwn(offerId, own.id())
                .orElseThrow(() -> ApiException.notFound("Offer not found").withMessage("NOT_FOUND.offer"));
    }

    private static List<UUID> distinct(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new FieldValidationException("offerIds", "VALIDATION.required");
        }
        if (ids.size() > MAX_BULK) {
            throw new FieldValidationException("offerIds", "VALIDATION.tooMany");
        }
        if (ids.contains(null)) {
            throw new FieldValidationException("offerIds", "VALIDATION.invalid");
        }
        return List.copyOf(new LinkedHashSet<>(ids));
    }

    private static Map<UUID, Offer> byId(List<Offer> found) {
        Map<UUID, Offer> byId = new LinkedHashMap<>();
        found.forEach(offer -> byId.put(offer.getId(), offer));
        return byId;
    }

    private LocalDate today() {
        // the pilot works in Almaty (UTC+5); the term of a price ends with the local day
        return LocalDate.now(clock.withZone(ZoneOffset.ofHours(5)));
    }

    // ------------------------------------------------------------------------------------------------- the answer

    private SupplierOfferView view(Offer offer, Locale language) {
        return views(List.of(offer), language).of(offer);
    }

    private Views views(List<Offer> found, Locale language) {
        Set<UUID> categoryIds = new HashSet<>();
        found.stream().map(Offer::getCategoryId).filter(java.util.Objects::nonNull).forEach(categoryIds::add);
        Set<UUID> productIds = new HashSet<>();
        found.stream().map(Offer::getProductId).filter(java.util.Objects::nonNull).forEach(productIds::add);
        return new Views(categories.findAll(categoryIds), products.reviewStatuses(productIds), language, today());
    }

    private final class Views {

        private final Map<UUID, CategoryRef> categoryById;
        private final Map<UUID, String> productStatus;
        private final Locale language;
        private final LocalDate today;

        Views(Map<UUID, CategoryRef> categoryById, Map<UUID, String> productStatus, Locale language, LocalDate today) {
            this.categoryById = categoryById;
            this.productStatus = productStatus;
            this.language = language;
            this.today = today;
        }

        SupplierOfferView of(Offer offer) {
            CategoryRef category = offer.getCategoryId() == null ? null : categoryById.get(offer.getCategoryId());
            PackSpec stored = offer.pack();
            PackSpec pack = new PackSpec(stored.kind(), stored.innerCount(), stored.content(),
                    stored.label() != null ? stored.label() : label(stored));
            Price price = offer.price() != null ? offer.price() : Price.unknown(offer.getPricePer());
            MatchView match = offer.getMatchStatus() == null ? null
                    : new MatchView(offer.getMatchStatus(), offer.getMatchDifferences());
            DataSource source = new DataSource(DataSource.Kind.valueOf(offer.getSourceKind()),
                    offer.getSourceLabel(), offer.getSourceUrl());
            return new SupplierOfferView(offer.getId(), offer.getProductId(), offer.getTitle(), offer.getBrand(),
                    attributes(offer, category), match, pack, price, unitPrice(offer, pack), offer.priceStatusOn(today),
                    offer.getPriceUpdatedAt(), offer.getPriceValidUntil(), offer.getAvailability(),
                    offer.getAvailabilityUpdatedAt(), source, offer.isDemo(), offer.getStatus(), offer.getSku(),
                    offer.getCategoryId(), offer.getMatchReview(),
                    offer.getProductId() == null ? null : productStatus.get(offer.getProductId()), List.of(), offer.getVersion(),
                    offer.isSoldByWeight(), kz.optibuy.catalog.SaleUnit.plain(offer.getWeightStep()),
                    kz.optibuy.catalog.SaleUnit.plain(offer.getWeightMin()),
                    saleUnits.of(pack, price, offer.isSoldByWeight(), offer.getWeightStep(), offer.getWeightMin(), language),
                    SaleUnits.unitPrice(pack, price, offer.isSoldByWeight()));
        }

        /** «Ящик 12 × 1 л»: the form of the pack, how many items, what is in each. Text for people only. */
        private String label(PackSpec pack) {
            String kind = localized("REFERENCE.packKind." + pack.kind().name());
            String unit = localized("REFERENCE.unit." + pack.content().unit().name() + ".short");
            String content = pack.content().value().toPlainString() + " " + unit;
            return pack.innerCount() > 1 ? kind + " " + pack.innerCount() + " × " + content : kind + " " + content;
        }

        private List<AttributeView> attributes(Offer offer, CategoryRef category) {
            List<AttributeView> views = new ArrayList<>();
            for (StoredAttribute stored : offer.getAttributes()) {
                AttributeDef def = category == null ? null : category.attributeDef(stored.key());
                views.add(new AttributeView(stored.key(), def == null ? stored.key() : def.name().in(language),
                        stored.value(), display(def, stored.value())));
            }
            return views;
        }

        private String display(AttributeDef def, String value) {
            if (def == null || value == null) {
                return value;
            }
            return switch (def.type()) {
                case NUMBER -> number(def, value);
                case ENUM -> {
                    CategoryRef.Option option = def.option(value);
                    yield option == null ? value : option.label().in(language);
                }
                case BOOLEAN -> "true".equalsIgnoreCase(value) ? localized("ATTRIBUTE.yes")
                        : "false".equalsIgnoreCase(value) ? localized("ATTRIBUTE.no") : value;
                case TEXT -> value;
            };
        }

        private String number(AttributeDef def, String value) {
            String shown;
            try {
                shown = new BigDecimal(value).stripTrailingZeros().toPlainString().replace('.', ',');
            } catch (NumberFormatException notANumber) {
                return value;
            }
            return def.unit() == null || def.unit().isBlank() ? shown : shown + " " + def.unit();
        }

        /**
         * The price of one unit, computed by the server: per litre or kilogram (not per millilitre or gram) or per
         * the unit of a price that is already per unit. {@code null} when the price is unknown or does not convert.
         */
        private UnitPriceView unitPrice(Offer offer, PackSpec pack) {
            Price price = offer.price();
            if (price == null) {
                return null;
            }
            MeasureUnit target = price.per().unit().orElse(pack.content().unit().base());
            try {
                return price.perUnit(target, pack, RoundingMode.HALF_UP).map(Price::amount)
                        .filter(Money::isPositive).map(amount -> new UnitPriceView(amount, target)).orElse(null);
            } catch (IllegalArgumentException differentUnits) {
                return null;
            }
        }

        private String localized(String key) {
            return messages.text(key, new Object[0], language).text();
        }
    }
}
