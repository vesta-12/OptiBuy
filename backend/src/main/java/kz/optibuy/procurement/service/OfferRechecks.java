package kz.optibuy.procurement.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import kz.optibuy.catalog.SolverOfferData;
import kz.optibuy.optimization.Solver;
import kz.optibuy.optimization.SolverInput;
import kz.optibuy.optimization.SolverInput.NeedItem;
import kz.optibuy.optimization.SolverInput.SupplierInput;
import kz.optibuy.optimization.SolverResult;
import kz.optibuy.optimization.SolverResult.SupplierPartResult;
import kz.optibuy.procurement.service.CalculationInputs.Prepared;
import kz.optibuy.shared.money.Money;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The check at checkout (M-09): does the variant the user chose still hold on the data of <em>now</em>? A calculation is a
 * snapshot, so before a purchase is made the offers of the variant are read again: price, pack and availability of each
 * offer, that the supplier is still visible, and the delivery and minimum order of every part, which the solver counts
 * again on exactly the offers of the variant (one offer per item, so the answer has the same shape). Anything that
 * differs gives the ids of the offers concerned; nothing is silently updated.
 */
@Component
class OfferRechecks {

    private final JsonMapper json;

    OfferRechecks(JsonMapper json) {
        this.json = json;
    }

    /** @return the ids of the offers of the variant that changed; empty when everything still holds */
    Set<UUID> changedOffers(JsonNode variant, Prepared prepared) {
        SolverInput full = prepared.input();
        Map<UUID, SupplierInput> current = new HashMap<>();
        full.suppliers().forEach(supplier -> current.put(supplier.supplierId(), supplier));

        Set<UUID> changed = new LinkedHashSet<>();
        Set<UUID> itemIds = new HashSet<>();
        List<SupplierInput> restricted = new ArrayList<>();
        Map<UUID, List<UUID>> offersOfPart = new HashMap<>();
        for (JsonNode part : variant.path("parts")) {
            UUID supplierId = UUID.fromString(part.path("supplier").path("id").asString());
            SupplierInput supplier = current.get(supplierId);
            List<UUID> offerIds = new ArrayList<>();
            for (JsonNode line : part.path("lines")) {
                UUID offerId = UUID.fromString(line.path("offerId").asString());
                offerIds.add(offerId);
                itemIds.add(UUID.fromString(line.path("itemId").asString()));
                SolverOfferData now = prepared.offers().get(offerId);
                if (supplier == null || now == null || !sameOffer(line.path("offerSnapshot"), json.valueToTree(now.snapshot()))) {
                    changed.add(offerId);
                }
            }
            offersOfPart.put(supplierId, offerIds);
            if (supplier != null) {
                restricted.add(new SupplierInput(supplierId, supplier.zoneCoverage(), supplier.leadTimeDays(), supplier.delivery(),
                        supplier.minimumOrder(), supplier.offers().stream().filter(offer -> offerIds.contains(offer.offerId())).toList()));
            }
        }
        if (!changed.isEmpty()) {
            return changed;
        }

        List<NeedItem> items = full.items().stream().filter(item -> itemIds.contains(item.itemId())).toList();
        SolverResult solved = Solver.solve(new SolverInput(full.today(), full.desiredDeliveryDate(), items, restricted,
                SolverInput.Constraints.none()));
        for (JsonNode part : variant.path("parts")) {
            UUID supplierId = UUID.fromString(part.path("supplier").path("id").asString());
            SupplierPartResult now = solved.variants().isEmpty() ? null : solved.variants().getFirst().parts().stream()
                    .filter(candidate -> candidate.supplierId().equals(supplierId)).findFirst().orElse(null);
            if (now == null || !samePart(part, now)) {
                changed.addAll(offersOfPart.get(supplierId));
            }
        }
        return changed;
    }

    /** What the café decides on: the price, the pack and the availability. The rest of the snapshot (dates, texts) may move. */
    private static boolean sameOffer(JsonNode then, JsonNode now) {
        return then.path("price").equals(now.path("price")) && then.path("pack").equals(now.path("pack"))
                && then.path("availability").equals(now.path("availability"));
    }

    private static boolean samePart(JsonNode then, SupplierPartResult now) {
        JsonNode delivery = then.path("delivery");
        return sameMoney(then.path("goodsTotal"), now.goodsTotal()) && sameMoney(then.path("total"), now.total())
                && delivery.path("kind").asString("").equals(now.delivery().kind().name())
                && sameMoney(delivery.path("cost"), now.delivery().cost())
                && then.path("minimumOrder").path("met").asString("").equals(now.minimumOrder().met().name());
    }

    private static boolean sameMoney(JsonNode stored, Money current) {
        boolean absent = stored == null || stored.isNull() || stored.isMissingNode();
        if (absent || current == null) {
            return absent && current == null;
        }
        return new BigDecimal(stored.path("amount").asString()).compareTo(current.amount()) == 0;
    }
}
