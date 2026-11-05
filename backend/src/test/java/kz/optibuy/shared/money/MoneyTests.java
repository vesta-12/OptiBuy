package kz.optibuy.shared.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.json.JsonMapper;

class MoneyTests {

    @Test
    void scaleIsNormalizedToTheFractionDigitsOfTheCurrency() {
        assertThat(Money.of("10", "KZT").amount()).isEqualByComparingTo("10").hasScaleOf(2);
        assertThat(Money.of("10.5", "KZT").amount().toPlainString()).isEqualTo("10.50");
        assertThat(Money.of(new BigDecimal("10.000"), "KZT").amount().toPlainString()).isEqualTo("10.00");
        assertThat(Money.of("1500", "JPY").amount().toPlainString()).isEqualTo("1500");
        assertThat(Money.of("1.5", "KWD").amount().toPlainString()).isEqualTo("1.500");
        assertThat(Money.zero("KZT").amount().toPlainString()).isEqualTo("0.00");
    }

    @Test
    void sameValueIsEqualWhateverTheInputScale() {
        assertThat(Money.of("10", "KZT")).isEqualTo(Money.of("10.00", "KZT")).hasSameHashCodeAs(Money.of("10.0", "KZT"));
        assertThat(Money.of("10", "KZT")).isNotEqualTo(Money.of("10", "USD"));
    }

    @Test
    void valueThatWouldNeedRoundingIsRejected() {
        assertThatThrownBy(() -> Money.of("10.001", "KZT"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("round it explicitly");
        assertThatThrownBy(() -> Money.of("1.5", "JPY")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void roundingIsExplicitAndHalfUp() {
        assertThat(Money.ofRounded(new BigDecimal("10.005"), "KZT").amount().toPlainString()).isEqualTo("10.01");
        assertThat(Money.ofRounded(new BigDecimal("10.004"), "KZT").amount().toPlainString()).isEqualTo("10.00");
        assertThat(Money.ofRounded(new BigDecimal("-10.005"), "KZT").amount().toPlainString()).isEqualTo("-10.01");
        assertThat(Money.of("33.33", "KZT").multiply(new BigDecimal("0.1"), RoundingMode.HALF_UP).amount()
                .toPlainString()).isEqualTo("3.33");
        assertThat(Money.of("33.35", "KZT").multiply(new BigDecimal("0.1"), RoundingMode.HALF_UP).amount()
                .toPlainString()).isEqualTo("3.34");
        assertThat(Money.of("33.35", "KZT").multiply(new BigDecimal("0.1"), RoundingMode.DOWN).amount()
                .toPlainString()).isEqualTo("3.33");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"kzt", "KZ", "KZTT", "ABC", "XXX", "XAU", " KZT"})
    void invalidCurrencyIsRejected(String currency) {
        assertThatThrownBy(() -> Money.of(BigDecimal.ONE, currency)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nullAmountIsRejected() {
        assertThatThrownBy(() -> Money.of((BigDecimal) null, "KZT")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void arithmeticWorksWithinOneCurrency() {
        Money price = Money.of("1250.50", "KZT");

        assertThat(price.add(Money.of("0.50", "KZT"))).isEqualTo(Money.of("1251", "KZT"));
        assertThat(price.subtract(Money.of("1250.50", "KZT"))).isEqualTo(Money.zero("KZT"));
        assertThat(price.negate()).isEqualTo(Money.of("-1250.50", "KZT"));
        assertThat(price.multiply(3)).isEqualTo(Money.of("3751.50", "KZT"));
        assertThat(price.multiply(0)).isEqualTo(Money.zero("KZT"));
    }

    @Test
    void arithmeticAndComparisonBetweenCurrenciesAreRefused() {
        Money tenge = Money.of("100", "KZT");
        Money dollars = Money.of("100", "USD");

        assertThatThrownBy(() -> tenge.add(dollars)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("KZT").hasMessageContaining("USD");
        assertThatThrownBy(() -> tenge.subtract(dollars)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tenge.compareTo(dollars)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void comparisonAndSignHelpers() {
        assertThat(Money.of("2", "KZT")).isGreaterThan(Money.of("1.99", "KZT"));
        assertThat(Money.of("2", "KZT")).isEqualByComparingTo(Money.of("2.00", "KZT"));
        assertThat(Money.zero("KZT").isZero()).isTrue();
        assertThat(Money.of("-0.01", "KZT").isNegative()).isTrue();
        assertThat(Money.of("0.01", "KZT").isPositive()).isTrue();
    }

    @Test
    void anAmountOutOfTheColumnIsRejected() {
        assertThat(Money.of("999999999999999.99", "KZT").amount().toPlainString()).isEqualTo("999999999999999.99");
        assertThatThrownBy(() -> Money.of("1000000000000000", "KZT")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.of("-1000000000000000", "KZT")).isInstanceOf(IllegalArgumentException.class);

        Money largest = Money.of("999999999999999.99", "KZT");
        assertThatThrownBy(() -> largest.add(Money.of("1", "KZT"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> largest.multiply(2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> largest.multiply(new BigDecimal("1.1"), RoundingMode.HALF_UP)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Money.ofRounded(new BigDecimal("1000000000000000.5"), "KZT")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1E+3", "1e3", " 1", "+1", ".5", "abc", ""})
    void onlyAPlainDecimalIsReadFromText(String text) {
        assertThatThrownBy(() -> Money.of(text, "KZT")).isInstanceOf(IllegalArgumentException.class);
    }

    /** These gave an OutOfMemoryError or took half a minute. */
    @ParameterizedTest
    @ValueSource(strings = {"1E+2147483647", "-1E+2147483647", "1E-2147483647", "1E+1000000000", "1E+100000000", "1E-100000000"})
    void hugeExponentsAreRefusedQuickly(String value) {
        BigDecimal huge = new BigDecimal(value);

        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertThatThrownBy(() -> Money.of(huge, "KZT")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Money.ofRounded(huge, "KZT")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Money.of("1", "KZT").multiply(huge, RoundingMode.HALF_UP)).isInstanceOf(Exception.class);
        });
    }

    /** Zeros after the point do not count as digits to round. */
    @Test
    void aFactorWithManyTrailingZerosIsJustThatNumber() {
        BigDecimal one = new BigDecimal("1." + "0".repeat(200));

        assertThat(Money.of("10", "KZT").multiply(one, RoundingMode.UNNECESSARY)).isEqualTo(Money.of("10", "KZT"));
        assertThat(Money.ofRounded(one, "KZT")).isEqualTo(Money.of("1", "KZT"));
    }

    @Test
    void zeroInAnyFormIsPlainZero() {
        assertThat(Money.of(new BigDecimal("0E+2147483647"), "KZT")).isEqualTo(Money.zero("KZT"));
        assertThat(Money.of(new BigDecimal("0E-2147483647"), "KZT")).isEqualTo(Money.zero("KZT"));
        assertThat(Money.of(new BigDecimal("-0.00"), "KZT").isNegative()).isFalse();
        assertThat(Money.zero("KZT").multiply(new BigDecimal("1E+1000000"), RoundingMode.HALF_UP)).isEqualTo(Money.zero("KZT"));
    }

    @Test
    void toStringIsReadable() {
        assertThat(Money.of("1250", "KZT")).hasToString("1250.00 KZT");
    }

    @Test
    void amountTravelsAsJsonStringSoNoClientTurnsItIntoAFloat() {
        JsonMapper json = JsonMapper.builder().build();

        String written = json.writeValueAsString(Money.of("1250.5", "KZT"));
        assertThat(written).isEqualTo("{\"amount\":\"1250.50\",\"currency\":\"KZT\"}");

        Money read = json.readValue("{\"amount\":\"99.9\",\"currency\":\"KZT\"}", Money.class);
        assertThat(read).isEqualTo(Money.of("99.90", "KZT"));
    }
}
