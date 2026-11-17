package kz.optibuy.procurement.service;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.CalculationStore;
import kz.optibuy.procurement.persistence.CalculationStore.StoredSummary;
import kz.optibuy.procurement.service.CartView.Coverage;
import kz.optibuy.procurement.service.CartView.LatestCalculation;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a need shows of its newest calculation (M-08): {@code latestCalculation} and the {@code coverage} of each item.
 * <p>
 * A calculation is out of date ({@code stale}) when the need is not what it was calculated for: its version moved, or
 * its status says {@code RECALCULATION_REQUIRED}. An item is {@code NOT_CALCULATED} when it is new or changed since the
 * calculation (its version differs), otherwise {@code COVERED} or {@code OPEN} as the newest variant left it; with no
 * variant at all every item the calculation knew is {@code OPEN}.
 */
@Component
class CalculationReader {

    /** What a calculation wrote about one item: its version when calculated and what the newest variant did with it. */
    record ItemState(long version, Coverage coverage) {
    }

    /** {@code latest} is {@code null} when the need was never calculated. */
    record Shown(LatestCalculation latest, Map<UUID, ItemState> items) {
    }

    private final CalculationStore store;
    private final JsonMapper json;

    CalculationReader(CalculationStore store, JsonMapper json) {
        this.store = store;
        this.json = json;
    }

    Shown of(Cart cart) {
        Optional<StoredSummary> summary = store.latestSummary(cart.getOrganizationId(), cart.getId());
        if (summary.isEmpty()) {
            return new Shown(null, Map.of());
        }
        StoredSummary stored = summary.get();
        return new Shown(new LatestCalculation(stored.id(), stored.outcome(), stored.createdAt(), stale(cart, stored.cartVersion())),
                itemStates(stored.itemStatesJson()));
    }

    static boolean stale(Cart cart, long calculatedVersion) {
        return cart.getStatus() == Cart.Status.RECALCULATION_REQUIRED || cart.getVersion() != calculatedVersion;
    }

    private Map<UUID, ItemState> itemStates(String text) {
        if (text == null) {
            return Map.of();
        }
        try {
            Map<String, ItemState> read = json.readValue(text, new TypeReference<Map<String, ItemState>>() { });
            Map<UUID, ItemState> states = new HashMap<>();
            read.forEach((id, state) -> states.put(UUID.fromString(id), state));
            return states;
        } catch (JacksonException unreadable) {
            return Map.of();
        }
    }
}
