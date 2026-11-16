package kz.optibuy.catalog.persistence;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/**
 * An offer of a supplier: one pack with a price. Read-only here and mapped only as far as the product list needs it;
 * the offer tasks (M-03) extend it. An unknown price is {@code null}, never zero.
 */
@Entity
@Immutable
@Table(name = "offer")
public class Offer {

    @Id
    private UUID id;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "product_id")
    private UUID productId;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false, length = 32)
    private String visibility;

    @Column(name = "private_for_organization_id")
    private UUID privateForOrganizationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "pack_kind", nullable = false, length = 32)
    private PackKind packKind;

    @Column(name = "pack_inner_count", nullable = false)
    private int packInnerCount;

    @Column(name = "pack_content_value", nullable = false, precision = 18, scale = 6)
    private BigDecimal packContentValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "pack_content_unit", nullable = false, length = 32)
    private MeasureUnit packContentUnit;

    @Column(name = "price_amount", precision = 19, scale = 4)
    private BigDecimal priceAmount;

    @Column(name = "price_currency", length = 3)
    private String priceCurrency;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_per", nullable = false, length = 32)
    private PriceBasis pricePer;

    protected Offer() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getProductId() {
        return productId;
    }

    /** Visible in this café's own private price list: the only kind of private offer a café may see. */
    public boolean isPrivate() {
        return "PRIVATE".equals(visibility);
    }

    public PackSpec pack() {
        return PackSpec.of(packKind, packInnerCount, new Quantity(packContentValue, packContentUnit));
    }

    /**
     * The price as the supplier gave it; {@code null} when it is unknown. A stored amount that {@link Money} cannot
     * hold without rounding (finer than a tiyn) is treated as unknown too: it is never rounded into a wrong price.
     */
    public Price price() {
        if (priceAmount == null) {
            return null;
        }
        try {
            return Price.known(Money.of(priceAmount, priceCurrency), pricePer);
        } catch (InvalidValueException notRepresentable) {
            return null;
        }
    }
}
