package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CartOffer;
import kz.optibuy.catalog.CatalogOfferLookup;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.procurement.persistence.CartStore;
import kz.optibuy.procurement.persistence.CartStore.CartRow;
import kz.optibuy.procurement.persistence.PurchaseStore;
import kz.optibuy.procurement.persistence.PurchaseStore.PurchaseRow;
import kz.optibuy.procurement.persistence.PurchaseStore.SubOrderRow;
import kz.optibuy.shared.api.ApiException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Repeat" a purchase (D-33; F-HIS-03; C-04, T-03): the lines of the purchase go into the active cart of the branch: the same
 * offer and the same quantity, the price is the <b>current</b> one. A line that is already in the cart gets the quantity of
 * the purchase. No old price, confirmation or date is carried over. A line whose offer is gone, hidden, ABSENT or no longer
 * sold in that quantity is skipped, and so is a line of a purchase from before D-33 (it has no offer): both are told in
 * {@code skipped}.
 */
@Service
public class PurchaseRepeats {

    public record Skipped(String name, String reason) {
    }

    public record RepeatResult(CartView cart, int added, List<Skipped> skipped) {
    }

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final CartStore cartStore;
    private final PurchaseStore store;
    private final CatalogOfferLookup offers;
    private final Carts carts;
    private final JsonMapper json;
    private final Clock clock;

    PurchaseRepeats(OrganizationAccess access, CafeBranches cafes, CartStore cartStore, PurchaseStore store,
            CatalogOfferLookup offers, Carts carts, JsonMapper json, ObjectProvider<Clock> clock) {
        this.access = access;
        this.cafes = cafes;
        this.cartStore = cartStore;
        this.store = store;
        this.offers = offers;
        this.carts = carts;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * @param branchId another branch of the café, or {@code null} for the branch of the purchase
     * @throws ApiException 404 for a purchase or a branch that is not the café's; 409 {@code BRANCH_ARCHIVED}
     */
    @Transactional
    public RepeatResult repeat(UUID organizationId, UUID userId, UUID purchaseId, UUID branchId, Locale language) {
        access.require(organizationId, userId, PURCHASES_EDIT);
        cafes.requireCafe(organizationId);
        PurchaseRow purchase = store.findPurchase(organizationId, purchaseId)
                .orElseThrow(() -> ApiException.notFound("Purchase not found").withMessage("NOT_FOUND.purchase"));
        BranchRef branch = cafes.requireBranch(organizationId, branchId != null ? branchId : purchase.branchId());
        Carts.requireActive(branch);

        List<JsonNode> lines = new ArrayList<>();
        for (SubOrderRow sub : store.subOrdersOf(List.of(purchase.id()))) {
            json.readTree(sub.lines()).forEach(lines::add);
        }
        Set<UUID> offerIds = new HashSet<>();
        lines.stream().filter(line -> line.hasNonNull("offerId")).forEach(line -> offerIds.add(UUID.fromString(line.get("offerId").asString())));
        Map<UUID, CartOffer> visible = new java.util.HashMap<>();
        offers.visibleOffersByIds(organizationId, offerIds, branch.id(), language).forEach(offer -> visible.put(offer.offerId(), offer));

        List<Skipped> skipped = new ArrayList<>();
        int added = 0;
        Optional<CartRow> cart = Optional.empty();
        for (JsonNode line : lines) {
            String name = line.path("name").asString("");
            if (!line.hasNonNull("offerId")) {
                skipped.add(new Skipped(name, "LEGACY_LINE"));
                continue;
            }
            CartOffer offer = visible.get(UUID.fromString(line.get("offerId").asString()));
            BigDecimal quantity = new BigDecimal(line.path("quantity").asString("0"));
            if (offer == null || "ABSENT".equals(offer.availability()) || !QuantityRules.fits(offer.saleUnit(), quantity)) {
                skipped.add(new Skipped(name, "UNAVAILABLE"));
                continue;
            }
            if (cart.isEmpty()) {
                cart = Optional.of(cartStore.activeOrCreate(organizationId, branch.id(), userId, clock.instant()));
            }
            cartStore.putLine(cart.get().id(), offer.offerId(), QuantityRules.check(offer.saleUnit(), quantity), null, clock.instant());
            added++;
        }
        CartView view = carts.build(organizationId, branch, cartStore.findActive(organizationId, branch.id()), language);
        return new RepeatResult(view, added, List.copyOf(skipped));
    }
}
