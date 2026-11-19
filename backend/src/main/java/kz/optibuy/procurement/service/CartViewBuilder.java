package kz.optibuy.procurement.service;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import kz.optibuy.catalog.CartOffer;
import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.optimization.MinimumOrderRule;
import kz.optibuy.optimization.PlannerInput.SupplierRules;
import kz.optibuy.optimization.PlannerResult;
import kz.optibuy.optimization.PlannerResult.Part;
import kz.optibuy.optimization.PlannerResult.Plan;
import kz.optibuy.optimization.PlannerResult.PlanLine;
import kz.optibuy.procurement.persistence.CartStore.CartRow;
import kz.optibuy.procurement.service.CartCalculator.LineData;
import kz.optibuy.procurement.service.CartCalculator.Snapshot;
import kz.optibuy.procurement.service.CartView.BranchView;
import kz.optibuy.procurement.service.CartView.GroupView;
import kz.optibuy.procurement.service.CartView.LineView;
import kz.optibuy.procurement.service.CartView.MinimumOrderView;
import kz.optibuy.procurement.service.CartView.MinimumRuleView;
import kz.optibuy.procurement.service.CartView.ProductView;
import kz.optibuy.procurement.service.CartView.SupplierRefView;
import kz.optibuy.procurement.service.CartView.TotalsView;
import kz.optibuy.procurement.service.CheckoutPreview.PlanLineView;
import kz.optibuy.procurement.service.CheckoutPreview.PlanTotals;
import kz.optibuy.procurement.service.CheckoutPreview.PlanView;
import kz.optibuy.shared.money.Money;
import kz.optibuy.supplier.SupplierCard;

/** Turns the state of a cart and the plans of the planner into the contract's views (D-33). */
@Component
class CartViewBuilder {

    CartView cart(CartRow cart, BranchRef branch, Snapshot snapshot) {
        Map<UUID, LineView> byLine = new HashMap<>();
        List<LineView> lines = new ArrayList<>();
        for (LineData line : snapshot.lines()) {
            LineView view = line(line, snapshot);
            byLine.put(line.row().id(), view);
            lines.add(view);
        }
        Plan asIs = snapshot.plans().asIs();
        List<GroupView> groups = new ArrayList<>();
        for (Part part : asIs.parts()) {
            List<LineView> groupLines = part.lines().stream().map(planLine -> byLine.get(planLine.lineId())).toList();
            groups.add(new GroupView(supplier(part.supplierId(), snapshot), groupLines, part.goodsTotal(), part.delivery(),
                    minimumOrder(part, snapshot), part.total()));
        }
        int valid = (int) snapshot.lines().stream().filter(line -> !line.problem()).count();
        TotalsView totals = new TotalsView(asIs.totals().goodsKnown(), asIs.totals().deliveryKnown(), asIs.totals().total(),
                valid, asIs.deliveriesCount());
        return new CartView(cart == null ? null : cart.id(), new BranchView(branch.id(), branch.name(), branch.deliveryZoneId()),
                lines, groups, totals, cart == null ? null : cart.updatedAt());
    }

    CheckoutPreview preview(Snapshot snapshot) {
        List<PlanView> plans = new ArrayList<>();
        plans.add(plan(snapshot.plans().asIs(), snapshot));
        if (snapshot.plans().fewerDeliveries() != null) {
            plans.add(plan(snapshot.plans().fewerDeliveries(), snapshot));
        }
        return new CheckoutPreview(plans, snapshot.fingerprint(), snapshot.blockedOfferIds());
    }

    PlanView plan(Plan plan, Snapshot snapshot) {
        List<CheckoutPreview.PartView> parts = new ArrayList<>();
        for (Part part : plan.parts()) {
            List<PlanLineView> lines = part.lines().stream().map(line -> planLine(line, snapshot)).toList();
            parts.add(new CheckoutPreview.PartView(supplier(part.supplierId(), snapshot), lines, part.goodsTotal(), part.delivery(),
                    minimumOrder(part, snapshot), part.total()));
        }
        return new PlanView(plan.kind().name(), parts, plan.deliveriesCount(),
                new PlanTotals(plan.totals().goodsKnown(), plan.totals().deliveryKnown(), plan.totals().total()),
                plan.differenceFromAsIs(), plan.replacements());
    }

    PlanLineView planLine(PlanLine line, Snapshot snapshot) {
        CartOffer offer = snapshot.offers().get(line.offerId());
        return new PlanLineView(line.offerId(), line.fromOfferId(), offer.title(), offer.brand(), offer.saleUnit(),
                QuantityRules.text(line.quantity()), line.unitPrice(), line.lineTotal());
    }

    SupplierRefView supplier(UUID supplierId, Snapshot snapshot) {
        SupplierCard card = snapshot.suppliers().get(supplierId);
        return card == null ? new SupplierRefView(supplierId, "", "UNVERIFIED", false, false, false)
                : new SupplierRefView(card.id(), card.name(), card.verificationStatus(), card.managed(), false, false);
    }

    MinimumOrderView minimumOrder(Part part, Snapshot snapshot) {
        SupplierRules rules = snapshot.rules().get(part.supplierId());
        return new MinimumOrderView(rule(rules == null ? null : rules.minimumOrder()), part.minimumOrder().met(),
                part.minimumOrder().shortfall());
    }

    static MinimumRuleView rule(MinimumOrderRule rule) {
        return switch (rule) {
            case MinimumOrderRule.None none -> new MinimumRuleView("NONE", null, null);
            case MinimumOrderRule.Amount amount -> new MinimumRuleView("AMOUNT", amount.minimum(), amount.includesDelivery());
            case MinimumOrderRule.Unknown unknown -> new MinimumRuleView("UNKNOWN", null, null);
            case null -> new MinimumRuleView("UNKNOWN", null, null);
        };
    }

    private LineView line(LineData line, Snapshot snapshot) {
        String quantity = QuantityRules.text(line.row().quantity());
        if (line.offer() == null) {
            // gone or hidden: only what the cart kept, no price, no unit
            SupplierRefView supplier = supplier(line.stub().supplierId(), snapshot);
            return new LineView(line.row().offerId(), new ProductView(line.stub().productId(), line.stub().title(), line.stub().brand(), null),
                    supplier, SaleUnit.pack(""), null, quantity, null, "UNKNOWN", "UNKNOWN", "UNAVAILABLE", line.row().addedAt());
        }
        CartOffer offer = line.offer();
        Money total = offer.saleUnitPrice() == null ? null
                : offer.saleUnitPrice().multiply(line.row().quantity(), RoundingMode.HALF_UP);
        return new LineView(offer.offerId(), new ProductView(offer.productId(), offer.title(), offer.brand(), offer.imageUrl()),
                supplier(offer.supplierId(), snapshot), offer.saleUnit(), offer.saleUnitPrice(), quantity,
                line.problem() ? null : total, offer.availability(), offer.priceStatus(), line.problem() ? "UNAVAILABLE" : null,
                line.row().addedAt());
    }
}
