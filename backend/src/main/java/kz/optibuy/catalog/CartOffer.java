package kz.optibuy.catalog;

import java.util.UUID;

import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * An offer a café may see, as its cart needs it (D-33). {@code saleUnitPrice} is {@code null} when the price is unknown and
 * must never be taken for zero; {@code availability} is {@code CONFIRMED | UNKNOWN | ABSENT}. Equal {@code saleUnitKey}s
 * of one product mean the very same thing is sold. {@code zoneCoverage} is for the zone of the branch asked about.
 * D-35: {@code contentPerUnit} is what one sale unit holds in the base unit of its measure (a pack: its total; weight: one kg
 * or litre), null when it cannot be told; the need of a cart line is its quantity times this.
 */
public record CartOffer(UUID offerId, UUID supplierId, UUID productId, String title, String brand, String imageUrl,
        SaleUnit saleUnit, String saleUnitKey, Money saleUnitPrice, String availability, String priceStatus,
        Tri zoneCoverage, Quantity contentPerUnit) {
}
