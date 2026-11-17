package kz.optibuy.delivery;

import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The minimum order of a supplier ({@code MinimumOrder} of {@code docs/api/03-catalog.md}): {@code NONE} when the
 * supplier says there is no minimum, {@code AMOUNT} with {@code amount} and whether delivery counts towards it,
 * {@code UNKNOWN} when nothing is known. {@code UNKNOWN} is not "no minimum".
 */
public record MinimumOrderInfo(String kind, Money amount, Tri includesDelivery) {
}
