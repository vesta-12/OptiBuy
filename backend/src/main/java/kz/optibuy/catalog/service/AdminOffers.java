package kz.optibuy.catalog.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.persistence.criteria.Predicate;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.persistence.Offer;
import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.persistence.OfferRepository;
import kz.optibuy.catalog.persistence.ProductModeration;
import kz.optibuy.catalog.persistence.ProductModeration.Row;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.money.Money;
import kz.optibuy.staff.StaffAccess;
import kz.optibuy.staff.StaffJournal;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * The public offers in the admin panel (D-42, {@code docs/api/12-platform-admin.md}, "Предложения"): the list, one offer, the
 * change of the title, the price, the availability and the product, archiving and publishing. A café's private price list is never
 * here: it is "not found" and never listed. Every method starts with {@link StaffAccess#requireOperator}; every change writes the
 * journal in the same transaction. The dates move as they do when the supplier edits the same thing ({@link Offer}).
 */
@Service
public class AdminOffers {

    static final int MAX_QUERY = 200;
    private static final Set<String> STATUSES = Set.of("DRAFT", "PUBLISHED", "ARCHIVED");
    private static final Set<String> PROBLEMS = Set.of("PRICE_UNKNOWN", "AVAILABILITY_UNKNOWN", "UNMATCHED");
    private static final Map<String, String> SORTABLE = Map.of("title", "title", "updatedAt", "updatedAt");

    /** {@code AdminOffer}. */
    public record AdminOffer(UUID id, UUID supplierId, String supplierName, UUID productId, String productName, String title,
            String brand, String sku, PackSpec pack, Price price, String availability, String status, boolean isDemo,
            Instant updatedAt, long version) {
    }

    public record OfferQuery(String text, UUID supplierId, UUID productId, String status, String problem) {
    }

    /** {@code price} is the new amount (in the currency of the contract); {@code productId}: an empty Optional unbinds the offer. */
    public record OfferChanges(String title, Money price, Availability availability, Optional<UUID> productId) {
    }

    private final StaffAccess staff;
    private final StaffJournal journal;
    private final OfferRepository offers;
    private final ProductModeration products;
    private final SupplierDirectory suppliers;
    private final Clock clock;

    AdminOffers(StaffAccess staff, StaffJournal journal, OfferRepository offers, ProductModeration products,
            SupplierDirectory suppliers, ObjectProvider<Clock> clock) {
        this.staff = staff;
        this.journal = journal;
        this.offers = offers;
        this.products = products;
        this.suppliers = suppliers;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    @Transactional(readOnly = true)
    public Page<AdminOffer> list(UUID userId, OfferQuery query, Pageable pageable) {
        staff.requireOperator(userId);
        if (query.status() != null && !STATUSES.contains(query.status())) {
            throw new FieldValidationException("status", "VALIDATION.invalid");
        }
        if (query.problem() != null && !PROBLEMS.contains(query.problem())) {
            throw new FieldValidationException("problem", "VALIDATION.invalid");
        }
        String text = query.text() == null || query.text().isBlank() ? null : query.text().strip().toLowerCase(Locale.ROOT);
        if (text != null && text.length() > MAX_QUERY) {
            throw new FieldValidationException("q", "VALIDATION.tooLong");
        }
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "updatedAt"));
        Specification<Offer> filter = (root, q, builder) -> {
            List<Predicate> all = new ArrayList<>();
            // a café's private price list is not here, whatever the filters say
            all.add(builder.equal(root.get("visibility"), Offer.VISIBILITY_PUBLIC));
            if (text != null) {
                String pattern = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                all.add(builder.or(builder.like(builder.lower(root.get("title")), pattern, '\\'),
                        builder.like(builder.lower(builder.coalesce(root.<String>get("sku"), "")), pattern, '\\'),
                        builder.like(builder.lower(builder.coalesce(root.<String>get("brand"), "")), pattern, '\\')));
            }
            if (query.supplierId() != null) {
                all.add(builder.equal(root.get("supplierId"), query.supplierId()));
            }
            if (query.productId() != null) {
                all.add(builder.equal(root.get("productId"), query.productId()));
            }
            if (query.status() != null) {
                all.add(builder.equal(root.get("status"), query.status()));
            }
            if (query.problem() != null) {
                switch (query.problem()) {
                    case "PRICE_UNKNOWN" -> all.add(builder.isNull(root.get("priceAmount")));
                    case "AVAILABILITY_UNKNOWN" -> all.add(builder.equal(root.get("availability"), Availability.UNKNOWN));
                    default -> all.add(builder.isNull(root.get("productId")));
                }
            }
            return builder.and(all.toArray(Predicate[]::new));
        };
        Page<Offer> found = offers.findAll(filter, page);
        List<AdminOffer> views = views(found.getContent());
        return new org.springframework.data.domain.PageImpl<>(views, page, found.getTotalElements());
    }

    /** @throws ApiException 404 for a user who is not staff, an offer that does not exist and a private offer of a café */
    @Transactional(readOnly = true)
    public AdminOffer get(UUID userId, UUID offerId) {
        staff.requireOperator(userId);
        return views(List.of(find(offerId))).getFirst();
    }

    /**
     * @throws ApiException 404; 409 {@code CONCURRENT_MODIFICATION}, {@code ARCHIVED_REFERENCE} (the product is archived)
     * @throws FieldValidationException 400
     */
    @Transactional
    public AdminOffer update(UUID userId, UUID offerId, OfferChanges changes, Long version) {
        staff.requireOperator(userId);
        if (version == null) {
            throw new FieldValidationException("version", "VALIDATION.required");
        }
        Offer offer = find(offerId);
        VersionCheck.require(version, offer.getVersion());
        Instant now = clock.instant();
        List<String> fields = new ArrayList<>();

        if (changes.title() != null) {
            String title = changes.title().strip();
            if (title.isEmpty()) {
                throw new FieldValidationException("title", "VALIDATION.required");
            }
            if (title.length() > SupplierProducts.MAX_NAME) {
                throw new FieldValidationException("title", "VALIDATION.tooLong");
            }
            if (!title.equals(offer.getTitle())) {
                offer.describe(title, offer.getSku(), offer.getBrand(), offer.getCategoryId(), offer.getAttributes(), now);
                fields.add("title");
            }
        }
        if (changes.price() != null) {
            if (changes.price().amount().signum() < 0) {
                throw new FieldValidationException("price.amount", "VALIDATION.invalid");
            }
            BigDecimal old = offer.price() == null ? null : offer.price().amount().amount();
            offer.changePrice(Price.known(changes.price(), offer.getPricePer()), now);
            if (old == null || old.compareTo(changes.price().amount()) != 0) {
                fields.add("price");
            }
        }
        if (changes.availability() != null && changes.availability() != offer.getAvailability()) {
            offer.changeAvailability(changes.availability(), now);
            fields.add("availability");
        }
        if (changes.productId() != null) {
            UUID productId = changes.productId().orElse(null);
            if (!java.util.Objects.equals(productId, offer.getProductId())) {
                bind(offer, productId, now);
                fields.add("productId");
            }
        }
        offers.saveAndFlush(offer);
        journal.record(userId, "OFFER_UPDATED", "OFFER", offer.getId(), offer.getTitle(), Map.of("fields", fields));
        return views(List.of(offer)).getFirst();
    }

    /** An archived offer answers as it is. */
    @Transactional
    public AdminOffer archive(UUID userId, UUID offerId) {
        staff.requireOperator(userId);
        Offer offer = find(offerId);
        if (!Offer.STATUS_ARCHIVED.equals(offer.getStatus())) {
            offer.archive(clock.instant());
            offers.saveAndFlush(offer);
            journal.record(userId, "OFFER_ARCHIVED", "OFFER", offer.getId(), offer.getTitle(), Map.of("from", "PUBLISHED_OR_DRAFT"));
        }
        return views(List.of(offer)).getFirst();
    }

    /** A published offer answers as it is; an unknown price does not block ("цена по запросу"). */
    @Transactional
    public AdminOffer publish(UUID userId, UUID offerId) {
        staff.requireOperator(userId);
        Offer offer = find(offerId);
        if (!Offer.STATUS_PUBLISHED.equals(offer.getStatus())) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("from", offer.getStatus());
            offer.publish(clock.instant());
            offers.saveAndFlush(offer);
            journal.record(userId, "OFFER_PUBLISHED", "OFFER", offer.getId(), offer.getTitle(), details);
        }
        return views(List.of(offer)).getFirst();
    }

    /** The offer follows the product, with its brand (D-34); no product means no brand of the product. */
    private void bind(Offer offer, UUID productId, Instant now) {
        if (productId == null) {
            offer.matchTo(null, now);
            return;
        }
        Row product = products.find(productId).orElseThrow(() -> ApiException.notFound("Product not found")
                .withMessage("NOT_FOUND.product"));
        if (product.archived()) {
            throw AdminProducts.archivedReference("PRODUCT");
        }
        offer.matchTo(productId, now);
        offer.describe(offer.getTitle(), offer.getSku(), product.brand(), offer.getCategoryId(), offer.getAttributes(), now);
    }

    private Offer find(UUID offerId) {
        return offers.findById(offerId).filter(offer -> Offer.VISIBILITY_PUBLIC.equals(offerVisibility(offer)))
                .orElseThrow(() -> ApiException.notFound("Offer not found").withMessage("NOT_FOUND.offer"));
    }

    private static String offerVisibility(Offer offer) {
        return offer.isPrivate() ? "PRIVATE" : Offer.VISIBILITY_PUBLIC;
    }

    private List<AdminOffer> views(List<Offer> rows) {
        Map<UUID, SupplierCard> cards = suppliers.findAll(rows.stream().map(Offer::getSupplierId).collect(Collectors.toSet()));
        Map<UUID, String> names = products.names(rows.stream().map(Offer::getProductId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet()));
        List<AdminOffer> views = new ArrayList<>();
        for (Offer offer : rows) {
            SupplierCard card = cards.get(offer.getSupplierId());
            Price price = offer.price() != null ? offer.price() : Price.unknown(offer.getPricePer());
            views.add(new AdminOffer(offer.getId(), offer.getSupplierId(), card == null ? "" : card.name(), offer.getProductId(),
                    offer.getProductId() == null ? null : names.get(offer.getProductId()), offer.getTitle(), offer.getBrand(),
                    offer.getSku(), offer.pack(), price, offer.getAvailability().name(), offer.getStatus(), offer.isDemo(),
                    offer.getUpdatedAt(), offer.getVersion()));
        }
        return views;
    }
}
