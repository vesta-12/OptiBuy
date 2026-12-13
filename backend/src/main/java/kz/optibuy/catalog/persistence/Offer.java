package kz.optibuy.catalog.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.fasterxml.jackson.annotation.JsonCreator;

import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/**
 * An offer of a supplier: one pack with a price. An unknown price is {@code null} (amount and currency), never zero.
 * <p>
 * The supplier cabinet (M-03) writes it; the café side reads it. The rules of the dates live here, in one place:
 * a price or a pack that changes moves {@code priceUpdatedAt}, an availability that changes moves
 * {@code availabilityUpdatedAt}; a title, a brand or a characteristic moves neither (S-03). A date is kept only for
 * something that is known: an unknown price and an unknown availability have no date.
 */
@Entity
@Table(name = "offer")
public class Offer {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_ARCHIVED = "ARCHIVED";
    public static final String VISIBILITY_PUBLIC = "PUBLIC";

    /** {@code CONFIRMED}: the supplier says it is in stock; {@code ABSENT}: it is not; {@code UNKNOWN}: no answer. */
    public enum Availability {
        CONFIRMED, UNKNOWN, ABSENT;

        /** By code only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
        @JsonCreator
        private static Availability fromJson(String code) {
            return valueOf(code);
        }
    }

    @Id
    private UUID id;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "product_id")
    private UUID productId;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(length = 100)
    private String sku;

    @Column(length = 200)
    private String brand;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<StoredAttribute> attributes;

    @Column(name = "match_status", length = 32)
    private String matchStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "match_differences", nullable = false)
    private List<Map<String, String>> matchDifferences;

    @Column(name = "match_review", nullable = false, length = 32)
    private String matchReview;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false, length = 32)
    private String visibility;

    @Column(name = "private_for_organization_id")
    private UUID privateForOrganizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "pack_kind", nullable = false, length = 32)
    private PackKind packKind;

    @Column(name = "pack_inner_count", nullable = false)
    private int packInnerCount;

    @Column(name = "pack_content_value", nullable = false, precision = 18, scale = 6)
    private BigDecimal packContentValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "pack_content_unit", nullable = false, length = 32)
    private MeasureUnit packContentUnit;

    @Column(name = "pack_label", length = 100)
    private String packLabel;

    @Column(name = "price_amount", precision = 19, scale = 4)
    private BigDecimal priceAmount;

    @Column(name = "price_currency", length = 3)
    private String priceCurrency;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_per", nullable = false, length = 32)
    private PriceBasis pricePer;

    @Column(name = "sold_by_weight", nullable = false)
    private boolean soldByWeight;

    @Column(name = "weight_step", precision = 12, scale = 3)
    private BigDecimal weightStep;

    @Column(name = "weight_min", precision = 12, scale = 3)
    private BigDecimal weightMin;

    @Column(name = "price_status", nullable = false, length = 32)
    private String priceStatus;

    @Column(name = "price_updated_at")
    private Instant priceUpdatedAt;

    @Column(name = "price_valid_until")
    private LocalDate priceValidUntil;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Availability availability;

    @Column(name = "availability_updated_at")
    private Instant availabilityUpdatedAt;

    @Column(name = "source_kind", nullable = false, length = 32)
    private String sourceKind;

    @Column(name = "source_label", length = 300)
    private String sourceLabel;

    @Column(name = "source_url", length = 2000)
    private String sourceUrl;

    @Column(name = "price_import_id")
    private UUID priceImportId;

    @Column(name = "is_demo", nullable = false)
    private boolean demo;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** {@code null} until the first save: that is how Spring Data tells a new offer from an old one. */
    @Version
    private Long version;

    protected Offer() {
    }

    /**
     * A new public offer of the supplier, in {@code DRAFT}. The source is the supplier itself.
     * {@code priceUpdatedAt} and {@code availabilityUpdatedAt} are set here for what is known.
     */
    public static Offer draft(UUID supplierId, String title, PackSpec pack, Price price, Availability availability,
            Instant now) {
        Offer offer = new Offer();
        offer.id = UUID.randomUUID();
        offer.supplierId = supplierId;
        offer.title = title;
        offer.attributes = List.of();
        offer.matchDifferences = List.of();
        offer.matchReview = "AUTO";
        offer.status = STATUS_DRAFT;
        offer.visibility = VISIBILITY_PUBLIC;
        offer.sourceKind = "SUPPLIER";
        offer.createdAt = now;
        offer.updatedAt = now;
        offer.applyPack(pack);
        offer.applyPrice(price);
        offer.priceUpdatedAt = offer.hasKnownPrice() ? now : null;
        offer.availability = availability;
        offer.availabilityUpdatedAt = availability == Availability.UNKNOWN ? null : now;
        return offer;
    }

    // ------------------------------------------------------------------------------------------------- reading

    public UUID getId() {
        return id;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getTitle() {
        return title;
    }

    public String getSku() {
        return sku;
    }

    public String getBrand() {
        return brand;
    }

    public List<StoredAttribute> getAttributes() {
        return attributes == null ? List.of() : attributes;
    }

    /** {@code null} when the offer is not matched to a product. */
    public String getMatchStatus() {
        return matchStatus;
    }

    public List<Map<String, String>> getMatchDifferences() {
        return matchDifferences == null ? List.of() : matchDifferences;
    }

    public String getMatchReview() {
        return matchReview;
    }

    public String getStatus() {
        return status;
    }

    public PriceBasis getPricePer() {
        return pricePer;
    }

    /** As stored: {@code NEEDS_UPDATE} may also be the case when the term has passed, see {@link #priceStatusOn}. */
    public String getPriceStatus() {
        return priceStatus;
    }

    public Instant getPriceUpdatedAt() {
        return priceUpdatedAt;
    }

    public LocalDate getPriceValidUntil() {
        return priceValidUntil;
    }

    public Availability getAvailability() {
        return availability;
    }

    public Instant getAvailabilityUpdatedAt() {
        return availabilityUpdatedAt;
    }

    public String getSourceKind() {
        return sourceKind;
    }

    public String getSourceLabel() {
        return sourceLabel;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public boolean isDemo() {
        return demo;
    }

    public boolean isSoldByWeight() {
        return soldByWeight;
    }

    public BigDecimal getWeightStep() {
        return weightStep;
    }

    public BigDecimal getWeightMin() {
        return weightMin;
    }

    /** D-33: sold by weight (the price is per KG or L; the caller has checked it) or by whole packs (step and minimum cleared). */
    public void sellBy(boolean byWeight, BigDecimal step, BigDecimal min, Instant now) {
        BigDecimal newStep = byWeight ? step : null;
        BigDecimal newMin = byWeight ? min : null;
        if (soldByWeight == byWeight && java.util.Objects.equals(weightStep, newStep) && java.util.Objects.equals(weightMin, newMin)) {
            return;
        }
        soldByWeight = byWeight;
        weightStep = newStep;
        weightMin = newMin;
        stampPrice(now);
    }

    public UUID getPriceImportId() {
        return priceImportId;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    /** Visible in this café's own private price list: the only kind of private offer a café may see. */
    public boolean isPrivate() {
        return "PRIVATE".equals(visibility);
    }

    public PackSpec pack() {
        return new PackSpec(packKind, packInnerCount, new Quantity(packContentValue, packContentUnit), packLabel);
    }

    public boolean hasKnownPrice() {
        return priceAmount != null;
    }

    /**
     * The price as the supplier gave it; {@code null} when it is unknown. A stored amount that {@link Money} cannot
     * hold without rounding (finer than a tiyn) is treated as unknown too: it is never rounded into a wrong price.
     */
    public Price price() {
        if (priceAmount == null) {
            return null;
        }
        try {
            return Price.known(Money.of(priceAmount, priceCurrency), pricePer);
        } catch (InvalidValueException notRepresentable) {
            return null;
        }
    }

    /**
     * The price status for a day: {@code NEEDS_UPDATE} when it was marked so or the term of the price has passed
     * (D-09), and only for a known price; an unknown price is {@code UNKNOWN}.
     */
    public String priceStatusOn(LocalDate today) {
        if (!hasKnownPrice()) {
            return "UNKNOWN";
        }
        if ("NEEDS_UPDATE".equals(priceStatus) || priceValidUntil != null && priceValidUntil.isBefore(today)) {
            return "NEEDS_UPDATE";
        }
        return priceStatus;
    }

    // ------------------------------------------------------------------------------------------------- changing

    /** Words that describe the offer: they never move a date. */
    public void describe(String title, String sku, String brand, UUID categoryId, List<StoredAttribute> attributes,
            Instant now) {
        if (title.equals(this.title) && Objects.equals(sku, this.sku) && Objects.equals(brand, this.brand)
                && Objects.equals(categoryId, this.categoryId) && attributes.equals(getAttributes())) {
            return;
        }
        this.title = title;
        this.sku = sku;
        this.brand = brand;
        this.categoryId = categoryId;
        this.attributes = List.copyOf(attributes);
        touch(now);
    }

    /**
     * The product the supplier says this offer is. With a product the system sets the match to {@code EXACT} and the
     * review to {@code AUTO}: TEMPORARY for the pilot, until the review of matches by the data team exists (a
     * proposal of a supplier is not yet a confirmed match). Without a product there is no match at all.
     */
    public void matchTo(UUID productId, Instant now) {
        this.productId = productId;
        this.matchStatus = productId == null ? null : "EXACT";
        this.matchDifferences = List.of();
        this.matchReview = "AUTO";
        touch(now);
    }

    /**
     * A proposal of a price list that nobody has confirmed (M-04, {@code MATCH_UNCERTAIN}): the product is set, the match
     * is {@code NEEDS_CONFIRMATION} and waits for a review. In a calculation it is not taken as an exact match.
     */
    public void matchUncertain(UUID productId, Instant now) {
        this.productId = productId;
        this.matchStatus = "NEEDS_CONFIRMATION";
        this.matchDifferences = List.of();
        this.matchReview = "PENDING_REVIEW";
        touch(now);
    }

    /**
     * The offer comes from a price list that an operator published (M-04): the import and the source are set. The source
     * kind {@code DEMO} belongs to demo suppliers only; the caller passes what the supplier's profile says.
     */
    public void importedFrom(UUID priceImportId, DataSource source, boolean demo, Instant now) {
        this.priceImportId = priceImportId;
        this.sourceKind = source.kind().name();
        this.sourceLabel = source.label();
        this.sourceUrl = source.url();
        this.demo = demo;
        touch(now);
    }

    /** A different pack is a different thing to pay for, so it moves the date of the price. */
    public void changePack(PackSpec pack, Instant now) {
        if (samePack(pack)) {
            if (!Objects.equals(packLabel, pack.label())) {
                packLabel = pack.label();
                touch(now);
            }
            return;
        }
        applyPack(pack);
        stampPrice(now);
    }

    /** A different price (or a different basis of it) moves the date of the price. */
    public void changePrice(Price price, Instant now) {
        if (samePrice(price)) {
            return;
        }
        applyPrice(price);
        stampPrice(now);
    }

    /** The term of the price. It does not move the date; a term that has not passed lifts a stale mark. */
    public void changePriceValidUntil(LocalDate validUntil, LocalDate today, Instant now) {
        if (Objects.equals(priceValidUntil, validUntil)) {
            return;
        }
        priceValidUntil = validUntil;
        if (hasKnownPrice() && "NEEDS_UPDATE".equals(priceStatus) && (validUntil == null || !validUntil.isBefore(today))) {
            priceStatus = "CONFIRMED_BY_SUPPLIER";
        }
        touch(now);
    }

    /** A different availability moves its date; {@code UNKNOWN} has none. */
    public void changeAvailability(Availability availability, Instant now) {
        if (this.availability == availability) {
            return;
        }
        this.availability = availability;
        availabilityUpdatedAt = availability == Availability.UNKNOWN ? null : now;
        touch(now);
    }

    /**
     * "The data are up to date today" (S-03): the dates move, the values stay. Only what is known has a date.
     * The mark {@code NEEDS_UPDATE} is lifted; whether the term has passed is for the supplier to say with a new term.
     */
    public void confirmActuality(Instant now) {
        if (hasKnownPrice()) {
            priceUpdatedAt = now;
            priceStatus = "CONFIRMED_BY_SUPPLIER";
        }
        if (availability != Availability.UNKNOWN) {
            availabilityUpdatedAt = now;
        }
        touch(now);
    }

    public void publish(Instant now) {
        status = STATUS_PUBLISHED;
        touch(now);
    }

    public void archive(Instant now) {
        status = STATUS_ARCHIVED;
        touch(now);
    }

    private void touch(Instant now) {
        updatedAt = now;
    }

    private void stampPrice(Instant now) {
        priceUpdatedAt = hasKnownPrice() ? now : null;
        touch(now);
    }

    private void applyPack(PackSpec pack) {
        packKind = pack.kind();
        packInnerCount = pack.innerCount();
        packContentValue = pack.content().value();
        packContentUnit = pack.content().unit();
        packLabel = pack.label();
    }

    private void applyPrice(Price price) {
        if (price.isKnown()) {
            priceAmount = price.amount().amount();
            priceCurrency = price.amount().currency();
            priceStatus = "CONFIRMED_BY_SUPPLIER";
        } else {
            priceAmount = null;
            priceCurrency = null;
            priceStatus = "UNKNOWN";
        }
        pricePer = price.per();
    }

    private boolean samePack(PackSpec pack) {
        return packKind == pack.kind() && packInnerCount == pack.innerCount() && packContentUnit == pack.content().unit()
                && packContentValue.compareTo(pack.content().value()) == 0;
    }

    private boolean samePrice(Price price) {
        if (pricePer != price.per() || hasKnownPrice() != price.isKnown()) {
            return false;
        }
        return !price.isKnown() || priceAmount.compareTo(price.amount().amount()) == 0;
    }
}
