package kz.optibuy.procurement.api;

import java.net.URI;
import java.util.Locale;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.procurement.service.CartView;
import kz.optibuy.procurement.service.Carts;
import kz.optibuy.procurement.service.CheckoutPreview;
import kz.optibuy.procurement.service.Checkouts;
import kz.optibuy.procurement.service.PurchaseView;
import kz.optibuy.shared.idempotency.Idempotency;
import kz.optibuy.shared.idempotency.IdempotentRequest;

/**
 * The cart of a branch and its checkout ({@code docs/api/04-procurement.md}, "Корзина", "Оформление", D-33). The branch is
 * always in {@code branchId}. Nothing here sends anything to a supplier.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/cart")
class CartController {

    private final Carts carts;
    private final Checkouts checkouts;
    private final Idempotency idempotency;
    private final OrganizationAccess access;

    CartController(Carts carts, Checkouts checkouts, Idempotency idempotency, OrganizationAccess access) {
        this.carts = carts;
        this.checkouts = checkouts;
        this.idempotency = idempotency;
        this.access = access;
    }

    @GetMapping
    CartView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "branchId") UUID branchId, Locale language) {
        return carts.get(organizationId, user.id(), branchId, language);
    }

    /** Adds the offer or sets its quantity (last write wins); {@code 0} removes the line. The answer is the whole cart. */
    @PutMapping("/lines/{offerId}")
    CartView putLine(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID offerId, @RequestParam(name = "branchId") UUID branchId,
            @Valid @RequestBody CartLineRequest body, Locale language) {
        return carts.putLine(organizationId, user.id(), branchId, offerId, body.value(), body.locked(), language);
    }

    @DeleteMapping("/lines/{offerId}")
    CartView removeLine(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID offerId, @RequestParam(name = "branchId") UUID branchId, Locale language) {
        return carts.removeLine(organizationId, user.id(), branchId, offerId, language);
    }

    /** D-38: the "pickup" flag of the group of a supplier. The answer is the whole cart. */
    @PutMapping("/suppliers/{supplierId}/pickup")
    CartView setPickup(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID supplierId, @RequestParam(name = "branchId") UUID branchId,
            @Valid @RequestBody PickupRequest body, Locale language) {
        return carts.setPickup(organizationId, user.id(), branchId, supplierId, body.pickup(), language);
    }

    @DeleteMapping
    CartView clear(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "branchId") UUID branchId, Locale language) {
        return carts.clear(organizationId, user.id(), branchId, language);
    }

    /** The plans the user can choose from. Changes nothing, hence the read permission. */
    @PostMapping("/checkout-preview")
    CheckoutPreview preview(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "branchId") UUID branchId, @RequestBody(required = false) CheckoutOptionsRequest options,
            Locale language) {
        return checkouts.preview(organizationId, user.id(), branchId,
                (options == null ? new CheckoutOptionsRequest(false, false, null) : options).toOptions(), language);
    }

    /** Needs an {@code Idempotency-Key}: the same key and body give the same purchase, made once. */
    @PostMapping("/checkout")
    ResponseEntity<byte[]> checkout(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "branchId") UUID branchId, @Valid @RequestBody CheckoutRequest body, Locale language,
            HttpServletRequest http) {
        return idempotency.execute(IdempotentRequest.from(http, user.id(), "procurement.cart-checkout"),
                () -> access.require(organizationId, user.id(), Permission.PURCHASES_EDIT),
                () -> {
                    PurchaseView purchase = checkouts.checkout(organizationId, user.id(), branchId, body.plan(),
                            body.optionsOrDefault().toOptions(), body.fingerprint(), body.desiredDeliveryDate(),
                            body.commonAddress(), body.supplierAddresses(), language);
                    return ResponseEntity.created(URI.create("/api/organizations/" + organizationId + "/purchases/" + purchase.id()))
                            .body(purchase);
                });
    }
}
