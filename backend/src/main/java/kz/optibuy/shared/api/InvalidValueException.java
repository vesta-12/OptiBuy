package kz.optibuy.shared.api;

/**
 * A value that breaks a rule of its type, such as a negative price. Plain Java, so that value types of any
 * module and of {@code shared} can throw it without depending on anything else here. {@code field} is its name in JSON,
 * so that a request body with such a value can be answered {@code VALIDATION_FAILED} with the path of
 * the field. The message is for the log and can hold the value: it does not go to the client.
 */
public final class InvalidValueException extends IllegalArgumentException {

    private final String field;

    public InvalidValueException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
