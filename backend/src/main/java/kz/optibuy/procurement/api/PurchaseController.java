package kz.optibuy.procurement.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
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
import kz.optibuy.procurement.service.PurchaseRepeats;
import kz.optibuy.procurement.service.PurchaseRepeats.RepeatResult;
import kz.optibuy.procurement.service.PurchaseView;
import kz.optibuy.procurement.service.PurchaseView.SubOrderView;
import kz.optibuy.procurement.service.PurchaseView.Summary;
import kz.optibuy.procurement.service.Purchases;
import kz.optibuy.procurement.service.RequestStatus;
import kz.optibuy.shared.api.PageResponse;

/**
 * Checkout, purchases and requests to suppliers ({@code docs/api/04-procurement.md}, "Оформление", "Закупка и запросы
 * поставщикам", "Запрос по открытой позиции"). Nothing here sends anything to a supplier.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}")
class PurchaseController {

    private final Purchases purchases;
    private final PurchaseRepeats repeats;

    PurchaseController(Purchases purchases, PurchaseRepeats repeats) {
        this.purchases = purchases;
        this.repeats = repeats;
    }

    @GetMapping("/purchases")
    PageResponse<Summary> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "branchId", required = false) UUID branchId,
            @RequestParam(name = "supplierId", required = false) UUID supplierId,
            @RequestParam(name = "status", required = false) List<RequestStatus> status,
            @RequestParam(name = "saved", required = false, defaultValue = "false") boolean saved,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Pageable pageable) {
        return PageResponse.from(purchases.list(organizationId, user.id(), branchId, supplierId, status, saved, q, from, to, pageable));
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

    /** The lines of the purchase go into the active cart of the branch, at the current prices. */
    @PostMapping("/purchases/{purchaseId}/repeat")
    RepeatResult repeat(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId, @RequestBody(required = false) RepeatRequest body, Locale language) {
        return repeats.repeat(organizationId, user.id(), purchaseId, body == null ? null : body.branchId(), language);
    }

    @PutMapping("/purchases/{purchaseId}/saved")
    PurchaseView save(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId, @Valid @RequestBody SavedRequest body) {
        return purchases.save(organizationId, user.id(), purchaseId, body.title());
    }

    @DeleteMapping("/purchases/{purchaseId}/saved")
    PurchaseView unsave(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID purchaseId) {
        return purchases.unsave(organizationId, user.id(), purchaseId);
    }
}
