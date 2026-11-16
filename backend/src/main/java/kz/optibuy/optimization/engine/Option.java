package kz.optibuy.optimization.engine;

import java.util.Comparator;

import kz.optibuy.optimization.SolverInput.NeedItem;
import kz.optibuy.optimization.SolverInput.OfferInput;
import kz.optibuy.optimization.SolverInput.SupplierInput;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/**
 * One way to cover one need item at one supplier: an offer, a whole number of packs, and what it costs.
 *
 * @param overbuy null when the packs hold exactly the need
 * @param cost    null when the price is unknown; never zero by default
 */
record Option(
        NeedItem item,
        SupplierInput supplier,
        OfferInput offer,
        long packs,
        Quantity purchased,
        Quantity overbuy,
        Money cost) {

    /** Known cost first, then cheaper, then confirmed availability, less overbuy, and ids for determinism. */
    static final Comparator<Option> BEST_FIRST = Comparator
            .comparing((Option o) -> o.cost == null)
            .thenComparing((Option o) -> o.cost, Comparator.nullsLast(Comparator.<Money>naturalOrder()))
            .thenComparing(o -> o.offer.availability().equals(OfferInput.AVAIL_CONFIRMED) ? 0 : 1)
            .thenComparing(o -> o.purchased, Quantity::compareAmountTo)
            .thenComparing(o -> o.supplier.supplierId())
            .thenComparing(o -> o.offer.offerId());
}
