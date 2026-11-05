package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class QuantityTests {

    private static Quantity q(String value, MeasureUnit unit) {
        return Quantity.of(value, unit);
    }

    // ---------------------------------------------------------------- values and equality

    @ParameterizedTest
    @CsvSource({
        "20,      20",
        "20.00,   20",
        "020,     20",
        "1.50,    1.5",
        "0.000001, 0.000001",
        "0,       0",
        "0.000,   0",
        "-0,      0",
        "-1.50,   -1.5",
        "999999999999.999999, 999999999999.999999",
    })
    void equalAmountsAreEqualObjects(String written, String normalized) {
        Quantity quantity = q(written, MeasureUnit.L);

        assertThat(quantity.value().toString()).isEqualTo(normalized);
        assertThat(quantity).isEqualTo(q(normalized, MeasureUnit.L));
        assertThat(quantity).hasSameHashCodeAs(q(normalized, MeasureUnit.L));
    }

    @Test
    void aBigDecimalInExponentFormIsNormalizedToo() {
        assertThat(new Quantity(new BigDecimal("1E+3"), MeasureUnit.G)).isEqualTo(q("1000", MeasureUnit.G));
        assertThat(new Quantity(new BigDecimal("1E+3"), MeasureUnit.G).value().toString()).isEqualTo("1000");
    }

    @Test
    void theSameAmountInAnotherUnitIsNotAnEqualObjectButIsTheSameAmount() {
        assertThat(q("1", MeasureUnit.KG)).isNotEqualTo(q("1000", MeasureUnit.G));
        assertThat(q("1", MeasureUnit.KG).isSameAmountAs(q("1000", MeasureUnit.G))).isTrue();
    }

    @Test
    void theUnitIsPartOfEquality() {
        assertThat(q("1", MeasureUnit.PCS)).isNotEqualTo(q("1", MeasureUnit.BUNCH));
    }

    @Test
    void readableForLogs() {
        assertThat(q("1.50", MeasureUnit.L)).hasToString("1.5 L");
        assertThat(q("1000", MeasureUnit.G)).hasToString("1000 G");
    }

    // ---------------------------------------------------------------- what is rejected

    @Test
    void valueAndUnitAreRequired() {
        assertThatThrownBy(() -> new Quantity(null, MeasureUnit.L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Quantity(BigDecimal.ONE, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", " 1", "1 ", "+1", ".5", "5.", "1e3", "1E+3", "1,5", "NaN", "Infinity", "0x10", "١٢", "--1", "1.2.3", "1_000"})
    void onlyAPlainDecimalIsReadFromText(String text) {
        assertThatThrownBy(() -> q(text, MeasureUnit.L)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1000000000000", "-1000000000000", "0.0000001", "1.0000001", "999999999999.9999999"})
    void valuesOutOfTheLimitsAreRejectedNotRounded(String value) {
        assertThatThrownBy(() -> q(value, MeasureUnit.L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void trailingZerosDoNotCountAgainstTheLimits() {
        assertThat(q("1.000000000", MeasureUnit.L)).isEqualTo(q("1", MeasureUnit.L));
    }

    @Test
    void aTextOfAnyLengthIsRefusedAtOnce() {
        String huge = "1".repeat(5_000_000);
        Assertions.assertThatThrownBy(() -> q(huge, MeasureUnit.L)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining(huge);
    }

    /** A BigDecimal built elsewhere must not make us spell out a million digits. */
    @ParameterizedTest
    @ValueSource(strings = {"1E+1000000", "-1E+1000000", "1E-1000000", "1E+2147483647"})
    void hugeExponentsAreRefusedQuickly(String value) {
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                assertThatThrownBy(() -> new Quantity(new BigDecimal(value), MeasureUnit.L))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    // ---------------------------------------------------------------- conversion

    @ParameterizedTest
    @CsvSource({
        "1,        KG, 1000,     G",
        "1000,     G,  1,        KG",
        "1,        L,  1000,     ML",
        "1000,     ML, 1,        L",
        "1500,     ML, 1.5,      L",
        "0.001,    L,  1,        ML",
        "0.25,     KG, 250,      G",
        "1,        G,  0.001,    KG",
        "0.001,    G,  0.000001, KG",
        "0,        G,  0,        KG",
        "-1,       KG, -1000,    G",
    })
    void conversionsAreExact(String value, MeasureUnit from, String expected, MeasureUnit to) {
        Quantity converted = q(value, from).to(to);

        assertThat(converted).isEqualTo(q(expected, to));
        assertThat(converted.to(from)).isEqualTo(q(value, from));
    }

    @Test
    void conversionToTheSameUnitIsIdentity() {
        Quantity quantity = q("1.5", MeasureUnit.BUNCH);

        assertThat(quantity.to(MeasureUnit.BUNCH)).isSameAs(quantity);
    }

    @ParameterizedTest
    @CsvSource({"L, KG", "KG, L", "ML, G", "G, ML", "PCS, BUNCH", "BUNCH, PCS", "BUNDLE, BUNCH", "PCS, L", "KG, PCS"})
    void differentBasesAreRejectedEverywhere(MeasureUnit first, MeasureUnit second) {
        Quantity a = q("1", first);
        Quantity b = q("1", second);

        assertThatThrownBy(() -> a.to(second)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> a.add(b)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> a.subtract(b)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> a.compareAmountTo(b)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> a.isSameAmountAs(b)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aConversionThatCannotBeExactIsRejectedNotRounded() {
        assertThatThrownBy(() -> q("0.000001", MeasureUnit.ML).to(MeasureUnit.L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aConversionOutOfTheLimitsIsRejected() {
        assertThatThrownBy(() -> q("999999999999", MeasureUnit.L).to(MeasureUnit.ML)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- arithmetic

    @Test
    void whatFloatsGetWrong() {
        assertThat(q("0.1", MeasureUnit.L).add(q("0.2", MeasureUnit.L))).isEqualTo(q("0.3", MeasureUnit.L));
        assertThat(q("1.1", MeasureUnit.KG).multiply(3)).isEqualTo(q("3.3", MeasureUnit.KG));
    }

    @Test
    void additionAcrossUnitsKeepsTheUnitOfTheLeftSide() {
        assertThat(q("1", MeasureUnit.L).add(q("500", MeasureUnit.ML))).isEqualTo(q("1.5", MeasureUnit.L));
        assertThat(q("500", MeasureUnit.ML).add(q("1", MeasureUnit.L))).isEqualTo(q("1500", MeasureUnit.ML));
    }

    @Test
    void aDifferenceCanBeZeroOrNegative() {
        Quantity purchased = q("24", MeasureUnit.L);
        Quantity needed = q("20", MeasureUnit.L);

        assertThat(purchased.subtract(needed)).isEqualTo(q("4", MeasureUnit.L));
        assertThat(needed.subtract(purchased)).isEqualTo(q("-4", MeasureUnit.L));
        assertThat(needed.subtract(q("20000", MeasureUnit.ML))).isEqualTo(q("0", MeasureUnit.L));
    }

    @Test
    void signIsReadable() {
        assertThat(q("1", MeasureUnit.L).isPositive()).isTrue();
        assertThat(q("-1", MeasureUnit.L).isNegative()).isTrue();
        assertThat(q("0", MeasureUnit.L).isZero()).isTrue();
        assertThat(q("0", MeasureUnit.L).isPositive()).isFalse();
    }

    @Test
    void comparisonWorksAcrossUnitsEvenWhenAConversionWouldNotFit() {
        assertThat(q("0.000001", MeasureUnit.ML).compareAmountTo(q("1", MeasureUnit.L))).isNegative();
        assertThat(q("1", MeasureUnit.L).compareAmountTo(q("0.000001", MeasureUnit.ML))).isPositive();
        assertThat(q("999999999999", MeasureUnit.L).compareAmountTo(q("1", MeasureUnit.ML))).isPositive();
    }

    @Test
    void resultsOutOfTheLimitsAreRejected() {
        Quantity largest = q("999999999999.999999", MeasureUnit.L);

        assertThatThrownBy(() -> largest.multiply(2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> largest.add(q("1", MeasureUnit.L))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> q("1", MeasureUnit.L).add(q("0.000001", MeasureUnit.ML))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void arithmeticDoesNotChangeTheOperands() {
        Quantity one = q("1", MeasureUnit.L);

        one.add(q("1", MeasureUnit.L));
        one.multiply(5);
        one.to(MeasureUnit.ML);

        assertThat(one).isEqualTo(q("1", MeasureUnit.L));
    }
}
