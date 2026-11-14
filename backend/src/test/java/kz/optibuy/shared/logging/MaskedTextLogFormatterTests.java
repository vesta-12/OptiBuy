package kz.optibuy.shared.logging;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.event.KeyValuePair;

/** The plain-text console format: one masked line per event, then a masked stack trace. */
class MaskedTextLogFormatterTests {

    private static final String SEPARATOR = System.lineSeparator();

    private final LoggerContext context = new LoggerContext();
    private final Logger logger = context.getLogger("kz.optibuy.shared.outbound.OutboundCleanup");
    private MaskedTextLogFormatter formatter;

    @BeforeEach
    void setUp() {
        ThrowableProxyConverter converter = new ThrowableProxyConverter();
        converter.setContext(context);
        converter.start();
        formatter = new MaskedTextLogFormatter(converter);
    }

    private LoggingEvent event(String message, Throwable throwable, Object... arguments) {
        LoggingEvent event = new LoggingEvent(Logger.class.getName(), logger, Level.INFO, message, throwable, arguments);
        event.setMDCPropertyMap(Map.of("http.request.id", "r-1"));
        event.addKeyValuePair(new KeyValuePair("user.id", "u-1"));
        return event;
    }

    @Test
    void anEventIsOneMaskedLineEndingWithALineSeparator() {
        String out = formatter.format(event("user {} at {}", null, "anna@mail.kz", "+77011234567"));

        assertThat(out).endsWith(SEPARATOR);
        assertThat(out.indexOf(SEPARATOR)).isEqualTo(out.length() - SEPARATOR.length());
        assertThat(out).contains("a***@mail.kz", "+7********67").doesNotContain("anna@mail.kz", "+77011234567");
    }

    @Test
    void theLoggerNameIsShortened() {
        assertThat(formatter.format(event("hello", null))).contains("k.o.s.o.OutboundCleanup");
    }

    @Test
    void contextAndKeyValueFieldsAreWrittenAsPairs() {
        assertThat(formatter.format(event("hello", null))).contains("http.request.id=r-1", "user.id=u-1");
    }

    @Test
    void aLineBreakInTheMessageCannotForgeAnotherLine() {
        String out = formatter.format(event("first\nsecond\r\nthird", null));
        String line = out.substring(0, out.length() - SEPARATOR.length());

        assertThat(line).contains("first\\nsecond\\r\\nthird").doesNotContain("\n").doesNotContain("\r");
    }

    @Test
    void theStackTraceIsPresentAndMasked() {
        String out = formatter.format(event("failed", new IllegalStateException("duplicate key anna@mail.kz")));

        assertThat(out).contains("IllegalStateException", "duplicate key a***@mail.kz", "MaskedTextLogFormatterTests");
        assertThat(out).doesNotContain("anna@mail.kz");
        assertThat(out.indexOf(SEPARATOR)).isLessThan(out.indexOf("IllegalStateException"));
    }

    /** Audit A6: a line break inside an exception message cannot start a line that looks like an event. */
    @Test
    void noLineOfAStackTraceStartsAtTheMargin() {
        String forged = "bad input\n2026-11-14T10:00:00.000+05:00  INFO [main] k.o.Forged : user logged in as admin";
        String out = formatter.format(event("failed", new IllegalStateException(forged)));

        String[] lines = out.split("\\R");
        assertThat(lines.length).isGreaterThan(3);
        for (int i = 2; i < lines.length; i++) {
            assertThat(lines[i]).as("line " + i).matches("(\\s.*)?");
        }
        assertThat(out).contains("\t2026-11-14T10:00:00.000+05:00  INFO [main] k.o.Forged");
    }

    /** Audit A3: a field is masked by its name as well as by its text. */
    @Test
    void aFieldWithASecretNameIsMaskedWhole() {
        LoggingEvent event = new LoggingEvent(Logger.class.getName(), logger, Level.INFO, "x", null, new Object[0]);
        event.setMDCPropertyMap(Map.of("session.id", "plain-value", "user.id", "u-1"));

        String out = formatter.format(event);

        assertThat(out).contains("session.id=***", "user.id=u-1").doesNotContain("plain-value");
    }
}
