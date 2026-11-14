package kz.optibuy.shared.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

/** The MDC scopes of {@link LogContext} give back what they found. */
class LogContextTests {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void aScopePutsTheValueAndRemovesItOnClose() {
        try (LogContext.Scope ignored = LogContext.job("outbound-worker")) {
            assertThat(MDC.get(LogContext.JOB)).isEqualTo("outbound-worker");
        }

        assertThat(MDC.get(LogContext.JOB)).isNull();
    }

    @Test
    void aScopeRestoresThePreviousValue() {
        MDC.put(LogContext.USER_ID, "u-1");

        try (LogContext.Scope ignored = LogContext.with(LogContext.USER_ID, "u-2")) {
            assertThat(MDC.get(LogContext.USER_ID)).isEqualTo("u-2");
        }

        assertThat(MDC.get(LogContext.USER_ID)).isEqualTo("u-1");
    }

    @Test
    void nestedScopesUnwindOneByOne() {
        try (LogContext.Scope ignored = LogContext.job("outer")) {
            try (LogContext.Scope alsoIgnored = LogContext.job("inner")) {
                assertThat(MDC.get(LogContext.JOB)).isEqualTo("inner");
            }
            assertThat(MDC.get(LogContext.JOB)).isEqualTo("outer");
        }

        assertThat(MDC.get(LogContext.JOB)).isNull();
    }

    @Test
    void anEmptyValueRemovesTheKeyForTheScopeOnly() {
        MDC.put(LogContext.USER_ID, "u-1");

        try (LogContext.Scope ignored = LogContext.with(LogContext.USER_ID, "")) {
            assertThat(MDC.get(LogContext.USER_ID)).isNull();
        }

        assertThat(MDC.get(LogContext.USER_ID)).isEqualTo("u-1");
    }

    @Test
    void aNullValueRemovesTheKeyForTheScopeOnly() {
        MDC.put(LogContext.USER_ID, "u-1");

        try (LogContext.Scope ignored = LogContext.with(LogContext.USER_ID, null)) {
            assertThat(MDC.get(LogContext.USER_ID)).isNull();
        }

        assertThat(MDC.get(LogContext.USER_ID)).isEqualTo("u-1");
    }

    @Test
    void severalFieldsAreRestoredTogether() {
        MDC.put(LogContext.JOB, "before");

        try (LogContext.Scope ignored = LogContext.with(Map.of(LogContext.JOB, "during", LogContext.USER_ID, "u-9"))) {
            assertThat(MDC.get(LogContext.JOB)).isEqualTo("during");
            assertThat(MDC.get(LogContext.USER_ID)).isEqualTo("u-9");
        }

        assertThat(MDC.get(LogContext.JOB)).isEqualTo("before");
        assertThat(MDC.get(LogContext.USER_ID)).isNull();
    }
}
