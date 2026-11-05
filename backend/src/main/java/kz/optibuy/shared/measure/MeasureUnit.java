package kz.optibuy.shared.measure;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * A unit of quantity. The name is the code in the API; labels come from i18n by the code.
 * <p>
 * The dimension says what is being measured, the base unit says what can be converted: units convert
 * only when they share a base. {@code PCS}, {@code BUNCH} and {@code BUNDLE} are all counts, but each
 * is its own base, because a bunch holds no known number of pieces. Mass and volume never convert:
 * that would take the density of the product.
 */
public enum MeasureUnit {

    L(Dimension.VOLUME),
    ML(Dimension.VOLUME, L, "0.001"),
    KG(Dimension.MASS),
    G(Dimension.MASS, KG, "0.001"),
    PCS(Dimension.COUNT),
    BUNCH(Dimension.COUNT),
    BUNDLE(Dimension.COUNT);

    public enum Dimension { VOLUME, MASS, COUNT }

    private final Dimension dimension;
    private final MeasureUnit base;
    private final BigDecimal toBase;

    MeasureUnit(Dimension dimension) {
        this.dimension = dimension;
        this.base = this;
        this.toBase = BigDecimal.ONE;
    }

    MeasureUnit(Dimension dimension, MeasureUnit base, String toBase) {
        this.dimension = dimension;
        this.base = base;
        this.toBase = new BigDecimal(toBase);
    }

    /** By code only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
    @JsonCreator
    private static MeasureUnit fromJson(String code) {
        return valueOf(code);
    }

    public Dimension dimension() {
        return dimension;
    }

    public MeasureUnit base() {
        return base;
    }

    /** How many base units one of this unit is. */
    public BigDecimal toBase() {
        return toBase;
    }

    public boolean isConvertibleTo(MeasureUnit other) {
        return base == other.base;
    }
}
