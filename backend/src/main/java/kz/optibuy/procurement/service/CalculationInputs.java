package kz.optibuy.procurement.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CatalogOfferLookup;
import kz.optibuy.catalog.CatalogProductLookup;
import kz.optibuy.catalog.ProductRef;
import kz.optibuy.catalog.SolverOfferData;
import kz.optibuy.delivery.DeliveryTermsDirectory;
import kz.optibuy.delivery.DeliveryTermsInfo;
import kz.optibuy.delivery.MinimumOrderInfo;
import kz.optibuy.delivery.ZoneTermsInfo;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.optimization.SolverInput;
import kz.optibuy.optimization.SolverInput.Constraints;
import kz.optibuy.optimization.SolverInput.DeliveryRule;
import kz.optibuy.optimization.SolverInput.MinimumOrderRule;
import kz.optibuy.optimization.SolverInput.NeedItem;
import kz.optibuy.optimization.SolverInput.OfferInput;
import kz.optibuy.optimization.SolverInput.SupplierInput;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.Cart.SupplierMode;
import kz.optibuy.procurement.persistence.CartItem;
import kz.optibuy.procurement.persistence.CartItem.Kind;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * Assembles what the solver knows from the database (M-08): the need, the offers a café may see, and what the suppliers
 * of those offers said about delivery. The solver itself reads nothing ({@code A-3}); this is the one place that decides
 * what goes into it.
 * <ul>
 *   <li>Only offers of the product itself are used: {@code allowAnalogs} of an item is ignored for now (analogs are
 *       deferred, see {@code D-27}), so nothing is bought as a substitute.</li>
 *   <li>The suppliers are the owners of the visible offers, so another café's private offer and an unpublished
 *       supplier never reach the solver.</li>
 *   <li>What a supplier did not say stays unknown: no terms, a zone that is not filled in, a rule that cannot be read.
 *       Unknown is never free and never "no minimum".</li>
 *   <li>{@code MY_SUPPLIERS_ONLY}: "my suppliers" belong to {@code relationships}, which is deferred (D-27), so the
 *       allowed set is empty and the solver gets no suppliers. TEMPORARY: with {@code relationships} the suppliers of the
 *       café's list are given.</li>
 * </ul>
 */
@Component
class CalculationInputs {

    /** The input and what is needed afterwards to turn the answer into a snapshot. */
    record Prepared(SolverInput input, Map<UUID, SolverOfferData> offers, Map<UUID, MinimumOrderRule> minimumRules,
            Map<UUID, SupplierCard> suppliers, Map<UUID, String> itemNames) {
    }

    private final CatalogOfferLookup offerLookup;
    private final CatalogProductLookup products;
    private final SupplierDirectory supplierDirectory;
    private final DeliveryTermsDirectory deliveryTerms;

    CalculationInputs(CatalogOfferLookup offerLookup, CatalogProductLookup products, SupplierDirectory supplierDirectory,
            DeliveryTermsDirectory deliveryTerms) {
        this.offerLookup = offerLookup;
        this.products = products;
        this.supplierDirectory = supplierDirectory;
        this.deliveryTerms = deliveryTerms;
    }

    /** @param branch the branch of the need, which has a zone: the caller has checked that nothing is missing */
    @Transactional(readOnly = true)
    Prepared prepare(Cart cart, BranchRef branch, LocalDate today, Locale language) {
        List<CartItem> cartItems = cart.getItems();
        Set<UUID> productIds = cartItems.stream().map(CartItem::getProductId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        List<SolverOfferData> visible = offerLookup.visibleOffersFor(cart.getOrganizationId(), productIds, branch.id(), language);

        Map<UUID, SolverOfferData> offersById = new HashMap<>();
        Map<UUID, List<SolverOfferData>> bySupplier = new LinkedHashMap<>();
        for (SolverOfferData offer : visible) {
            offersById.put(offer.offerId(), offer);
            bySupplier.computeIfAbsent(offer.supplierId(), id -> new ArrayList<>()).add(offer);
        }
        Map<UUID, SupplierCard> cards = supplierDirectory.findAll(bySupplier.keySet());
        Map<UUID, DeliveryTermsInfo> terms = deliveryTerms.termsOf(bySupplier.keySet());

        boolean noSuppliersAllowed = cart.getSupplierMode() == SupplierMode.MY_SUPPLIERS_ONLY;
        List<SupplierInput> suppliers = new ArrayList<>();
        Map<UUID, MinimumOrderRule> minimumRules = new HashMap<>();
        for (Map.Entry<UUID, List<SolverOfferData>> entry : bySupplier.entrySet()) {
            UUID supplierId = entry.getKey();
            DeliveryTermsInfo supplierTerms = terms.get(supplierId);
            ZoneTermsInfo zone = supplierTerms == null ? null : supplierTerms.zones().stream()
                    .filter(candidate -> candidate.zoneId().equals(branch.deliveryZoneId())).findFirst().orElse(null);
            MinimumOrderRule minimum = minimumRule(supplierTerms == null ? null : supplierTerms.minimumOrder());
            minimumRules.put(supplierId, minimum);
            if (noSuppliersAllowed) {
                continue;
            }
            List<OfferInput> offers = entry.getValue().stream().map(CalculationInputs::offerInput).toList();
            suppliers.add(new SupplierInput(supplierId, entry.getValue().getFirst().zoneCoverage(),
                    zone == null ? null : zone.leadTimeDays(), deliveryRule(zone), minimum, offers));
        }

        Map<UUID, ProductRef> productById = productIds.isEmpty() ? Map.of() : products.findAll(productIds);
        List<NeedItem> items = new ArrayList<>();
        Map<UUID, String> names = new HashMap<>();
        for (CartItem item : cartItems) {
            boolean catalog = item.getKind() == Kind.CATALOG && item.getProductId() != null;
            items.add(new NeedItem(item.getId(), catalog ? item.getProductId() : null, item.quantity(),
                    item.isAllowOverbuy(), item.maxOverbuy(), item.getRequiredBrands()));
            ProductRef product = item.getProductId() == null ? null : productById.get(item.getProductId());
            names.put(item.getId(), product == null ? item.getName() : product.name().in(language));
        }

        Constraints constraints = new Constraints(
                cart.getSupplierMode() == SupplierMode.SELECTED_ONLY ? Constraints.MODE_SELECTED_ONLY : Constraints.MODE_ANY,
                Set.copyOf(cart.getSelectedSupplierIds()), Set.copyOf(cart.getExcludedSupplierIds()), cart.getMaxSuppliers());
        SolverInput input = new SolverInput(today, cart.getDesiredDeliveryDate(), items, suppliers, constraints);
        return new Prepared(input, offersById, minimumRules, cards, names);
    }

    private static OfferInput offerInput(SolverOfferData offer) {
        return new OfferInput(offer.offerId(), offer.productId(), offer.brand(), offer.pack(), offer.price(), offer.availability());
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
