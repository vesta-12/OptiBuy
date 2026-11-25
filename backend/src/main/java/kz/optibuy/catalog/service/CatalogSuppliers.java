package kz.optibuy.catalog.service;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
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

import kz.optibuy.catalog.SupplierProfileViewed;
import kz.optibuy.catalog.persistence.OfferQueries;
import kz.optibuy.catalog.persistence.OfferQueries.Scope;
import kz.optibuy.delivery.DeliveryCoverage;
import kz.optibuy.delivery.DeliveryTermsDirectory;
import kz.optibuy.delivery.DeliveryTermsInfo;
import kz.optibuy.delivery.MinimumOrderInfo;
import kz.optibuy.delivery.ZoneTermsInfo;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.reference.DeliveryZoneDirectory;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * The suppliers of a café's catalog (F-CAT-05, F-CAT-06; C-08, C-09). Only suppliers whose profile is published
 * (D-07) exist for a café: any other is "not found", like a missing one.
 * <p>
 * Unknown stays unknown: a supplier that never filled in its delivery terms has no zones, an unknown minimum order and
 * the coverage {@code UNKNOWN}, never "free" and never "not served".
 */
@Service
public class CatalogSuppliers {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final Map<String, String> SORTABLE = Map.of("name", "name", "updatedAt", "updatedAt");

    /** {@code SupplierSummary} of {@code docs/api/03-catalog.md}. {@code logoUrl} is always {@code null}: files are deferred. */
    public record SupplierSummary(SupplierRef supplier, List<CategoryName> categories, String logoUrl, int offersCount,
            Tri zoneCoverage, Instant updatedAt, boolean isDemo, boolean mine) {
    }

    public record CategoryName(UUID id, String name) {
    }

    /**
     * {@code SupplierProfileView}. {@code dataFacts} is always {@code null}: the facts about the data instead of a
     * rating wait for the decision {@code K-1}. {@code logoUrl} is {@code null}: files are deferred.
     */
    public record SupplierProfileView(SupplierRef supplier, String legalName, String bin, String description,
            List<CategoryName> categories, String logoUrl, List<SupplierContact> contacts,
            SupplierAddressView address, DeliveryTermsView deliveryTerms, Object dataFacts, DataSource source, Instant updatedAt, boolean isDemo) {
    }

    /**
     * {@code DeliveryTermsView}. {@code source} is the source of the terms; for a supplier that has none it is the source
     * of the profile, the only provenance there is. {@code minimumOrder} and the cost rule of a zone are unions of the
     * contract: maps with exactly the fields of their kind.
     */
    public record DeliveryTermsView(List<ZoneTerms> zones, Map<String, Object> minimumOrder, PickupView pickup, String notes,
            Instant updatedAt, DataSource source, ForBranch forBranch) {
    }

    /** D-38: pickup at the address of the supplier; {@code note} in the language of the request. */
    public record PickupView(boolean available, String note) {
    }

    public record ZoneTerms(UUID zoneId, String zoneName, Map<String, Object> cost, Integer leadTimeDays,
            List<String> deliveryDays, String cutoffTime) {
    }

    /** What the supplier says about the branch of the café: {@code terms} is {@code null} when it does not serve the zone. */
    public record ForBranch(Tri coverage, ZoneTerms terms) {
    }

    /**
     * {@code onlyMySuppliers} (D-35): only the suppliers on the café's "my suppliers" list. The suppliers the café blocked are
     * not in the list at all.
     */
    public record SupplierQuery(String text, UUID categoryId, UUID branchId, boolean onlyMySuppliers, boolean verifiedOnly) {
    }

    private final CatalogDoor door;
    private final SupplierDirectory suppliers;
    private final DeliveryCoverage coverage;
    private final DeliveryTermsDirectory terms;
    private final DeliveryZoneDirectory zones;
    private final CategoryDirectory categories;
    private final OfferQueries offers;
    private final SupplierScope scope;
    private final ApplicationEventPublisher events;

    CatalogSuppliers(CatalogDoor door, SupplierDirectory suppliers, DeliveryCoverage coverage,
            DeliveryTermsDirectory terms, DeliveryZoneDirectory zones, CategoryDirectory categories, OfferQueries offers,
            SupplierScope scope, ApplicationEventPublisher events) {
        this.events = events;
        this.door = door;
        this.suppliers = suppliers;
        this.coverage = coverage;
        this.terms = terms;
        this.zones = zones;
        this.categories = categories;
        this.offers = offers;
        this.scope = scope;
    }

    /**
     * The published suppliers, by {@code name} (default) or {@code updatedAt} (never-updated last). The pilot has few
     * suppliers, so the list is filtered and paged in memory.
     *
     * @throws ApiException 404 for an organization that is not the user's or not a café, and for a branch that is not
     *         the café's; 400 {@code INVALID_SORT}
     */
    @Transactional(readOnly = true)
    public Page<SupplierSummary> list(UUID organizationId, UUID userId, SupplierQuery query, Pageable pageable,
            Locale language) {
        BranchRef branch = door.enter(organizationId, userId, query.branchId());
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by("name"));
        String text = CatalogOffers.normalized(query.text());
        Set<UUID> blocked = scope.blocked(organizationId);
        Set<UUID> mine = scope.mine(organizationId);
        List<SupplierCard> matching = suppliers.published().stream()
                .filter(card -> !blocked.contains(card.id()))
                .filter(card -> !query.onlyMySuppliers() || mine.contains(card.id()))
                .filter(card -> text == null || normalizedName(card).contains(text))
                .filter(card -> query.categoryId() == null || card.categoryIds().contains(query.categoryId()))
                .filter(card -> !query.verifiedOnly() || "VERIFIED".equals(card.verificationStatus()))
                .sorted(order(page.getSort())).toList();
        int from = (int) Math.min(page.getOffset(), matching.size());
        List<SupplierCard> shown = matching.subList(from, Math.min(from + page.getPageSize(), matching.size()));

        Set<UUID> ids = new HashSet<>();
        shown.forEach(card -> ids.add(card.id()));
        Map<UUID, Integer> counts = offers.countBySupplier(new Scope(organizationId, scope.visible(organizationId, false)), ids);
        Map<UUID, Tri> zoneCoverage = branch == null ? null : coverage.coverage(ids, branch.deliveryZoneId());
        Map<UUID, CategoryRef> categoryById = categoriesOf(shown);
        List<SupplierSummary> items = new ArrayList<>();
        for (SupplierCard card : shown) {
            items.add(new SupplierSummary(SupplierRef.of(card, mine.contains(card.id())), categoryNames(card, categoryById, language), null,
                    counts.getOrDefault(card.id(), 0),
                    zoneCoverage == null ? null : zoneCoverage.getOrDefault(card.id(), Tri.UNKNOWN), card.updatedAt(),
                    card.isDemo(), mine.contains(card.id())));
        }
        return new PageImpl<>(items, page, matching.size());
    }

    /** @throws ApiException 404 for a supplier that is missing or whose profile is not published */
    @Transactional(readOnly = true)
    public SupplierProfileView get(UUID organizationId, UUID userId, UUID supplierId, UUID branchId, Locale language) {
        BranchRef branch = door.enter(organizationId, userId, branchId);
        SupplierCard card = published(supplierId);
        Map<UUID, CategoryRef> categoryById = categoriesOf(List.of(card));
        announceViewed(supplierId, organizationId);
        return new SupplierProfileView(SupplierRef.of(card, scope.mine(organizationId).contains(supplierId)), card.legalName(), card.bin(),
                card.description() == null ? null : card.description().in(language),
                categoryNames(card, categoryById, language), null, card.contacts(), SupplierAddressView.of(card.address(), language),
                deliveryTerms(card, branch, language),
                null, card.source(), card.updatedAt(), card.isDemo());
    }

    /** D-40: a cafe opened the profile. A failure of a listener never fails the read. */
    private void announceViewed(UUID supplierId, UUID cafeOrganizationId) {
        try {
            events.publishEvent(new SupplierProfileViewed(supplierId, cafeOrganizationId));
        } catch (RuntimeException ignored) {
            // statistics are never worth a failed read
        }
    }

    /**
     * The documents of a published supplier. Documents are not built in the MVP week (D-27), so there are none: an empty
     * list, which the contract reads as "no documents loaded", never as "checked and clean". TEMPORARY.
     *
     * @throws ApiException 404 for a supplier that is missing or whose profile is not published
     */
    @Transactional(readOnly = true)
    public List<Object> documents(UUID organizationId, UUID userId, UUID supplierId) {
        door.enter(organizationId, userId, null);
        published(supplierId);
        return List.of();
    }

    private SupplierCard published(UUID supplierId) {
        return suppliers.find(supplierId).filter(SupplierCard::published)
                .orElseThrow(() -> ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier"));
    }

    // ------------------------------------------------------------------------------------------ delivery terms

    private DeliveryTermsView deliveryTerms(SupplierCard card, BranchRef branch, Locale language) {
        DeliveryTermsInfo info = terms.termsOf(card.id()).orElse(null);
        List<ZoneTerms> zoneTerms = info == null ? List.of()
                : info.zones().stream().map(zone -> zoneTerms(zone, language)).toList();
        ForBranch forBranch = branch == null ? null : forBranch(card.id(), branch, zoneTerms);
        if (info == null) {
            return new DeliveryTermsView(zoneTerms, minimumOrder(null), new PickupView(false, null), null, null, card.source(), forBranch);
        }
        String notes = info.notes() == null ? null : info.notes().in(language);
        PickupView pickup = new PickupView(info.pickup().available(), info.pickup().note() == null ? null : info.pickup().note().in(language));
        return new DeliveryTermsView(zoneTerms, minimumOrder(info.minimumOrder()), pickup, notes, info.updatedAt(), info.source(),
                forBranch);
    }

    private ForBranch forBranch(UUID supplierId, BranchRef branch, List<ZoneTerms> zoneTerms) {
        Tri served = coverage.coverage(Set.of(supplierId), branch.deliveryZoneId()).getOrDefault(supplierId, Tri.UNKNOWN);
        ZoneTerms forZone = branch.deliveryZoneId() == null ? null : zoneTerms.stream()
                .filter(zone -> zone.zoneId().equals(branch.deliveryZoneId())).findFirst().orElse(null);
        return new ForBranch(served, forZone);
    }

    private ZoneTerms zoneTerms(ZoneTermsInfo zone, Locale language) {
        String name = zones.find(zone.zoneId()).map(ref -> ref.name(language)).orElse(zone.zoneId().toString());
        return new ZoneTerms(zone.zoneId(), name, costRule(zone), zone.leadTimeDays(), zone.deliveryDays(),
                zone.cutoffTime() == null ? null : zone.cutoffTime().format(TIME));
    }

    private static Map<String, Object> costRule(ZoneTermsInfo zone) {
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("kind", zone.costKind());
        switch (zone.costKind()) {
            case "FIXED" -> rule.put("cost", zone.cost());
            case "FREE_FROM" -> {
                rule.put("threshold", zone.threshold());
                rule.put("otherwise", zone.otherwise());
            }
            default -> {
            }
        }
        return rule;
    }

    /** A supplier without terms has said nothing about its minimum: {@code UNKNOWN}, not "no minimum". */
    private static Map<String, Object> minimumOrder(MinimumOrderInfo minimum) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (minimum == null) {
            result.put("kind", "UNKNOWN");
            return result;
        }
        result.put("kind", minimum.kind());
        if (minimum.kind().equals("AMOUNT")) {
            result.put("amount", minimum.amount());
            result.put("includesDelivery", minimum.includesDelivery());
        }
        return result;
    }

    // ------------------------------------------------------------------------------------------ helpers

    private Map<UUID, CategoryRef> categoriesOf(List<SupplierCard> cards) {
        Set<UUID> ids = new HashSet<>();
        cards.forEach(card -> ids.addAll(card.categoryIds()));
        return categories.findAll(ids);
    }

    private static List<CategoryName> categoryNames(SupplierCard card, Map<UUID, CategoryRef> byId, Locale language) {
        return card.categoryIds().stream().filter(byId::containsKey)
                .map(id -> new CategoryName(id, byId.get(id).name(language))).toList();
    }

    private static String normalizedName(SupplierCard card) {
        return card.name().toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ");
    }

    private static Comparator<SupplierCard> order(Sort sort) {
        Comparator<SupplierCard> byId = Comparator.comparing(SupplierCard::id);
        for (Sort.Order requested : sort) {
            if (requested.getProperty().equals("name")) {
                Comparator<SupplierCard> byName = Comparator.comparing(card -> card.name().toLowerCase(Locale.ROOT));
                return (requested.isDescending() ? byName.reversed() : byName).thenComparing(byId);
            }
            if (requested.getProperty().equals("updatedAt")) {
                return (first, second) -> {
                    if (first.updatedAt() == null || second.updatedAt() == null) {
                        return first.updatedAt() == second.updatedAt() ? byId.compare(first, second)
                                : first.updatedAt() == null ? 1 : -1;
                    }
                    int result = first.updatedAt().compareTo(second.updatedAt());
                    return result != 0 ? (requested.isDescending() ? -result : result) : byId.compare(first, second);
                };
            }
        }
        return byId;
    }
}
