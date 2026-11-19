package kz.optibuy.catalog.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

import org.springframework.stereotype.Component;

import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.money.Money;

/** The sale unit of an offer and the price of one unit of it (D-33). Unknown stays unknown: never zero. */
@Component
public class SaleUnits {

    public static final BigDecimal DEFAULT_STEP = new BigDecimal("0.1");

    private final ApiMessages messages;

    SaleUnits(ApiMessages messages) {
        this.messages = messages;
    }

    public SaleUnit of(PackSpec pack, Price price, boolean soldByWeight, BigDecimal step, BigDecimal min, Locale language) {
        if (soldByWeight && price.per().unit().isPresent()) {
            MeasureUnit unit = price.per().unit().get();
            BigDecimal effectiveStep = step == null ? DEFAULT_STEP : step;
            BigDecimal effectiveMin = min == null ? effectiveStep : min;
            return SaleUnit.weight(unit, effectiveStep, effectiveMin, localized("REFERENCE.unit." + unit.name() + ".short", language));
        }
        return SaleUnit.pack(packLabel(pack, language));
    }

    /** Equal keys: the same kind of pack, the same content and number of items (or the same unit for weight). */
    public static String key(PackSpec pack, boolean soldByWeight, PriceBasis per) {
        if (soldByWeight && per.unit().isPresent()) {
            return "WEIGHT|" + per.unit().get().name();
        }
        MeasureUnit base = pack.content().unit().base();
        return "PACK|" + pack.kind() + "|" + pack.innerCount() + "|" + pack.content().to(base).value().toPlainString() + "|" + base;
    }

    /** The price of one sale unit; {@code null} when the price is unknown or does not convert. */
    public static Money unitPrice(PackSpec pack, Price price, boolean soldByWeight) {
        if (!price.isKnown()) {
            return null;
        }
        try {
            if (soldByWeight && price.per().unit().isPresent()) {
                return price.amount();
            }
            Money total = price.forPacks(pack, 1, RoundingMode.HALF_UP).orElse(null);
            return total == null || !total.isPositive() ? null : total;
        } catch (RuntimeException differentUnits) {
            return null;
        }
    }

    /**
     * «12 × 1 л», «1 л», «250 г»: the number of items and the content of each, built from the numbers (the
     * supplier's own wording of the pack stays in {@code pack.label}). Text for people only.
     */
    public String packLabel(PackSpec pack, Locale language) {
        String unit = localized("REFERENCE.unit." + pack.content().unit().name() + ".short", language);
        String content = pack.content().value().stripTrailingZeros().toPlainString().replace('.', ',') + " " + unit;
        return pack.innerCount() > 1 ? pack.innerCount() + " × " + content : content;
    }

    private String localized(String key, Locale language) {
        return messages.text(key, new Object[0], language).text();
    }
}
