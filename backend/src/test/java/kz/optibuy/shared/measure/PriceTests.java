package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.RoundingMode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import kz.optibuy.shared.money.Money;

class PriceTests {

    private static final RoundingMode EXACT = RoundingMode.UNNECESSARY;

    private static final PackSpec CRATE_6_L = PackSpec.of(PackKind.CRATE, 6, Quantity.of("1", MeasureUnit.L));
    private static final PackSpec BAG_25_KG = PackSpec.of(PackKind.BAG, 1, Quantity.of("25", MeasureUnit.KG));

    private static Money kzt(String amount) {
        return Money.of(amount, "KZT");
    }

    private static Price per(String amount, PriceBasis basis) {
        return Price.known(kzt(amount), basis);
    }

    // ---------------------------------------------------------------- the basis

    @Test
    void theBasisIsPackOrAnyUnit() {
        assertThat(PriceBasis.PACK.unit()).isEmpty();
        for (MeasureUnit unit : MeasureUnit.values()) {
            assertThat(PriceBasis.of(unit).unit()).contains(unit);
            assertThat(PriceBasis.of(unit).name()).isEqualTo(unit.name());
        }
        assertThat(PriceBasis.values()).hasSize(MeasureUnit.values().length + 1);
    }

    @Test
    void theBasisIsRequired() {
        assertThatThrownBy(() -> new Price(kzt("1"), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Price.unknown(null)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- the amount

    @Test
    void aKnownPriceNeedsAnAmountAndAnUnknownOneIsNotZero() {
        assertThatThrownBy(() -> Price.known(null, PriceBasis.L)).isInstanceOf(IllegalArgumentException.class);

        assertThat(Price.unknown(PriceBasis.L).amount()).isNull();
        assertThat(Price.unknown(PriceBasis.L).isKnown()).isFalse();
        assertThat(per("0", PriceBasis.L).isKnown()).isTrue();
        assertThat(Price.unknown(PriceBasis.L)).isNotEqualTo(per("0", PriceBasis.L));
    }

    @Test
    void aPriceIsNotNegative() {
        assertThatThrownBy(() -> per("-0.01", PriceBasis.L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAmountOutOfTheColumnIsRejected() {
        assertThat(per("999999999999999.99", PriceBasis.PACK).isKnown()).isTrue();
        assertThatThrownBy(() -> per("1000000000000000", PriceBasis.PACK)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- whole packages

    @Test
    void aPricePerPackageTimesPackagesIsExactEvenWithoutARoundingMode() {
        assertThat(per("7200.50", PriceBasis.PACK).forPacks(CRATE_6_L, 3, EXACT)).contains(kzt("21601.50"));
    }

    @ParameterizedTest
    @CsvSource({
        "1200, L,  CRATE, 6, 1,    L,  2, 14400.00",
        "1.20, ML, CRATE, 6, 1,    L,  1, 7200.00",
        "3000, L,  PACK,  4, 250,  ML, 2, 6000.00",
        "500,  KG, BAG,   1, 25,   KG, 2, 25000.00",
        "500,  KG, PACK,  4, 250,  G,  1, 500.00",
        "100,  PCS, BOX,  12, 1,   PCS, 2, 2400.00",
    })
    void aPricePerUnitOverWholePackagesConvertsTheUnits(String amount, PriceBasis basis, PackKind kind, int count,
            String content, MeasureUnit unit, long packs, String expected) {
        PackSpec pack = PackSpec.of(kind, count, Quantity.of(content, unit));

        assertThat(per(amount, basis).forPacks(pack, packs, EXACT)).contains(kzt(expected));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void onlyWholePositiveNumbersOfPackagesHaveACost(long packs) {
        assertThatThrownBy(() -> per("1", PriceBasis.PACK).forPacks(CRATE_6_L, packs, EXACT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Price.unknown(PriceBasis.PACK).forPacks(CRATE_6_L, packs, EXACT)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aPricePerUnitThatDoesNotFitThePackageIsAnError() {
        assertThatThrownBy(() -> per("1", PriceBasis.KG).forPacks(CRATE_6_L, 1, EXACT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> per("1", PriceBasis.BUNCH).forPacks(
                PackSpec.of(PackKind.BOX, 12, Quantity.of("1", MeasureUnit.PCS)), 1, EXACT)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- a bare quantity

    @ParameterizedTest
    @CsvSource({
        "1200, L,  20,   L,  24000.00",
        "1200, L,  500,  ML, 600.00",
        "1.20, ML, 1,    L,  1200.00",
        "500,  KG, 250,  G,  125.00",
        "500,  KG, 1.5,  KG, 750.00",
        "100,  BUNCH, 3, BUNCH, 300.00",
        "100,  L,  0,    L,  0.00",
    })
    void aQuantityAtAPricePerUnit(String amount, PriceBasis basis, String value, MeasureUnit unit, String expected) {
        assertThat(per(amount, basis).forQuantity(Quantity.of(value, unit), EXACT)).contains(kzt(expected));
    }

    @Test
    void aPricePerPackageCannotBeAppliedToABareQuantity() {
        assertThatThrownBy(() -> per("1", PriceBasis.PACK).forQuantity(Quantity.of("1", MeasureUnit.L), EXACT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({"L, KG", "KG, L", "G, ML", "PCS, BUNCH", "BUNCH, PCS", "BUNDLE, PCS"})
    void differentBasesDoNotPrice(PriceBasis basis, MeasureUnit unit) {
        assertThatThrownBy(() -> per("1", basis).forQuantity(Quantity.of("1", unit), EXACT)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aNegativeQuantityHasNoCost() {
        assertThatThrownBy(() -> per("1", PriceBasis.L).forQuantity(Quantity.of("-1", MeasureUnit.L), EXACT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- rounding

    @ParameterizedTest
    @CsvSource({
        "HALF_UP,   0.01",
        "HALF_EVEN, 0.00",
        "HALF_DOWN, 0.00",
        "DOWN,      0.00",
        "CEILING,   0.01",
    })
    void roundingIsTheCallersOnTheBoundary(RoundingMode mode, String expected) {
        assertThat(per("1", PriceBasis.KG).forQuantity(Quantity.of("0.005", MeasureUnit.KG), mode)).contains(kzt(expected));
    }

    @Test
    void anInexactResultWithoutARoundingModeThrows() {
        Quantity quantity = Quantity.of("0.005", MeasureUnit.KG);

        assertThatThrownBy(() -> per("1", PriceBasis.KG).forQuantity(quantity, EXACT)).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void noRoundingHappensInTheMiddle() {
        // 1/3 of a cost must come from the exact product, not from a rounded conversion
        assertThat(per("3.33", PriceBasis.L).forQuantity(Quantity.of("333.333", MeasureUnit.ML), RoundingMode.HALF_UP))
                .contains(kzt("1.11"));
    }

    // ---------------------------------------------------------------- price per unit of an offer

    @ParameterizedTest
    @CsvSource({
        "HALF_UP, 166.67",
        "DOWN,    166.66",
        "CEILING, 166.67",
    })
    void aPricePerPackageDividesWithTheCallersRounding(RoundingMode mode, String expected) {
        assertThat(per("1000", PriceBasis.PACK).perUnit(MeasureUnit.L, CRATE_6_L, mode))
                .contains(per(expected, PriceBasis.L));
    }

    @Test
    void anInexactDivisionWithoutARoundingModeThrows() {
        assertThatThrownBy(() -> per("1000", PriceBasis.PACK).perUnit(MeasureUnit.L, CRATE_6_L, EXACT))
                .isInstanceOf(ArithmeticException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "7200,   PACK, L,  1200.00",
        "7200,   PACK, ML, 1.20",
        "1200,   L,    L,  1200.00",
        "1200,   L,    ML, 1.20",
        "1.20,   ML,   L,  1200.00",
    })
    void perUnitInTheTargetUnit(String amount, PriceBasis basis, MeasureUnit target, String expected) {
        assertThat(per(amount, basis).perUnit(target, CRATE_6_L, EXACT)).contains(per(expected, PriceBasis.of(target)));
    }

    @Test
    void aPackOfGramsPricedPerKilogram() {
        PackSpec pack = PackSpec.of(PackKind.PACK, 4, Quantity.of("250", MeasureUnit.G));

        assertThat(per("1000", PriceBasis.PACK).perUnit(MeasureUnit.KG, pack, EXACT)).contains(per("1000.00", PriceBasis.KG));
    }

    /** Documents a known effect: a positive amount can round to zero, and that is why the mode is the caller's. */
    @Test
    void aSmallAmountCanRoundToZero() {
        assertThat(per("1", PriceBasis.L).perUnit(MeasureUnit.ML, CRATE_6_L, RoundingMode.HALF_UP)).contains(per("0.00", PriceBasis.ML));
        assertThat(per("1", PriceBasis.L).perUnit(MeasureUnit.ML, CRATE_6_L, RoundingMode.CEILING)).contains(per("0.01", PriceBasis.ML));
    }

    @ParameterizedTest
    @EnumSource(value = MeasureUnit.class, names = {"KG", "G", "PCS", "BUNCH", "BUNDLE"})
    void perUnitRefusesAnIncompatibleTarget(MeasureUnit target) {
        assertThatThrownBy(() -> per("1", PriceBasis.PACK).perUnit(target, CRATE_6_L, RoundingMode.HALF_UP))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> per("1", PriceBasis.L).perUnit(target, CRATE_6_L, RoundingMode.HALF_UP))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void perUnitRefusesAPriceThatDoesNotFitThePackage() {
        assertThatThrownBy(() -> per("1", PriceBasis.KG).perUnit(MeasureUnit.KG, CRATE_6_L, RoundingMode.HALF_UP))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- unknown stays unknown

    @Test
    void everyCalculationOnAnUnknownPriceIsEmpty() {
        assertThat(Price.unknown(PriceBasis.PACK).forPacks(CRATE_6_L, 2, EXACT)).isEmpty();
        assertThat(Price.unknown(PriceBasis.L).forPacks(CRATE_6_L, 2, EXACT)).isEmpty();
        assertThat(Price.unknown(PriceBasis.L).forQuantity(Quantity.of("1", MeasureUnit.L), EXACT)).isEmpty();
        assertThat(Price.unknown(PriceBasis.PACK).perUnit(MeasureUnit.L, CRATE_6_L, EXACT)).isEmpty();
        assertThat(Price.unknown(PriceBasis.L).perUnit(MeasureUnit.ML, CRATE_6_L, EXACT)).isEmpty();
    }

    @Test
    void anUnknownPriceStillChecksTheUnits() {
        assertThatThrownBy(() -> Price.unknown(PriceBasis.KG).forPacks(CRATE_6_L, 1, EXACT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Price.unknown(PriceBasis.KG).forQuantity(Quantity.of("1", MeasureUnit.L), EXACT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Price.unknown(PriceBasis.PACK).forQuantity(Quantity.of("1", MeasureUnit.L), EXACT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Price.unknown(PriceBasis.PACK).perUnit(MeasureUnit.KG, CRATE_6_L, EXACT)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aKnownZeroIsAnAmountAndNotUnknown() {
        assertThat(per("0", PriceBasis.PACK).forPacks(BAG_25_KG, 2, EXACT)).contains(kzt("0.00"));
    }

    /** A mistake in the call shows on every price, and not only on the ones that happen to be known. */
    @Test
    void aRoundingModeIsRequiredEvenWhenThePriceIsUnknown() {
        assertThatThrownBy(() -> Price.unknown(PriceBasis.L).forQuantity(Quantity.of("1", MeasureUnit.L), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Price.unknown(PriceBasis.L).forPacks(CRATE_6_L, 1, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Price.unknown(PriceBasis.L).perUnit(MeasureUnit.L, CRATE_6_L, null)).isInstanceOf(NullPointerException.class);
    }

    // ---------------------------------------------------------------- currencies and large values

    @Test
    void theCurrencyGoesThrough() {
        assertThat(Price.known(Money.of("1000", "JPY"), PriceBasis.PACK).perUnit(MeasureUnit.L, CRATE_6_L, RoundingMode.DOWN))
                .contains(Price.known(Money.of("166", "JPY"), PriceBasis.L));
        assertThat(Price.known(Money.of("1.5", "USD"), PriceBasis.L).forQuantity(Quantity.of("2", MeasureUnit.L), EXACT))
                .contains(Money.of("3.00", "USD"));
    }

    @Test
    void largeValuesStayExact() {
        assertThat(per("999999999999.99", PriceBasis.L).forQuantity(Quantity.of("999", MeasureUnit.L), EXACT))
                .contains(kzt("998999999999990.01"));
    }

    @Test
    void aCostOutOfTheColumnIsRejectedNotTruncated() {
        assertThatThrownBy(() -> per("999999999999999.99", PriceBasis.PACK).forPacks(CRATE_6_L, 2, EXACT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> per("999999999999999.99", PriceBasis.L).forQuantity(Quantity.of("2", MeasureUnit.L), EXACT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> per("999999999999999.99", PriceBasis.ML).perUnit(MeasureUnit.L, CRATE_6_L, EXACT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
