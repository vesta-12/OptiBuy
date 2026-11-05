package kz.optibuy.shared.measure;

import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonCreator;

/** What a price is for: a whole package or a unit. On the wire this is {@code 'PACK' | MeasureUnit}. */
public enum PriceBasis {

    PACK(null),
    L(MeasureUnit.L),
    ML(MeasureUnit.ML),
    KG(MeasureUnit.KG),
    G(MeasureUnit.G),
    PCS(MeasureUnit.PCS),
    BUNCH(MeasureUnit.BUNCH),
    BUNDLE(MeasureUnit.BUNDLE);

    private final MeasureUnit unit;

    PriceBasis(MeasureUnit unit) {
        this.unit = unit;
    }

    public static PriceBasis of(MeasureUnit unit) {
        return valueOf(unit.name());
    }

    /** By code only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
    @JsonCreator
    private static PriceBasis fromJson(String code) {
        return valueOf(code);
    }

    /** Empty for {@link #PACK}. */
    public Optional<MeasureUnit> unit() {
        return Optional.ofNullable(unit);
    }
}
