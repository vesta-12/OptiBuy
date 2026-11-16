package kz.optibuy.optimization.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import kz.optibuy.optimization.SolverInput.NeedItem;
import kz.optibuy.optimization.SolverInput.OfferInput;
import kz.optibuy.optimization.SolverInput.SupplierInput;
import kz.optibuy.optimization.SolverResult.ReasonCode;
import kz.optibuy.optimization.SolverResult.Suggestion;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/** Finds the best way for one supplier to cover one need item, in whole packs. */
final class OptionBuilder {

    private OptionBuilder() { }

    /**
     * The best option, or null. When there is none, the reason is recorded in {@code reasons}
     * (nothing is recorded when the supplier simply has no offer for the product).
     */
    static Option best(NeedItem item, SupplierInput supplier, ReasonCollector reasons) {
        List<OfferInput> offers = supplier.offers().stream()
                .filter(o -> o.productId().equals(item.productId()))
                .toList();
        if (offers.isEmpty()) {
            return null;
        }
        var itemIds = List.of(item.itemId());
        var supplierIds = List.of(supplier.supplierId());

        List<OfferInput> inStock = offers.stream().filter(o -> !o.availability().equals(OfferInput.AVAIL_ABSENT)).toList();
        if (inStock.isEmpty()) {
            reasons.add(ReasonCode.OUT_OF_STOCK, null, itemIds, supplierIds);
            return null;
        }
        List<OfferInput> branded = inStock.stream().filter(o -> brandMatches(item, o)).toList();
        if (branded.isEmpty()) {
            reasons.add(ReasonCode.BRAND_REQUIREMENT, null, itemIds, supplierIds);
            return null;
        }

        List<Option> options = new ArrayList<>();
        boolean notAllowed = false;
        boolean overLimit = false;
        for (OfferInput offer : branded) {
            Optional<Option> built = build(item, supplier, offer);
            if (built.isEmpty()) {
                continue;
            }
            Option option = built.get();
            if (option.overbuy() != null && !item.allowOverbuy()) {
                notAllowed = true;
            } else if (option.overbuy() != null && item.maxOverbuy() != null
                    && option.overbuy().compareAmountTo(item.maxOverbuy()) > 0) {
                overLimit = true;
            } else {
                options.add(option);
            }
        }
        if (options.isEmpty()) {
            if (notAllowed) {
                reasons.add(ReasonCode.OVERBUY_NOT_ALLOWED, Suggestion.ALLOW_OVERBUY, itemIds, supplierIds);
            } else if (overLimit) {
                reasons.add(ReasonCode.OVERBUY_LIMIT_EXCEEDED, null, itemIds, supplierIds);
            }
            return null;
        }
        return options.stream().min(Option.BEST_FIRST).orElseThrow();
    }

    private static boolean brandMatches(NeedItem item, OfferInput offer) {
        if (item.requiredBrands().isEmpty()) {
            return true;
        }
        return offer.brand() != null && item.requiredBrands().stream().anyMatch(b -> b.equalsIgnoreCase(offer.brand()));
    }

    /** Empty when the pack cannot be compared with the need (other dimension) or the data is inconsistent. */
    private static Optional<Option> build(NeedItem item, SupplierInput supplier, OfferInput offer) {
        try {
            MeasureUnit unit = item.need().unit();
            if (!offer.pack().total().unit().isConvertibleTo(unit) || !item.need().isPositive()) {
                return Optional.empty();
            }
            Quantity packTotal = offer.pack().total().to(unit);
            long packs = item.need().value().divide(packTotal.value(), 0, RoundingMode.CEILING).longValueExact();
            Quantity purchased = packTotal.multiply(packs);
            Quantity overbuy = purchased.subtract(item.need());
            Money cost = cost(offer, packs);
            return Optional.of(new Option(item, supplier, offer, packs, purchased, overbuy.isZero() ? null : overbuy, cost));
        } catch (RuntimeException inconsistent) {
            // a price basis that does not fit the pack, or a quantity out of limits: this offer cannot be used
            return Optional.empty();
        }
    }

    private static Money cost(OfferInput offer, long packs) {
        Price price = offer.price();
        if (price == null || !price.isKnown()) {
            return null;
        }
        return price.forPacks(offer.pack(), packs, RoundingMode.HALF_UP).orElse(null);
    }

    /** Share of the line cost that is the extra volume. Null when either is unknown. */
    static Money overbuyCost(Option option) {
        if (option.overbuy() == null || option.cost() == null) {
            return null;
        }
        BigDecimal share = option.overbuy().value().divide(option.purchased().value(), 12, RoundingMode.HALF_UP);
        return option.cost().multiply(share, RoundingMode.HALF_UP);
    }
}
