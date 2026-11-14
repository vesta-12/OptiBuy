package kz.optibuy.shared.logging;

import java.util.Collection;
import java.util.Map;

import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.json.WritableJson;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/**
 * Masks every value of a JSON log line ({@code logging.structured.json.customizer}): the message, the stack trace,
 * MDC fields and key-value pairs alike. A field whose name is sensitive ({@code password}, {@code session.id}) is
 * masked whole; any other non-numeric value by its text, also when it is not a string (audit A3). Names of fields
 * are not changed. Spring Boot creates this class itself while logging starts, before the application context
 * exists, so it has no dependencies.
 */
public final class MaskingJsonMembersCustomizer implements StructuredLoggingJsonMembersCustomizer<Object> {

    @Override
    public void customize(JsonWriter.Members<Object> members) {
        members.applyingValueProcessor(MaskingJsonMembersCustomizer::process);
    }

    private static Object process(JsonWriter.MemberPath path, Object value) {
        // containers are walked by the writer, which hands each of their values back here
        if (value instanceof Map<?, ?> || value instanceof Collection<?> || value instanceof WritableJson
                || (value != null && value.getClass().isArray())) {
            return value;
        }
        return LogMasking.maskField(path == null ? null : path.toUnescapedString(), value);
    }
}
