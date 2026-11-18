package kz.optibuy.procurement.api;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
import kz.optibuy.procurement.service.Checkouts;
import kz.optibuy.procurement.service.OpenItemRequests;
import kz.optibuy.procurement.service.OpenItemRequests.OpenItemRequest;
import kz.optibuy.procurement.service.PurchaseRepeats;
import kz.optibuy.procurement.service.PurchaseView;
import kz.optibuy.procurement.service.PurchaseView.SubOrderView;
import kz.optibuy.procurement.service.PurchaseView.Summary;
import kz.optibuy.procurement.service.Purchases;
import kz.optibuy.procurement.service.RequestStatus;
import kz.optibuy.shared.api.PageResponse;
import kz.optibuy.shared.idempotency.Idempotency;
import kz.optibuy.shared.idempotency.IdempotentRequest;

/**
 * Checkout, purchases and requests to suppliers ({@code docs/api/04-procurement.md}, "Оформление", "Закупка и запросы
 * поставщикам", "Запрос по открытой позиции"). Nothing here sends anything to a supplier.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}")
class PurchaseController {

    private final Checkouts checkouts;
    private final Purchases purchases;
    private final PurchaseRepeats repeats;
    private final OpenItemRequests openItems;
    private final Idempotency idempotency;
    private final OrganizationAccess access;

    PurchaseController(Checkouts checkouts, Purchases purchases, PurchaseRepeats repeats, OpenItemRequests openItems,
            Idempotency idempotency, OrganizationAccess access) {
        this.checkouts = checkouts;
        this.purchases = purchases;
        this.repeats = repeats;
        this.openItems = openItems;
        this.idempotency = idempotency;
        this.access = access;
    }

    /** Needs an {@code Idempotency-Key}: the same key and body give the same purchase, made once. */
    @PostMapping("/carts/{cartId}/checkout")
    ResponseEntity<byte[]> checkout(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @Valid @RequestBody CheckoutRequest body, Locale language, HttpServletRequest http) {
        return idempotency.execute(IdempotentRequest.from(http, user.id(), "procurement.checkout"),
                () -> access.require(organizationId, user.id(), Permission.PURCHASES_EDIT),
                () -> {
                    PurchaseView purchase = checkouts.checkout(organizationId, user.id(), cartId, body.calculationId(),
                            body.variantId(), body.cartVersion(), language);
                    return ResponseEntity.created(URI.create("/api/organizations/" + organizationId + "/purchases/" + purchase.id()))
                            .body(purchase);
                });
    }

    @GetMapping("/purchases")
    PageResponse<Summary> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "branchId", required = false) UUID branchId,
            @RequestParam(name = "supplierId", required = false) UUID supplierId,
            @RequestParam(name = "status", required = false) List<RequestStatus> status,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Pageable pageable) {
        return PageResponse.from(purchases.list(organizationId, user.id(), branchId, supplierId, status, from, to, pageable));
    }

    @GetMapping("/purchases/{purchaseId}")
    PurchaseView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId) {
        return purchases.get(organizationId, user.id(), purchaseId);
    }

    @PutMapping("/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text")
    SubOrderView editText(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId, @PathVariable UUID subOrderId, @Valid @RequestBody RequestTextRequest body) {
        return purchases.editText(organizationId, user.id(), purchaseId, subOrderId, body.text(), body.version());
    }

    @PostMapping("/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text/reset")
    SubOrderView resetText(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId, @PathVariable UUID subOrderId) {
        return purchases.resetText(organizationId, user.id(), purchaseId, subOrderId);
    }

    /** The user's mark: what they heard from the supplier outside the app. Opening a link is not a mark. */
    @PostMapping("/purchases/{purchaseId}/sub-orders/{subOrderId}/marks")
    SubOrderView mark(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId, @PathVariable UUID subOrderId, @Valid @RequestBody MarkRequest body) {
        return purchases.mark(organizationId, user.id(), purchaseId, subOrderId, body.type(), body.comment(), body.newTerms(),
                body.version());
    }

    @PostMapping("/purchases/{purchaseId}/revise")
    ResponseEntity<CartView> revise(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId, Locale language) {
        return created(organizationId, repeats.revise(organizationId, user.id(), purchaseId, language));
    }

    @PostMapping("/purchases/{purchaseId}/repeat")
    ResponseEntity<CartView> repeat(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId, @RequestBody(required = false) RepeatRequest body, Locale language) {
        return created(organizationId,
                repeats.repeat(organizationId, user.id(), purchaseId, body == null ? null : body.branchId(), language));
    }

    @GetMapping("/carts/{cartId}/items/{itemId}/request-text")
    OpenItemRequest openItemRequest(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @PathVariable UUID itemId, @RequestParam(name = "supplierId") UUID supplierId,
            Locale language) {
        return openItems.of(organizationId, user.id(), cartId, itemId, supplierId, language);
    }

    private static ResponseEntity<CartView> created(UUID organizationId, CartView cart) {
        return ResponseEntity.created(URI.create("/api/organizations/" + organizationId + "/carts/" + cart.id())).body(cart);
    }
}
