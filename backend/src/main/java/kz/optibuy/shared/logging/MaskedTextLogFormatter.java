package kz.optibuy.shared.logging;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;

import ch.qos.logback.classic.pattern.ThrowableProxyConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.logging.structured.StructuredLogFormatter;

/**
 * Plain text for a developer's console ({@code LOG_FORMAT=kz.optibuy.shared.logging.MaskedTextLogFormatter}), with
 * the same masking as the JSON format: Spring Boot's own text pattern would print the message unmasked. One line per
 * event, then the stack trace if there is one:
 * <pre>
 * 2026-11-14T10:15:30.123+05:00  INFO [main] k.o.s.o.OutboundCleanup : message  http.request.id=… user.id=…
 * </pre>
 * Line breaks inside the message are written as {@code \n}, so a value cannot forge a line of its own.
 */
public final class MaskedTextLogFormatter implements StructuredLogFormatter<ILoggingEvent> {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
            .withZone(ZoneId.systemDefault());

    private final ThrowableProxyConverter throwables;

    public MaskedTextLogFormatter(ThrowableProxyConverter throwables) {
        this.throwables = throwables;
    }

    @Override
    public String format(ILoggingEvent event) {
        StringBuilder line = new StringBuilder(256)
                .append(TIME.format(Instant.ofEpochMilli(event.getTimeStamp())))
                .append(' ').append(String.format("%5s", event.getLevel()))
                .append(" [").append(oneLine(event.getThreadName())).append("] ")
                .append(shortName(event.getLoggerName())).append(" : ")
                .append(oneLine(LogMasking.mask(event.getFormattedMessage())));
        Map<String, String> fields = new TreeMap<>(event.getMDCPropertyMap());
        if (event.getKeyValuePairs() != null) {
            for (KeyValuePair pair : event.getKeyValuePairs()) {
                fields.put(pair.key, String.valueOf(pair.value));
            }
        }
        fields.forEach((key, value) -> line.append("  ").append(oneLine(key)).append('=')
                .append(oneLine(String.valueOf(LogMasking.maskField(key, value)))));
        line.append(System.lineSeparator());
        if (event.getThrowableProxy() != null) {
            line.append(indented(LogMasking.mask(throwables.convert(event))));
        }
        return line.toString();
    }

    /**
     * Every line of a stack trace after the first starts with whitespace (audit A6): a line break inside an exception
     * message, perhaps the client's text, cannot start a line that looks like an event of its own.
     */
    private static String indented(String stackTrace) {
        String[] lines = stackTrace.replace("\r", "\\r").split("\n", -1);
        StringBuilder out = new StringBuilder(stackTrace.length() + 16);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
                if (!lines[i].isEmpty() && !Character.isWhitespace(lines[i].charAt(0))) {
                    out.append('\t');
                }
            }
            out.append(lines[i]);
        }
        return out.toString();
    }

    private static String oneLine(String text) {
        return text == null ? "" : text.replace("\r", "\\r").replace("\n", "\\n");
    }

    /** {@code kz.optibuy.shared.outbound.OutboundCleanup} → {@code k.o.s.o.OutboundCleanup}. */
    private static String shortName(String logger) {
        String[] parts = logger.split("\\.");
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < parts.length - 1; i++) {
            name.append(parts[i].isEmpty() ? "" : parts[i].substring(0, 1)).append('.');
        }
        return name.append(parts[parts.length - 1]).toString();
    }
}
