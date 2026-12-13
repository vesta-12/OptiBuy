package kz.optibuy.procurement.service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CartOffer;
import kz.optibuy.catalog.CatalogOfferLookup;
import kz.optibuy.catalog.OfferStub;
import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.catalog.SimilarProductLookup;
import kz.optibuy.catalog.SimilarProductLookup.SimilarProduct;
import kz.optibuy.delivery.DeliveryTermsDirectory;
import kz.optibuy.delivery.DeliveryTermsInfo;
import kz.optibuy.delivery.MinimumOrderInfo;
import kz.optibuy.delivery.ZoneTermsInfo;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.optimization.DeliveryRule;
import kz.optibuy.optimization.MinimumOrderRule;
import kz.optibuy.optimization.Optimizer;
import kz.optibuy.optimization.OptimizerInput;
import kz.optibuy.optimization.OptimizerInput.Candidate;
import kz.optibuy.optimization.OptimizerInput.SupplierRules;
import kz.optibuy.optimization.OptimizerResult;
import kz.optibuy.procurement.persistence.CartStore.LineRow;
import kz.optibuy.relationships.SupplierMarksLookup;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * Reads the current state of the lines of a cart: which offers a café may still see, what the suppliers said about delivery to
 * the zone of the branch, and the plans of the optimizer (D-35). It is the one place that decides what goes into the
 * optimizer. The cart is not a snapshot: everything here is as of now. Unknown stays unknown: a supplier that said nothing has
 * unknown delivery and an unknown minimum order, never free and never "no minimum".
 */
@Component
class CartCalculator {

    /** At most this many similar products are looked at for each line. */
    static final int SIMILAR_LIMIT = 5;
    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    /** {@code offer} is null when the café may not see the offer any more; {@code stub} then says what it was. */
    record LineData(LineRow row, CartOffer offer, OfferStub stub, boolean problem) {

        UUID supplierId() {
            return offer != null ? offer.supplierId() : stub.supplierId();
        }

        /** The need of the line in the base unit of the product: the quantity times what a sale unit holds. */
        Quantity need() {
            if (offer == null || offer.contentPerUnit() == null) {
                return null;
            }
            try {
                return new Quantity(offer.contentPerUnit().value().multiply(row.quantity()), offer.contentPerUnit().unit());
            } catch (RuntimeException outOfLimits) {
                return null;
            }
        }
    }

    /** {@code result} has the plans of D-35 (without those dearer than the cart, D-44) when the snapshot was made with options, else only the plan as in the cart. */
    record Snapshot(List<LineData> lines, OptimizerResult result, Map<UUID, CartOffer> offers, Map<UUID, SupplierCard> suppliers,
            Map<UUID, SupplierRules> rules, String fingerprint, List<UUID> blockedOfferIds, Set<UUID> pickupAvailable,
            Set<UUID> pickupApplied) {

        OptimizerResult.Plan asIs() {
            return result.asIs();
        }
    }

    private final CatalogOfferLookup offerLookup;
    private final SimilarProductLookup similarProducts;
    private final SupplierMarksLookup marks;
    private final SupplierDirectory supplierDirectory;
    private final DeliveryTermsDirectory deliveryTerms;
    private final Clock clock;

    CartCalculator(CatalogOfferLookup offerLookup, SimilarProductLookup similarProducts, SupplierMarksLookup marks,
            SupplierDirectory supplierDirectory, DeliveryTermsDirectory deliveryTerms, ObjectProvider<Clock> clock) {
        this.offerLookup = offerLookup;
        this.similarProducts = similarProducts;
        this.marks = marks;
        this.supplierDirectory = supplierDirectory;
        this.deliveryTerms = deliveryTerms;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /** Only the plan as in the cart: what the cart screen needs. {@code pickupFlags}: the suppliers the café chose pickup for (D-38). */
    @Transactional(readOnly = true)
    Snapshot snapshot(UUID organizationId, BranchRef branch, List<LineRow> rows, Set<UUID> pickupFlags, Locale language) {
        return snapshot(organizationId, branch, rows, pickupFlags, language, null);
    }

    /**
     * @param options null: only the plan as in the cart; else all four plans calculated with these conditions
     * @param pickupFlags the suppliers the café marked "pickup" in the cart (D-38); a flag counts only while the supplier still
     *        allows pickup and still has a line in the cart
     */
    @Transactional(readOnly = true)
    Snapshot snapshot(UUID organizationId, BranchRef branch, List<LineRow> rows, Set<UUID> pickupFlags, Locale language,
            OptimizerInput.Options options) {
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
        for (LineRow row : rows) {
            CartOffer offer = visible.get(row.offerId());
            boolean problem = offer == null || "ABSENT".equals(offer.availability());
            lines.add(new LineData(row, offer, stubs.get(row.offerId()), problem));
            if (problem) {
                blocked.add(row.offerId());
            }
        }

        Map<UUID, CartOffer> offers = new HashMap<>(visible);
        // candidates of every valid line: other offers of its product and of similar products (D-35)
        Map<UUID, Set<UUID>> similarOf = new LinkedHashMap<>();
        Set<UUID> productIds = new HashSet<>();
        if (options != null) {
            for (LineData line : lines) {
                if (line.problem() || line.offer().productId() == null) {
                    continue;
                }
                UUID productId = line.offer().productId();
                productIds.add(productId);
                Set<UUID> similar = similarOf.computeIfAbsent(productId, id -> new TreeSet<>());
                for (SimilarProduct product : similarProducts.similarProducts(organizationId, productId, SIMILAR_LIMIT, false)) {
                    similar.add(product.productId());
                    productIds.add(product.productId());
                }
            }
        }
        Map<UUID, List<CartOffer>> byProduct = new HashMap<>();
        for (CartOffer offer : offerLookup.visibleOffersFor(organizationId, productIds, branch.id(), language)) {
            offers.putIfAbsent(offer.offerId(), offer);
            byProduct.computeIfAbsent(offer.productId(), id -> new ArrayList<>()).add(offer);
        }

        Set<UUID> supplierIds = new HashSet<>();
        lines.stream().filter(line -> line.offer() != null || line.stub() != null).forEach(line -> supplierIds.add(line.supplierId()));
        offers.values().forEach(offer -> supplierIds.add(offer.supplierId()));
        Map<UUID, SupplierCard> cards = supplierDirectory.findAll(supplierIds);
        Map<UUID, DeliveryTermsInfo> terms = deliveryTerms.termsOf(supplierIds);
        Set<UUID> pickupAvailable = new HashSet<>();
        terms.forEach((id, info) -> {
            if (info.pickup().available()) {
                pickupAvailable.add(id);
            }
        });
        Set<UUID> inCart = new HashSet<>();
        lines.stream().filter(line -> line.offer() != null || line.stub() != null).forEach(line -> inCart.add(line.supplierId()));
        Set<UUID> pickupApplied = new TreeSet<>();
        pickupFlags.stream().filter(pickupAvailable::contains).filter(inCart::contains).forEach(pickupApplied::add);
        Map<UUID, Tri> coverage = new HashMap<>();
        offers.values().forEach(offer -> coverage.put(offer.supplierId(), offer.zoneCoverage()));
        Map<UUID, SupplierRules> rules = new HashMap<>();
        for (UUID supplierId : supplierIds) {
            DeliveryTermsInfo supplierTerms = terms.get(supplierId);
            ZoneTermsInfo zone = supplierTerms == null ? null : supplierTerms.zones().stream()
                    .filter(candidate -> candidate.zoneId().equals(branch.deliveryZoneId())).findFirst().orElse(null);
            MinimumOrderRule minimum = minimumRule(supplierTerms == null ? null : supplierTerms.minimumOrder());
            if (pickupApplied.contains(supplierId)) {
                // D-38: pickup is a known zero by the café's choice; the zone and the date do not apply to it
                rules.put(supplierId, new SupplierRules(new DeliveryRule.Pickup(), minimum, Tri.YES, null));
                continue;
            }
            rules.put(supplierId, new SupplierRules(deliveryRule(zone), minimum,
                    coverage.getOrDefault(supplierId, Tri.UNKNOWN), zone == null ? null : zone.leadTimeDays()));
        }

        Set<UUID> mine = marks.mine(organizationId);
        Set<UUID> blockedSuppliers = marks.blocked(organizationId);
        OptimizerInput.Options used = options == null ? OptimizerInput.Options.NONE : options;
        List<OptimizerInput.Line> planLines = new ArrayList<>();
        List<Candidate> candidates = new ArrayList<>();
        for (LineData line : lines) {
            if (line.problem()) {
                continue;
            }
            CartOffer own = line.offer();
            planLines.add(new OptimizerInput.Line(own.offerId(), own.productId(), own.supplierId(), line.row().locked(),
                    line.row().quantity(), line.need()));
            candidates.add(candidate(own.offerId(), own, false));
            if (options == null || own.productId() == null) {
                continue;
            }
            Set<UUID> seen = new HashSet<>(Set.of(own.offerId()));
            for (CartOffer other : byProduct.getOrDefault(own.productId(), List.of())) {
                if (seen.add(other.offerId())) {
                    candidates.add(candidate(own.offerId(), other, false));
                }
            }
            for (UUID similar : similarOf.getOrDefault(own.productId(), Set.of())) {
                for (CartOffer other : byProduct.getOrDefault(similar, List.of())) {
                    if (seen.add(other.offerId())) {
                        candidates.add(candidate(own.offerId(), other, true));
                    }
                }
            }
        }
        OptimizerInput input = new OptimizerInput(planLines, candidates, rules, mine, blockedSuppliers, used,
                LocalDate.now(clock.withZone(ALMATY)));
        OptimizerResult result = options == null ? Optimizer.asIs(input) : Optimizer.optimize(input);
        return new Snapshot(List.copyOf(lines), result, offers, cards, rules,
                fingerprint(lines, result, rules, used, mine, blockedSuppliers, pickupApplied), List.copyOf(blocked),
                Set.copyOf(pickupAvailable), Set.copyOf(pickupApplied));
    }

    private static Candidate candidate(UUID lineOfferId, CartOffer offer, boolean alternative) {
        SaleUnit unit = offer.saleUnit();
        boolean byWeight = unit.kind() == SaleUnit.Kind.WEIGHT;
        BigDecimal step = byWeight ? unit.step() : null;
        BigDecimal min = byWeight ? unit.min() : null;
        return new Candidate(lineOfferId, offer.offerId(), offer.supplierId(), offer.productId(), alternative, offer.saleUnitKey(),
                byWeight, step, min, offer.contentPerUnit(), offer.saleUnitPrice(), offer.availability());
    }

    /**
     * A stable hash of what the plans are made of: the lines (offer, quantity, price, availability, lock), the conditions, the
     * suppliers the café marked, the suppliers it picks up from (D-38), and the plans with the delivery and minimum order of the suppliers in them. What the user saw in
     * the preview must be what is ordered.
     */
    private static String fingerprint(List<LineData> lines, OptimizerResult result, Map<UUID, SupplierRules> rules,
            OptimizerInput.Options options, Set<UUID> mine, Set<UUID> blocked, Set<UUID> pickup) {
        StringBuilder text = new StringBuilder();
        lines.stream().filter(line -> !line.problem()).sorted(Comparator.comparing(line -> line.offer().offerId()))
                .forEach(line -> text.append(line.offer().offerId()).append('|')
                        .append(line.row().quantity().stripTrailingZeros().toPlainString()).append('|')
                        .append(line.offer().saleUnitPrice() == null ? "?" : line.offer().saleUnitPrice().toString()).append('|')
                        .append(line.offer().availability()).append('|').append(line.row().locked()).append('\n'));
        text.append("pickup=").append(new TreeSet<>(pickup)).append('\n');
        text.append(options).append('\n').append(new TreeSet<>(mine)).append('\n').append(new TreeSet<>(blocked)).append('\n');
        result.plans().forEach(plan -> text.append(plan).append('\n'));
        Map<UUID, SupplierRules> used = new TreeMap<>();
        for (OptimizerResult.Plan plan : result.plans()) {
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
