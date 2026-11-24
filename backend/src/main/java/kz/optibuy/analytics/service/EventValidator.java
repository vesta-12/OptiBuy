package kz.optibuy.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import kz.optibuy.analytics.persistence.AnalyticsStore.EventRow;

import tools.jackson.databind.JsonNode;

/**
 * The strict schema of one event of {@code docs/api/11-analytics.md}. An event is judged by itself: a wrong one is dropped and
 * the rest of the batch is kept. Nothing free is ever stored: names, steps and roles are from lists, {@code page} and {@code key}
 * have an alphabet, the numbers have a range, and a field that is not in the schema makes the event wrong (so a client cannot
 * smuggle a text, an e-mail or an id into the table by adding a field).
 * <p>
 * Two rules beyond the list of the contract, both about meaning: a {@code FUNNEL_STEP} names its {@code step}, and an
 * {@code ACTION}, a {@code TIMING} and a {@code CLIENT_ERROR} name their {@code key}. Without it the event says nothing.
 */
final class EventValidator {

    static final Set<String> NAMES = Set.of("PAGE_VIEW", "FUNNEL_STEP", "ACTION", "TIMING", "CLIENT_ERROR");
    static final Set<String> STEPS = Set.of("CATALOG_SEARCH", "PRODUCT_OPEN", "ADD_TO_CART", "CART_OPEN", "CHECKOUT_OPEN", "PLAN_CHOSEN",
            "CHECKOUT_DONE", "REQUEST_OPENED", "REQUEST_MARKED", "SOURCING_SEARCH", "SOURCING_WRITE");
    static final Set<String> ROLES = Set.of("CAFE", "SUPPLIER", "OPERATOR", "GUEST");
    static final Set<String> KEYED = Set.of("ACTION", "TIMING", "CLIENT_ERROR");
    private static final Set<String> FIELDS = Set.of("name", "at", "page", "role", "step", "key", "durationMs", "value");
    private static final Pattern PAGE = Pattern.compile("[a-z0-9/_\\[\\]-]{1,100}");
    private static final Pattern KEY = Pattern.compile("[A-Z0-9_]{1,40}");
    /**
     * A path segment that is a real id, not a template: only digits, or anything that looks like a UUID. The pattern of
     * {@code page} allows such characters, so a client that sent a real path would store object ids; it is refused.
     */
    private static final Pattern ID_SEGMENT = Pattern.compile("(?:^|/)(?:[0-9]+|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(?:/|$)");
    private static final long MAX_DURATION_MS = 3_600_000;
    private static final BigDecimal MAX_VALUE = BigDecimal.valueOf(1_000_000);

    private EventValidator() {
    }

    /** @return the row to store, or empty for an event that does not follow the schema */
    static Optional<EventRow> validate(JsonNode event) {
        if (event == null || !event.isObject()) {
            return Optional.empty();
        }
        for (Map.Entry<String, JsonNode> field : event.properties()) {
            if (!FIELDS.contains(field.getKey())) {
                return Optional.empty();
            }
        }
        String name = text(event, "name", false);
        String page = text(event, "page", false);
        String role = text(event, "role", false);
        String step = text(event, "step", true);
        String key = text(event, "key", true);
        if (name == null || !NAMES.contains(name) || page == null || !PAGE.matcher(page).matches() || ID_SEGMENT.matcher(page).find() || role == null
                || !ROLES.contains(role) || (event.hasNonNull("step") && (step == null || !STEPS.contains(step)))
                || (event.hasNonNull("key") && (key == null || !KEY.matcher(key).matches()))) {
            return Optional.empty();
        }
        if (("FUNNEL_STEP".equals(name) && step == null) || (KEYED.contains(name) && key == null)) {
            return Optional.empty();
        }
        java.time.Instant at = instant(event.get("at"));
        Optional<Integer> duration = duration(event.get("durationMs"));
        Optional<BigDecimal> value = value(event.get("value"));
        if (at == null || duration == null || value == null) {
            return Optional.empty();
        }
        // the minute, not the second: the time of an event is not a fingerprint of a person
        return Optional.of(new EventRow(name, at.truncatedTo(ChronoUnit.MINUTES), page, role, step, key, duration.orElse(null),
                value.orElse(null)));
    }

    /** The text of the field; {@code null} when it is absent (and allowed to be) or not a text. */
    private static String text(JsonNode event, String field, boolean optional) {
        JsonNode node = event.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.isString() ? node.asString() : null;
    }

    private static java.time.Instant instant(JsonNode node) {
        if (node == null || !node.isString()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(node.asString()).toInstant();
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    /** {@code null}: the field is there and wrong; empty: it is not there. */
    private static Optional<Integer> duration(JsonNode node) {
        if (node == null || node.isNull()) {
            return Optional.empty();
        }
        if (!node.isIntegralNumber() || !node.canConvertToLong() || node.longValue() < 0 || node.longValue() > MAX_DURATION_MS) {
            return null;
        }
        return Optional.of((int) node.longValue());
    }

    private static Optional<BigDecimal> value(JsonNode node) {
        if (node == null || node.isNull()) {
            return Optional.empty();
        }
        if (!node.isNumber()) {
            return null;
        }
        BigDecimal number = node.decimalValue();
        if (number.signum() < 0 || number.compareTo(MAX_VALUE) > 0) {
            return null;
        }
        return Optional.of(number.setScale(3, RoundingMode.HALF_UP));
    }
}
