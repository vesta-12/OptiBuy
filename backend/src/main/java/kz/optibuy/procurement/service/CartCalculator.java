package kz.optibuy.procurement.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CartOffer;
import kz.optibuy.catalog.CatalogOfferLookup;
import kz.optibuy.catalog.OfferStub;
import kz.optibuy.delivery.DeliveryTermsDirectory;
import kz.optibuy.delivery.DeliveryTermsInfo;
import kz.optibuy.delivery.MinimumOrderInfo;
import kz.optibuy.delivery.ZoneTermsInfo;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.optimization.DeliveryPlanner;
import kz.optibuy.optimization.DeliveryRule;
import kz.optibuy.optimization.MinimumOrderRule;
import kz.optibuy.optimization.PlannerInput;
import kz.optibuy.optimization.PlannerInput.Candidate;
import kz.optibuy.optimization.PlannerInput.SupplierRules;
import kz.optibuy.optimization.PlannerResult;
import kz.optibuy.procurement.persistence.CartStore.LineRow;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * Reads the current state of the lines of a cart (D-33): which offers a café may still see, what the suppliers said about
 * delivery to the zone of the branch, and the plans of the planner. It is the one place that decides what goes into the
 * planner. The cart is not a snapshot: everything here is as of now. Unknown stays unknown: a supplier that said nothing
 * has unknown delivery and an unknown minimum order, never free and never "no minimum".
 */
@Component
class CartCalculator {

    /** {@code offer} is null when the café may not see the offer any more; {@code stub} then says what it was. */
    record LineData(LineRow row, CartOffer offer, OfferStub stub, boolean problem) {

        UUID supplierId() {
            return offer != null ? offer.supplierId() : stub.supplierId();
        }
    }

    record Snapshot(List<LineData> lines, PlannerResult plans, Map<UUID, CartOffer> offers, Map<UUID, SupplierCard> suppliers,
            Map<UUID, SupplierRules> rules, String fingerprint, List<UUID> blockedOfferIds) {
    }

    private final CatalogOfferLookup offerLookup;
    private final SupplierDirectory supplierDirectory;
    private final DeliveryTermsDirectory deliveryTerms;

    CartCalculator(CatalogOfferLookup offerLookup, SupplierDirectory supplierDirectory, DeliveryTermsDirectory deliveryTerms) {
        this.offerLookup = offerLookup;
        this.supplierDirectory = supplierDirectory;
        this.deliveryTerms = deliveryTerms;
    }

    @Transactional(readOnly = true)
    Snapshot snapshot(UUID organizationId, BranchRef branch, List<LineRow> rows, Locale language) {
        Set<UUID> offerIds = new HashSet<>();
        rows.forEach(row -> offerIds.add(row.offerId()));
        Map<UUID, CartOffer> visible = new HashMap<>();
        offerLookup.visibleOffersByIds(organizationId, offerIds, branch.id(), language)
                .forEach(offer -> visible.put(offer.offerId(), offer));
        Set<UUID> hidden = new HashSet<>(offerIds);
        hidden.removeAll(visible.keySet());
        Map<UUID, OfferStub> stubs = offerLookup.stubsOf(hidden);

        List<LineData> lines = new ArrayList<>();
        List<UUID> blocked = new ArrayList<>();
        Set<UUID> productIds = new HashSet<>();
        for (LineRow row : rows) {
            CartOffer offer = visible.get(row.offerId());
            boolean problem = offer == null || "ABSENT".equals(offer.availability());
            lines.add(new LineData(row, offer, stubs.get(row.offerId()), problem));
            if (problem) {
                blocked.add(row.offerId());
            } else if (offer.productId() != null) {
                productIds.add(offer.productId());
            }
        }

        Map<UUID, CartOffer> offers = new HashMap<>(visible);
        List<CartOffer> alternatives = offerLookup.visibleOffersFor(organizationId, productIds, branch.id(), language);
        alternatives.forEach(offer -> offers.putIfAbsent(offer.offerId(), offer));

        Set<UUID> supplierIds = new HashSet<>();
        lines.stream().filter(line -> line.offer() != null || line.stub() != null).forEach(line -> supplierIds.add(line.supplierId()));
        alternatives.forEach(offer -> supplierIds.add(offer.supplierId()));
        Map<UUID, SupplierCard> cards = supplierDirectory.findAll(supplierIds);
        Map<UUID, DeliveryTermsInfo> terms = deliveryTerms.termsOf(supplierIds);
        Map<UUID, Tri> coverage = new HashMap<>();
        offers.values().forEach(offer -> coverage.put(offer.supplierId(), offer.zoneCoverage()));
        Map<UUID, SupplierRules> rules = new HashMap<>();
        for (UUID supplierId : supplierIds) {
            DeliveryTermsInfo supplierTerms = terms.get(supplierId);
            ZoneTermsInfo zone = supplierTerms == null ? null : supplierTerms.zones().stream()
                    .filter(candidate -> candidate.zoneId().equals(branch.deliveryZoneId())).findFirst().orElse(null);
            rules.put(supplierId, new SupplierRules(deliveryRule(zone), minimumRule(supplierTerms == null ? null : supplierTerms.minimumOrder()),
                    coverage.getOrDefault(supplierId, Tri.UNKNOWN)));
        }

        List<PlannerInput.Line> planLines = new ArrayList<>();
        for (LineData line : lines) {
            if (!line.problem()) {
                CartOffer offer = line.offer();
                planLines.add(new PlannerInput.Line(line.row().id(), offer.offerId(), offer.supplierId(), offer.productId(),
                        offer.saleUnitKey(), line.row().quantity(), offer.saleUnitPrice()));
            }
        }
        List<Candidate> candidates = alternatives.stream().map(offer -> new Candidate(offer.offerId(), offer.supplierId(),
                offer.productId(), offer.saleUnitKey(), offer.saleUnitPrice(), offer.availability(), offer.zoneCoverage())).toList();
        PlannerResult plans = DeliveryPlanner.plan(new PlannerInput(planLines, rules, candidates));
        return new Snapshot(List.copyOf(lines), plans, offers, cards, rules, fingerprint(lines, plans, rules), List.copyOf(blocked));
    }

    /**
     * A stable hash of what the plans are made of: the lines (offer, quantity, price, availability) and the plans with
     * their delivery and minimum order of the suppliers in them. What the user saw in the preview must be what is ordered.
     */
    private static String fingerprint(List<LineData> lines, PlannerResult plans, Map<UUID, SupplierRules> rules) {
        StringBuilder text = new StringBuilder();
        lines.stream().filter(line -> !line.problem()).sorted(Comparator.comparing(line -> line.offer().offerId()))
                .forEach(line -> text.append(line.offer().offerId()).append('|').append(line.row().quantity().stripTrailingZeros().toPlainString())
                        .append('|').append(line.offer().saleUnitPrice() == null ? "?" : line.offer().saleUnitPrice().toString())
                        .append('|').append(line.offer().availability()).append('\n'));
        text.append(plans.asIs()).append('\n').append(plans.fewerDeliveries()).append('\n');
        Map<UUID, SupplierRules> used = new TreeMap<>();
        for (PlannerResult.Plan plan : java.util.stream.Stream.of(plans.asIs(), plans.fewerDeliveries()).filter(java.util.Objects::nonNull).toList()) {
            plan.parts().forEach(part -> used.put(part.supplierId(), rules.getOrDefault(part.supplierId(), SupplierRules.unknown())));
        }
        used.forEach((id, rule) -> text.append(id).append('=').append(rule).append('\n'));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** What the supplier said for this zone; no zone, or a rule that cannot be read, is unknown. */
    private static DeliveryRule deliveryRule(ZoneTermsInfo zone) {
        if (zone == null || zone.costKind() == null) {
            return new DeliveryRule.Unknown();
        }
        return switch (zone.costKind()) {
            case "FIXED" -> zone.cost() == null ? new DeliveryRule.Unknown() : new DeliveryRule.Fixed(zone.cost());
            case "FREE" -> new DeliveryRule.Free();
            case "FREE_FROM" -> zone.threshold() == null ? new DeliveryRule.Unknown()
                    : new DeliveryRule.FreeFrom(zone.threshold(), zone.otherwise());
            case "BY_AGREEMENT" -> new DeliveryRule.ByAgreement();
            default -> new DeliveryRule.Unknown();
        };
    }

    private static MinimumOrderRule minimumRule(MinimumOrderInfo info) {
        if (info == null || info.kind() == null) {
            return new MinimumOrderRule.Unknown();
        }
        return switch (info.kind()) {
            case "NONE" -> new MinimumOrderRule.None();
            case "AMOUNT" -> info.amount() == null ? new MinimumOrderRule.Unknown()
                    : new MinimumOrderRule.Amount(info.amount(), info.includesDelivery() == null ? Tri.UNKNOWN : info.includesDelivery());
            default -> new MinimumOrderRule.Unknown();
        };
    }
}
