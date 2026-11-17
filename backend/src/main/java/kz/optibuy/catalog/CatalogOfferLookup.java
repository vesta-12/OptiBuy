package kz.optibuy.catalog;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.service.CatalogOffers;
import kz.optibuy.catalog.service.CatalogOffers.OfferView;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.shared.measure.Tri;

/**
 * The offers of the catalog for the calculation of {@code procurement} (M-08). It does not check the access of a user:
 * the caller has called {@code OrganizationAccess#require} first.
 * <p>
 * It uses the very code that builds what a café reads in the catalog, so there is one rule of what is visible: a
 * published offer of a published supplier, public or from the private price list of this café. Another café's private
 * offer and an unpublished supplier's offer are never returned. Only offers of the product itself are given
 * (analogs are deferred), and only those with an exact match or no match status.
 */
@Service
public class CatalogOfferLookup {

    private final CatalogOffers offers;
    private final CafeBranches cafes;

    CatalogOfferLookup(CatalogOffers offers, CafeBranches cafes) {
        this.offers = offers;
        this.cafes = cafes;
    }

    /**
     * @param branchId a branch of this café; its zone gives {@code zoneCoverage}
     * @param language the language of the texts inside the snapshot
     * @throws kz.optibuy.shared.api.ApiException 404 for a branch that is not the café's
     */
    @Transactional(readOnly = true)
    public List<SolverOfferData> visibleOffersFor(UUID cafeOrganizationId, Set<UUID> productIds, UUID branchId, Locale language) {
        if (productIds.isEmpty()) {
            return List.of();
        }
        BranchRef branch = cafes.requireBranch(cafeOrganizationId, branchId);
        return offers.visibleFor(cafeOrganizationId, productIds, branch, language).stream().map(CatalogOfferLookup::data).toList();
    }

    private static SolverOfferData data(OfferView view) {
        return new SolverOfferData(view.id(), view.supplier().id(), view.productId(), view.brand(), view.pack(), view.price(),
                view.availability(), view.match() == null ? null : view.match().status(),
                view.zoneCoverage() == null ? Tri.UNKNOWN : view.zoneCoverage(), view);
    }
}
