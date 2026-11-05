package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PackSpecTests {

    private static final Quantity ONE_LITRE = Quantity.of("1", MeasureUnit.L);

    @Test
    void theKindsAreTheContracts() {
        assertThat(EnumSet.allOf(PackKind.class)).extracting(Enum::name)
                .containsExactly("PIECE", "PACK", "BOX", "CRATE", "BAG", "BOTTLE", "CAN", "JAR", "BUNCH", "BUNDLE");
    }

    @ParameterizedTest(name = "{0} {1} x {2} {3} = {4}")
    @CsvSource({
        "CRATE,  6,  1,    L,     6",     // the two examples of the contract
        "BAG,    1,  25,   KG,    25",
        "BOX,    12, 1,    PCS,   12",
        "BOX,    1,  12,   PCS,   12",
        "CRATE,  6,  0.5,  L,     3",
        "PACK,   3,  0.33, L,     0.99",
        "PACK,   4,  250,  G,     1000",
        "BUNCH,  1,  1,    BUNCH, 1",
        "BUNDLE, 5,  1,    BUNDLE, 5",
    })
    void theTotalIsCountTimesContent(PackKind kind, int count, String content, MeasureUnit unit, String total) {
        assertThat(PackSpec.of(kind, count, Quantity.of(content, unit)).total()).isEqualTo(Quantity.of(total, unit));
    }

    @Test
    void theTotalOfSeveralPackages() {
        PackSpec crate = PackSpec.of(PackKind.CRATE, 6, ONE_LITRE);

        assertThat(crate.totalOf(1)).isEqualTo(Quantity.of("6", MeasureUnit.L));
        assertThat(crate.totalOf(4)).isEqualTo(Quantity.of("24", MeasureUnit.L));
    }

    @Test
    void theTotalStaysInTheUnitOfTheContent() {
        assertThat(PackSpec.of(PackKind.PACK, 4, Quantity.of("250", MeasureUnit.G)).total().unit()).isEqualTo(MeasureUnit.G);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void aPackageHoldsAtLeastOneItem(int count) {
        assertThatThrownBy(() -> PackSpec.of(PackKind.BOX, count, ONE_LITRE)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "0.000"})
    void aPackageHoldsAPositiveQuantity(String content) {
        assertThatThrownBy(() -> PackSpec.of(PackKind.BOX, 1, Quantity.of(content, MeasureUnit.L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void kindAndContentAreRequired() {
        assertThatThrownBy(() -> PackSpec.of(null, 1, ONE_LITRE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PackSpec.of(PackKind.BOX, 1, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void onlyWholePositiveNumbersOfPackages(long packs) {
        PackSpec crate = PackSpec.of(PackKind.CRATE, 6, ONE_LITRE);

        assertThatThrownBy(() -> crate.totalOf(packs)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aPackageTooBigForAQuantityCannotExist() {
        Quantity huge = Quantity.of("999999999999", MeasureUnit.L);

        assertThatThrownBy(() -> PackSpec.of(PackKind.BOX, 2, huge)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void tooManyPackagesAreRejectedNotWrappedAround() {
        PackSpec crate = PackSpec.of(PackKind.CRATE, 6, ONE_LITRE);

        assertThatThrownBy(() -> crate.totalOf(Long.MAX_VALUE)).isInstanceOf(IllegalArgumentException.class);
    }

    /** The label is for people. It says "6 x 1 L", the numbers say 2 x 1 L, and the numbers win. */
    @Test
    void nothingIsReadFromTheLabel() {
        PackSpec pack = new PackSpec(PackKind.CRATE, 2, ONE_LITRE, "ящик 6 × 1 л");

        assertThat(pack.total()).isEqualTo(Quantity.of("2", MeasureUnit.L));
        assertThat(pack.label()).isEqualTo("ящик 6 × 1 л");
    }

    @Test
    void anUnknownLabelIsNullNotBlank() {
        assertThat(PackSpec.of(PackKind.BOX, 1, ONE_LITRE).label()).isNull();
        assertThatThrownBy(() -> new PackSpec(PackKind.BOX, 1, ONE_LITRE, " ")).isInstanceOf(IllegalArgumentException.class);
    }

    /** The kind does not change what is inside: nothing turns pieces into weight or a bunch into pieces. */
    @Test
    void theKindSaysNothingAboutTheContent() {
        for (PackKind kind : PackKind.values()) {
            for (MeasureUnit unit : MeasureUnit.values()) {
                PackSpec pack = PackSpec.of(kind, 2, Quantity.of("3", unit));

                assertThat(pack.total()).isEqualTo(Quantity.of("6", unit));
            }
        }
    }

    @Test
    void aPackageOfPiecesHasNoWeightAndABunchHasNoPieces() {
        PackSpec pieces = PackSpec.of(PackKind.BOX, 12, Quantity.of("1", MeasureUnit.PCS));
        PackSpec bunch = PackSpec.of(PackKind.BUNCH, 1, Quantity.of("1", MeasureUnit.BUNCH));

        assertThatThrownBy(() -> pieces.total().to(MeasureUnit.KG)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> bunch.total().to(MeasureUnit.PCS)).isInstanceOf(IllegalArgumentException.class);
    }
}
