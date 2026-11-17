package kz.optibuy.procurement.api;

import java.net.URI;
import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.procurement.service.Calculations;

import tools.jackson.databind.JsonNode;

/**
 * Calculations of a need ({@code docs/api/04-procurement.md}, "Расчёт"). The answer is the stored snapshot, sent as it
 * was written, with {@code stale} computed for the moment of the request.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/carts/{cartId}/calculations")
class CalculationController {

    private final Calculations calculations;

    CalculationController(Calculations calculations) {
        this.calculations = calculations;
    }

    @PostMapping
    ResponseEntity<JsonNode> calculate(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @Valid @RequestBody CalculateRequest body, Locale language) {
        JsonNode calculation = calculations.calculate(organizationId, user.id(), cartId, body.cartVersion(), language);
        return ResponseEntity.created(URI.create("/api/organizations/" + organizationId + "/carts/" + cartId
                + "/calculations/" + calculation.get("id").asString())).body(calculation);
    }

    @GetMapping("/latest")
    JsonNode latest(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId) {
        return calculations.latest(organizationId, user.id(), cartId);
    }

    @GetMapping("/{calculationId}")
    JsonNode get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID cartId, @PathVariable UUID calculationId) {
        return calculations.get(organizationId, user.id(), cartId, calculationId);
    }
}
