package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;
import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CartOffer;
import kz.optibuy.catalog.CatalogOfferLookup;
import kz.optibuy.delivery.DeliveryTermsDirectory;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.procurement.CartLineAdded;
import kz.optibuy.procurement.persistence.CartStore;
import kz.optibuy.procurement.persistence.CartStore.CartRow;
import kz.optibuy.procurement.persistence.CartStore.LineRow;
import kz.optibuy.procurement.service.CartCalculator.Snapshot;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;

/**
 * The cart of a branch (D-33; F-CRT-01..03; C-01, C-03): lines are offers of suppliers with a quantity of sale units. One
 * active cart per branch; the last write wins. Every method starts with the access check and the branch of the café
 * (a branch of another café, or out of the scope of the member, is "not found"); an offer is put into the cart only if this
 * café may see it, exactly by the rule of the catalog.
 * <p>
 * <b>Branch scope (G-4).</b> Every role has {@code branchScope.all = true} in the MVP week, so every branch of the café is in
 * scope. A role limited to branches ({@code B1-09}) would get {@code 404} for a branch out of its scope here.
 */
@Service
public class Carts {

    public static final String BRANCH_ARCHIVED = "BRANCH_ARCHIVED";
    public static final String OFFER_UNAVAILABLE = "OFFER_UNAVAILABLE";
    public static final String PICKUP_NOT_AVAILABLE = "PICKUP_NOT_AVAILABLE";

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final CartStore store;
    private final CartCalculator calculator;
    private final CartViewBuilder views;
    private final CatalogOfferLookup offers;
    private final DeliveryTermsDirectory deliveryTerms;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    Carts(OrganizationAccess access, CafeBranches cafes, CartStore store, CartCalculator calculator, CartViewBuilder views,
            CatalogOfferLookup offers, DeliveryTermsDirectory deliveryTerms, ObjectProvider<Clock> clock,
            ApplicationEventPublisher events) {
        this.events = events;
        this.access = access;
        this.cafes = cafes;
        this.store = store;
        this.calculator = calculator;
        this.views = views;
        this.offers = offers;
        this.deliveryTerms = deliveryTerms;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /** The cart of the branch with current prices; empty ({@code id} null) when nothing was put into it. */
    @Transactional(readOnly = true)
    public CartView get(UUID organizationId, UUID userId, UUID branchId, Locale language) {
        BranchRef branch = enter(organizationId, userId, branchId, PURCHASES_READ);
        return build(organizationId, branch, store.findActive(organizationId, branchId), language);
    }

    /**
     * Adds the offer or sets its quantity; {@code 0} removes the line.
     *
     * @throws ApiException 404 for a branch or an offer this café cannot see; 409 {@code BRANCH_ARCHIVED},
     *         {@code OFFER_UNAVAILABLE} (the offer is ABSENT)
     * @throws FieldValidationException 400 on {@code quantity}
     */
    @Transactional
    public CartView putLine(UUID organizationId, UUID userId, UUID branchId, UUID offerId, BigDecimal quantity, Boolean locked, Locale language) {
        BranchRef branch = enter(organizationId, userId, branchId, PURCHASES_EDIT);
        requireActive(branch);
        if (quantity.signum() == 0) {
            return removeLine(organizationId, userId, branchId, offerId, language);
        }
        CartOffer offer = offers.visibleOffersByIds(organizationId, Set.of(offerId), branchId, language).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Offer not found").withMessage("NOT_FOUND.offer"));
        BigDecimal checked = QuantityRules.check(offer.saleUnit(), quantity);
        if ("ABSENT".equals(offer.availability())) {
            throw ApiException.conflict(OFFER_UNAVAILABLE, "The offer is not available");
        }
        CartRow cart = store.activeOrCreate(organizationId, branchId, userId, clock.instant());
        store.putLine(cart.id(), offerId, checked, locked, clock.instant());
        events.publishEvent(new CartLineAdded(organizationId, offer.supplierId(), offerId)); // D-40, the listener writes after the commit
        return build(organizationId, branch, store.findActive(organizationId, branchId), language);
    }

    /** Removing a line that is not there changes nothing. */
    @Transactional
    public CartView removeLine(UUID organizationId, UUID userId, UUID branchId, UUID offerId, Locale language) {
        BranchRef branch = enter(organizationId, userId, branchId, PURCHASES_EDIT);
        requireActive(branch);
        Optional<CartRow> cart = store.findActive(organizationId, branchId);
        cart.ifPresent(row -> {
            store.removeLine(row.id(), offerId, clock.instant());
            dropPickupOfSuppliersLeft(row);
        });
        return build(organizationId, branch, store.findActive(organizationId, branchId), language);
    }

    /**
     * D-38: the "pickup" flag of a supplier of the cart. {@code pickup: false} clears it (also when it was not set).
     *
     * @throws ApiException 404 for a branch that is not the café's and for a supplier with no lines in the cart; 409
     *         {@code BRANCH_ARCHIVED}, {@code PICKUP_NOT_AVAILABLE} (the supplier does not allow pickup)
     */
    @Transactional
    public CartView setPickup(UUID organizationId, UUID userId, UUID branchId, UUID supplierId, boolean pickup, Locale language) {
        BranchRef branch = enter(organizationId, userId, branchId, PURCHASES_EDIT);
        requireActive(branch);
        CartRow cart = store.findActive(organizationId, branchId)
                .orElseThrow(() -> ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier"));
        if (!suppliersOf(cart).contains(supplierId)) {
            throw ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier");
        }
        if (pickup && !deliveryTerms.pickupAvailable(Set.of(supplierId)).contains(supplierId)) {
            throw ApiException.conflict(PICKUP_NOT_AVAILABLE, "The supplier does not allow pickup");
        }
        store.setPickup(cart.id(), supplierId, pickup, clock.instant());
        return build(organizationId, branch, store.findActive(organizationId, branchId), language);
    }

    /** The suppliers that have a line in the cart, visible to the café or not. */
    private Set<UUID> suppliersOf(CartRow cart) {
        Set<UUID> offerIds = new HashSet<>();
        store.lines(cart.id()).forEach(line -> offerIds.add(line.offerId()));
        Set<UUID> suppliers = new HashSet<>();
        offers.stubsOf(offerIds).values().forEach(stub -> suppliers.add(stub.supplierId()));
        return suppliers;
    }

    private void dropPickupOfSuppliersLeft(CartRow cart) {
        store.retainPickup(cart.id(), suppliersOf(cart));
    }

    @Transactional
    public CartView clear(UUID organizationId, UUID userId, UUID branchId, Locale language) {
        BranchRef branch = enter(organizationId, userId, branchId, PURCHASES_EDIT);
        requireActive(branch);
        store.findActive(organizationId, branchId).ifPresent(row -> store.clear(row.id(), clock.instant()));
        return build(organizationId, branch, store.findActive(organizationId, branchId), language);
    }

    /** The cart of an active branch for the services of this module: the access has been checked by the caller. */
    CartView build(UUID organizationId, BranchRef branch, Optional<CartRow> cart, Locale language) {
        List<LineRow> lines = cart.map(row -> store.lines(row.id())).orElse(List.of());
        Set<UUID> pickup = cart.map(row -> store.pickupSuppliers(row.id())).orElse(Set.of());
        Snapshot snapshot = calculator.snapshot(organizationId, branch, lines, pickup, language);
        return views.cart(cart.orElse(null), branch, snapshot);
    }

    BranchRef enter(UUID organizationId, UUID userId, UUID branchId, Permission permission) {
        access.require(organizationId, userId, permission);
        cafes.requireCafe(organizationId);
        return cafes.requireBranch(organizationId, branchId);
    }

    static void requireActive(BranchRef branch) {
        if (branch.archived()) {
            throw ApiException.conflict(BRANCH_ARCHIVED, "The branch is archived");
        }
    }
}
