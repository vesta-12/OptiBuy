package kz.optibuy.procurement.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import kz.optibuy.optimization.SolverInput.MinimumOrderRule;
import kz.optibuy.optimization.SolverResult;
import kz.optibuy.optimization.SolverResult.DeliveryCost;
import kz.optibuy.optimization.SolverResult.LineResult;
import kz.optibuy.optimization.SolverResult.Reason;
import kz.optibuy.optimization.SolverResult.SupplierPartResult;
import kz.optibuy.optimization.SolverResult.VariantResult;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.service.CalculationInputs.Prepared;
import kz.optibuy.procurement.service.CalculationView.DeliveryView;
import kz.optibuy.procurement.service.CalculationView.LineView;
import kz.optibuy.procurement.service.CalculationView.MinimumOrderView;
import kz.optibuy.procurement.service.CalculationView.MinimumRuleView;
import kz.optibuy.procurement.service.CalculationView.PartView;
import kz.optibuy.procurement.service.CalculationView.ReasonView;
import kz.optibuy.procurement.service.CalculationView.SupplierRefView;
import kz.optibuy.procurement.service.CalculationView.VariantView;
import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.supplier.SupplierCard;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns the answer of the solver into the contract's {@code Calculation} (M-08): ids become the snapshots of suppliers and
 * offers, and every reason gets a text in the language of the request, by the code of the reason, from the message
 * bundles. The text names items and suppliers and holds no price: a supplier's price is not another supplier's business.
 */
@Component
class CalculationResults {

    private final ApiMessages messages;
    private final JsonMapper json;

    CalculationResults(ApiMessages messages, JsonMapper json) {
        this.messages = messages;
        this.json = json;
    }

    CalculationView build(UUID id, Cart cart, Instant createdAt, SolverResult result, Prepared prepared, Locale language) {
        Map<UUID, JsonNode> snapshots = new HashMap<>();
        List<VariantView> variants = new ArrayList<>();
        for (VariantResult variant : result.variants()) {
            List<PartView> parts = variant.parts().stream().map(part -> part(part, prepared, snapshots)).toList();
            variants.add(new VariantView(variant.id(), variant.strategies(), variant.preliminary(), variant.supplierCount(), parts,
                    variant.totals(), variant.unknownParts(), variant.uncoveredItemIds(), variant.differenceFrom()));
        }
        List<ReasonView> reasons = result.reasons().stream().map(reason -> reason(reason, prepared, language)).toList();
        return new CalculationView(id, cart.getId(), cart.getVersion(), result.outcome(), variants, reasons,
                result.openItemIds(), createdAt, false);
    }

    private PartView part(SupplierPartResult part, Prepared prepared, Map<UUID, JsonNode> snapshots) {
        SupplierCard card = prepared.suppliers().get(part.supplierId());
        SupplierRefView supplier = new SupplierRefView(part.supplierId(), card == null ? "" : card.name(),
                card == null ? "UNVERIFIED" : card.verificationStatus(), card != null && card.managed(), false, false);
        List<LineView> lines = part.lines().stream().map(line -> line(line, prepared, snapshots)).toList();
        MinimumOrderView minimum = new MinimumOrderView(rule(prepared.minimumRules().get(part.supplierId())),
                part.minimumOrder().met(), part.minimumOrder().shortfall());
        return new PartView(supplier, lines, part.goodsTotal(), delivery(part.delivery()), minimum, part.total(),
                part.unknownParts());
    }

    private LineView line(LineResult line, Prepared prepared, Map<UUID, JsonNode> snapshots) {
        JsonNode snapshot = snapshots.computeIfAbsent(line.offerId(), offerId -> json.valueToTree(prepared.offers().get(offerId).snapshot()));
        JsonNode match = snapshot.get("match");
        return new LineView(line.itemId(), line.offerId(), snapshot, match, line.packs(), line.purchasedQuantity(),
                line.neededQuantity(), line.overbuy(), line.overbuyCost(), line.lineTotal());
    }

    private static DeliveryView delivery(DeliveryCost cost) {
        return new DeliveryView(cost.kind().name(), cost.cost(), cost.reason() == null ? null : cost.reason().name());
    }

    private static MinimumRuleView rule(MinimumOrderRule rule) {
        return switch (rule) {
            case MinimumOrderRule.None none -> new MinimumRuleView("NONE", null, null);
            case MinimumOrderRule.Amount amount -> new MinimumRuleView("AMOUNT", amount.minimum(), amount.includesDelivery());
            case MinimumOrderRule.Unknown unknown -> new MinimumRuleView("UNKNOWN", null, null);
            case null -> new MinimumRuleView("UNKNOWN", null, null);
        };
    }

    /** The text is picked by the code of the reason, so a new code needs a text in both bundles ({@code MessageBundleTests}). */
    private ReasonView reason(Reason reason, Prepared prepared, Locale language) {
        String items = reason.itemIds().stream().map(id -> prepared.itemNames().getOrDefault(id, "")).collect(Collectors.joining(", "));
        String suppliers = reason.supplierIds().stream().map(id -> {
            SupplierCard card = prepared.suppliers().get(id);
            return card == null ? "" : card.name();
        }).collect(Collectors.joining(", "));
        String key = "CALCULATION_REASON." + reason.code().name();
        String text = messages.text(key, new Object[] {items, suppliers}, language).text();
        return new ReasonView(reason.code(), reason.itemIds(), reason.supplierIds(), text, reason.suggestion());
    }
}
