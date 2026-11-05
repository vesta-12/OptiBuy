package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class MeasureUnitTests {

    /** Written out by hand on purpose, so the matrix is not derived from the code it checks. */
    private static final Set<String> CONVERTIBLE = Set.of("L>ML", "ML>L", "KG>G", "G>KG");

    @Test
    void theCodesAreTheContractsAndNothingElse() {
        assertThat(EnumSet.allOf(MeasureUnit.class)).extracting(Enum::name)
                .containsExactly("L", "ML", "KG", "G", "PCS", "BUNCH", "BUNDLE");
    }

    @Test
    void everyPairOfUnitsIsEitherConvertibleOrNot() {
        for (MeasureUnit from : MeasureUnit.values()) {
            for (MeasureUnit to : MeasureUnit.values()) {
                boolean expected = from == to || CONVERTIBLE.contains(from + ">" + to);
                assertThat(from.isConvertibleTo(to)).as("%s to %s", from, to).isEqualTo(expected);
                Quantity one = new Quantity(BigDecimal.ONE, from);
                if (expected) {
                    assertThat(one.to(to).unit()).isEqualTo(to);
                } else {
                    assertThatThrownBy(() -> one.to(to)).as("%s to %s", from, to).isInstanceOf(IllegalArgumentException.class);
                }
            }
        }
    }

    @ParameterizedTest
    @CsvSource({
        "L,      VOLUME, L,      1",
        "ML,     VOLUME, L,      0.001",
        "KG,     MASS,   KG,     1",
        "G,      MASS,   KG,     0.001",
        "PCS,    COUNT,  PCS,    1",
        "BUNCH,  COUNT,  BUNCH,  1",
        "BUNDLE, COUNT,  BUNDLE, 1",
    })
    void dimensionBaseAndFactor(MeasureUnit unit, MeasureUnit.Dimension dimension, MeasureUnit base, BigDecimal toBase) {
        assertThat(unit.dimension()).isEqualTo(dimension);
        assertThat(unit.base()).isEqualTo(base);
        assertThat(unit.toBase()).isEqualTo(toBase);
    }

    /** The same dimension is not enough: this is what keeps a bunch from being a number of pieces. */
    @Test
    void countsShareADimensionButNotABase() {
        assertThat(MeasureUnit.PCS.dimension()).isEqualTo(MeasureUnit.BUNCH.dimension());
        assertThat(MeasureUnit.PCS.isConvertibleTo(MeasureUnit.BUNCH)).isFalse();
        assertThat(MeasureUnit.BUNCH.isConvertibleTo(MeasureUnit.BUNDLE)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(MeasureUnit.class)
    void everyBaseIsItsOwnBase(MeasureUnit unit) {
        assertThat(unit.base().base()).isEqualTo(unit.base());
        assertThat(unit.base().toBase()).isEqualTo(BigDecimal.ONE);
    }
}
