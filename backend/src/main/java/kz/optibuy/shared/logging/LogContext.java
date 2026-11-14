package kz.optibuy.shared.logging;

import java.util.HashMap;
import java.util.Map;

import org.slf4j.MDC;

/**
 * Fields of the log lines written by one unit of work outside a request: a background job, one message of the
 * outbound queue. The fields are put for the duration of a {@code try} block and the previous values come back
 * afterwards, so nested scopes and pooled threads do not leak fields into each other.
 * <pre>{@code
 * try (LogContext.Scope ignored = LogContext.job("outbound-worker")) { ... }
 * }</pre>
 * Values must not be personal data; they are masked anyway ({@link LogMasking}).
 */
public final class LogContext {

    /** Name of the background job, e.g. {@code outbound-worker}, {@code idempotency-cleanup}. */
    public static final String JOB = "optibuy.job";
    /** The internal id of the signed-in user; never the e-mail or phone. */
    public static final String USER_ID = "user.id";

    private LogContext() {
    }

    public static Scope job(String name) {
        return with(JOB, name);
    }

    /** Puts one field; {@code null} removes it for the scope. */
    public static Scope with(String key, String value) {
        return with(Map.of(key, value == null ? "" : value));
    }

    /** Puts several fields; an empty value removes the field for the scope. */
    public static Scope with(Map<String, String> fields) {
        Map<String, String> previous = new HashMap<>();
        for (Map.Entry<String, String> field : fields.entrySet()) {
            previous.put(field.getKey(), MDC.get(field.getKey()));
            if (field.getValue() == null || field.getValue().isEmpty()) {
                MDC.remove(field.getKey());
            } else {
                MDC.put(field.getKey(), field.getValue());
            }
        }
        return new Scope(previous);
    }

    /** Restores the fields as they were before the scope opened. */
    public static final class Scope implements AutoCloseable {

        private final Map<String, String> previous;

        private Scope(Map<String, String> previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            for (Map.Entry<String, String> field : previous.entrySet()) {
                if (field.getValue() == null) {
                    MDC.remove(field.getKey());
                } else {
                    MDC.put(field.getKey(), field.getValue());
                }
            }
        }
    }
}
