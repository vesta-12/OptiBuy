package kz.optibuy.analytics.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.MonthDay;

import org.junit.jupiter.api.Test;

/** D-40: the year of a cafe opens when it is nearly over, on 1 December by default. */
class CafeInsightsYearTests {

    private static final MonthDay DECEMBER = MonthDay.of(12, 1);

    @Test
    void beforeTheFirstOfDecemberTheNewestOpenYearIsThePreviousOne() {
        assertThat(CafeInsights.newestOpenYear(LocalDate.of(2026, 1, 1), DECEMBER)).isEqualTo(2025);
        assertThat(CafeInsights.newestOpenYear(LocalDate.of(2026, 11, 30), DECEMBER)).isEqualTo(2025);
    }

    @Test
    void fromTheFirstOfDecemberTheCurrentYearIsOpen() {
        assertThat(CafeInsights.newestOpenYear(LocalDate.of(2026, 12, 1), DECEMBER)).isEqualTo(2026);
        assertThat(CafeInsights.newestOpenYear(LocalDate.of(2026, 12, 31), DECEMBER)).isEqualTo(2026);
    }

    @Test
    void theDayOfOpeningIsTheFirstOfDecemberUnlessConfigured() {
        assertThat(properties(null).yearOpensOn()).isEqualTo(DECEMBER);
        assertThat(properties(" 12-15 ").yearOpensOn()).isEqualTo(MonthDay.of(12, 15));
        assertThatThrownBy(() -> properties("1 December")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ANALYTICS_YEAR_OPENS");
        assertThatThrownBy(() -> properties("13-01")).isInstanceOf(IllegalArgumentException.class);
    }

    private static AnalyticsProperties properties(String yearOpens) {
        return new AnalyticsProperties(null, null, null, null, yearOpens);
    }
}
