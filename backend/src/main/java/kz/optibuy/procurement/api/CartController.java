package kz.optibuy.procurement.api;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.service.CartView;
import kz.optibuy.procurement.service.Carts;
import kz.optibuy.shared.api.PageResponse;

/** The need (cart) of a café: drafts, items and limits ({@code docs/api/04-procurement.md}, "Потребность"). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/carts")
class CartController {

    private final Carts carts;

    CartController(Carts carts) {
        this.carts = carts;
    }

    /** {@code status} may be repeated; {@code sort=updatedAt,desc|createdAt}, newest change first by default. */
    @GetMapping
    PageResponse<CartView.Summary> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "status", required = false) List<Cart.Status> status,
            @RequestParam(name = "branchId", required = false) UUID branchId, Pageable pageable) {
        return PageResponse.from(carts.list(organizationId, user.id(), status, branchId, pageable));
    }

    @PostMapping
    ResponseEntity<CartView> create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @Valid @RequestBody CreateCartRequest body, Locale language) {
        CartView created = carts.create(organizationId, user.id(), body.toService(), language);
        return ResponseEntity.created(URI.create("/api/organizations/" + organizationId + "/carts/" + created.id())).body(created);
    }

    @GetMapping("/{cartId}")
    CartView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, Locale language) {
        return carts.get(organizationId, user.id(), cartId, language);
    }

    @PatchMapping("/{cartId}")
    CartView update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @Valid @RequestBody UpdateCartRequest body, Locale language) {
        return carts.update(organizationId, user.id(), cartId, body.toService(), body.version(), language);
    }

    @PutMapping("/{cartId}/constraints")
    CartView setConstraints(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @Valid @RequestBody ConstraintsRequest body, Locale language) {
        return carts.setConstraints(organizationId, user.id(), cartId, body.toService(), body.version(), language);
    }

    @DeleteMapping("/{cartId}")
    ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId) {
        carts.delete(organizationId, user.id(), cartId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{cartId}/items")
    ResponseEntity<CartView> addItem(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @Valid @RequestBody AddItemRequest body, Locale language) {
        CartView changed = carts.addItem(organizationId, user.id(), cartId, body.toService(), body.cartVersion(), language);
        return ResponseEntity.created(URI.create("/api/organizations/" + organizationId + "/carts/" + cartId)).body(changed);
    }

    @PatchMapping("/{cartId}/items/{itemId}")
    CartView updateItem(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @PathVariable UUID itemId, @Valid @RequestBody UpdateItemRequest body,
            Locale language) {
        return carts.updateItem(organizationId, user.id(), cartId, itemId, body.toService(), body.cartVersion(), language);
    }

    @DeleteMapping("/{cartId}/items/{itemId}")
    CartView removeItem(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @PathVariable UUID itemId, @RequestParam(name = "cartVersion") long cartVersion,
            Locale language) {
        return carts.removeItem(organizationId, user.id(), cartId, itemId, cartVersion, language);
    }
}
