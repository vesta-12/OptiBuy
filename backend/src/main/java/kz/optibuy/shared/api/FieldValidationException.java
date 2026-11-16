package kz.optibuy.shared.api;

/**
 * A request field that Bean Validation cannot judge because the answer needs the database or the state of
 * other objects: a zone that must exist, a flag that cannot be cleared. It is answered like any other
 * validation error: {@code 400 VALIDATION_FAILED} with {@code errors[{field, message}]}.
 * <p>
 * {@code messageKey} is a key of {@code messages_ru} and {@code messages_kk} (a field error text, for example
 * {@code VALIDATION.zoneNotAvailable}), never text from a request. Like {@link ApiException}, it has no stack
 * trace on purpose.
 */
public final class FieldValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String field;
    private final String messageKey;

    public FieldValidationException(String field, String messageKey) {
        super("Invalid field " + field, null, false, false);
        this.field = field;
        this.messageKey = messageKey;
    }

    /** The name of the field in JSON, with the path for a nested one ({@code address.location}). */
    public String getField() {
        return field;
    }

    public String getMessageKey() {
        return messageKey;
    }
}
