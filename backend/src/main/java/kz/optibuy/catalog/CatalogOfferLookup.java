package kz.optibuy.catalog;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.persistence.OfferQueries;
import kz.optibuy.catalog.service.CatalogOffers;
import kz.optibuy.catalog.service.CatalogOffers.OfferView;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;

/**
 * The offers of the catalog for the cart of {@code procurement} (D-33). It does not check the access of a user:
 * the caller has called {@code OrganizationAccess#require} first.
 * <p>
 * It uses the very code that builds what a café reads in the catalog, so there is one rule of what is visible: a
 * published offer of a published supplier, public or from the private price list of this café. Another café's private
 * offer and an unpublished supplier's offer are never returned. D-35: the cafe's black list is NOT applied here, so a cart
 * line keeps its offer; the caller takes the blocked suppliers from {@code relationships.SupplierMarksLookup#blocked} and
 * decides what a blocked supplier means in its calculation. Only offers of the product itself are given
 * (analogs are deferred), and only those with an exact match or no match status.
 */
@Service
public class CatalogOfferLookup {

    private final CatalogOffers offers;
    private final CafeBranches cafes;
    private final OfferQueries queries;

    CatalogOfferLookup(CatalogOffers offers, CafeBranches cafes, OfferQueries queries) {
        this.queries = queries;
        this.offers = offers;
        this.cafes = cafes;
    }

    /**
     * The visible offers bound to these products with an exact match (the alternatives of a cart: the product itself only).
     *
     * @param branchId a branch of this café; its zone gives {@code zoneCoverage}
     * @throws kz.optibuy.shared.api.ApiException 404 for a branch that is not the café's
     */
    @Transactional(readOnly = true)
    public List<CartOffer> visibleOffersFor(UUID cafeOrganizationId, Set<UUID> productIds, UUID branchId, Locale language) {
        if (productIds.isEmpty()) {
            return List.of();
        }
        BranchRef branch = cafes.requireBranch(cafeOrganizationId, branchId);
        return offers.visibleFor(cafeOrganizationId, productIds, branch, language).stream().map(CatalogOfferLookup::data).toList();
    }

    /** D-33: the visible offers among these ids. An offer this café may not see is not in the answer (the caller says 404). */
    @Transactional(readOnly = true)
    public List<CartOffer> visibleOffersByIds(UUID cafeOrganizationId, Set<UUID> offerIds, UUID branchId, Locale language) {
        if (offerIds.isEmpty()) {
            return List.of();
        }
        BranchRef branch = cafes.requireBranch(cafeOrganizationId, branchId);
        return offers.visibleByIds(cafeOrganizationId, offerIds, branch, language).stream().map(CatalogOfferLookup::data).toList();
    }

    /**
     * What is left to show of offers that are no longer visible (a cart keeps the line, marked unavailable): the title and the
     * supplier. Only ids the caller already holds in a cart of this café; nothing about prices or terms.
     */
    @Transactional(readOnly = true)
    public Map<UUID, OfferStub> stubsOf(Set<UUID> offerIds) {
        Map<UUID, OfferStub> stubs = new HashMap<>();
        queries.stubs(offerIds).forEach(stub -> stubs.put(stub.id(),
                new OfferStub(stub.id(), stub.supplierId(), stub.productId(), stub.title(), stub.brand())));
        return stubs;
    }

    /** What one sale unit holds in the base unit of its measure; null when the pack is unknown or does not convert. */
    private static Quantity contentPerUnit(OfferView view) {
        try {
            Quantity content = view.saleUnit().kind() == SaleUnit.Kind.WEIGHT
                    ? new Quantity(BigDecimal.ONE, view.saleUnit().unit()) : view.pack().total();
            return content.to(content.unit().base());
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    private static CartOffer data(OfferView view) {
        return new CartOffer(view.id(), view.supplier().id(), view.productId(), view.title(), view.brand(), view.imageUrl(),
                view.saleUnit(), view.saleUnitKey(), view.saleUnitPrice(), view.availability(), view.priceStatus(),
                view.zoneCoverage() == null ? Tri.UNKNOWN : view.zoneCoverage(), contentPerUnit(view));
    }
}
