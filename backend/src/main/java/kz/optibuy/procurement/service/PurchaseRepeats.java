package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CatalogProductLookup;
import kz.optibuy.catalog.ProductRef;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.CartItem;
import kz.optibuy.procurement.persistence.CartItem.Kind;
import kz.optibuy.procurement.persistence.CartRepository;
import kz.optibuy.procurement.persistence.PurchaseStore;
import kz.optibuy.procurement.persistence.PurchaseStore.EventRow;
import kz.optibuy.procurement.persistence.PurchaseStore.PurchaseRow;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.shared.api.ApiException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A new need made from a purchase (M-09; F-HIS-03, F-REQ-06; C-04, T-03). The items and the limits are copied; <b>no price,
 * availability, confirmation or delivery date</b> is: the new need is a draft that has to be calculated again.
 * <ul>
 *   <li>{@code repeat}: the same branch (or the one chosen), the date empty.</li>
 *   <li>{@code revise}: the simplest version of "a need with the changed terms": like a repeat, but it keeps the branch and
 *       takes the delivery date the user last marked as changed (otherwise the date of the purchase). Nothing else of the
 *       changed terms (prices, packs) is carried over: those are the supplier's word, not the café's need. The contract
 *       marks this endpoint "to be clarified"; the shape of the answer is the need, as for a repeat.</li>
 *   <li>A product that is no longer visible to the café (hidden, archived) is kept as a free ({@code CUSTOM}) item with its
 *       name and a note saying so, so that nothing disappears from the need silently.</li>
 * </ul>
 */
@Service
public class PurchaseRepeats {

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final CartRepository carts;
    private final PurchaseStore store;
    private final CatalogProductLookup products;
    private final CategoryDirectory categories;
    private final Carts cartService;
    private final RequestTexts texts;
    private final JsonMapper json;
    private final Clock clock;

    PurchaseRepeats(OrganizationAccess access, CafeBranches cafes, CartRepository carts, PurchaseStore store,
            CatalogProductLookup products, CategoryDirectory categories, Carts cartService, RequestTexts texts, JsonMapper json,
            ObjectProvider<Clock> clock) {
        this.access = access;
        this.cafes = cafes;
        this.carts = carts;
        this.store = store;
        this.products = products;
        this.categories = categories;
        this.cartService = cartService;
        this.texts = texts;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /** @param branchId another branch of the café, or {@code null} for the branch of the purchase */
    @Transactional
    public CartView repeat(UUID organizationId, UUID userId, UUID purchaseId, UUID branchId, Locale language) {
        return copy(organizationId, userId, purchaseId, branchId, false, language);
    }

    @Transactional
    public CartView revise(UUID organizationId, UUID userId, UUID purchaseId, Locale language) {
        return copy(organizationId, userId, purchaseId, null, true, language);
    }

    private CartView copy(UUID organizationId, UUID userId, UUID purchaseId, UUID branchId, boolean revise, Locale language) {
        access.require(organizationId, userId, PURCHASES_EDIT);
        cafes.requireCafe(organizationId);
        PurchaseRow purchase = store.findPurchase(organizationId, purchaseId)
                .orElseThrow(() -> ApiException.notFound("Purchase not found").withMessage("NOT_FOUND.purchase"));
        Cart origin = carts.findByIdAndOrganizationId(purchase.cartId(), organizationId)
                .orElseThrow(() -> ApiException.notFound("Need not found").withMessage("NOT_FOUND.cart"));

        UUID target;
        if (branchId != null) {
            BranchRef branch = cafes.requireBranch(organizationId, branchId);
            if (branch.archived()) {
                throw ApiException.conflict(Carts.BRANCH_ARCHIVED, "The branch is archived");
            }
            target = branchId;
        } else {
            BranchRef was = cafes.branches(organizationId, Set.of(purchase.branchId())).get(purchase.branchId());
            target = was == null || was.archived() ? null : was.id();
        }

        Instant now = clock.instant();
        String title = origin.getTitle() == null ? null
                : texts.titleOf(revise ? "PURCHASE_TITLE.revise" : "PURCHASE_TITLE.repeat", origin.getTitle(), language);
        Cart cart = new Cart(organizationId, target, title, userId, now);
        cart.limit(revise ? dateOf(purchase) : null, origin.getSupplierMode(), origin.getSelectedSupplierIds(),
                origin.getExcludedSupplierIds(), origin.getMaxSuppliers());
        cart.repeatOf(purchase.id());

        int position = 1;
        for (CartItem item : origin.getItems()) {
            cart.addItem(copyOf(cart, item, position++, organizationId, language, now));
        }
        Cart saved = carts.saveAndFlush(cart);
        return cartService.get(organizationId, userId, saved.getId(), language);
    }

    private CartItem copyOf(Cart cart, CartItem item, int position, UUID organizationId, Locale language, Instant now) {
        ProductRef product = item.getProductId() == null ? null : products.findVisible(organizationId, item.getProductId()).orElse(null);
        CartItem copy;
        String note = item.getNote();
        if (product != null) {
            copy = new CartItem(cart, position, Kind.CATALOG, product.id(), product.name().ru(), product.categoryId(), item.quantity(), now);
        } else {
            UUID category = item.getCategoryId() != null && !categories.selectableIds(Set.of(item.getCategoryId())).isEmpty()
                    ? item.getCategoryId() : null;
            copy = new CartItem(cart, position, Kind.CUSTOM, null, item.getName(), category, item.quantity(), now);
            if (item.getKind() == Kind.CATALOG) {
                String added = texts.note("REPEAT_NOTE.productUnavailable", language);
                note = note == null ? added : note + "\n" + added;
                if (note.length() > 1000) {
                    note = note.substring(0, 1000);
                }
            }
        }
        copy.requireBrandsAndAttributes(item.getRequiredBrands(), item.getRequiredAttributes());
        copy.allowAnalogs(item.isAllowAnalogs());
        copy.allowOverbuy(item.isAllowOverbuy(), item.maxOverbuy());
        copy.annotate(note);
        return copy;
    }

    /** The date the user last marked as changed in any sub-order, else the date of the purchase. */
    private LocalDate dateOf(PurchaseRow purchase) {
        LocalDate date = purchase.desiredDeliveryDate();
        Instant latest = Instant.MIN;
        for (var sub : store.subOrdersOf(java.util.List.of(purchase.id()))) {
            for (EventRow event : store.eventsOf(java.util.List.of(sub.id()))) {
                if (event.newTerms() == null || !event.at().isAfter(latest)) {
                    continue;
                }
                JsonNode terms = json.readTree(event.newTerms());
                if (terms.hasNonNull("deliveryDate")) {
                    date = LocalDate.parse(terms.get("deliveryDate").asString());
                    latest = event.at();
                }
            }
        }
        return date;
    }
}
