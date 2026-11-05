package kz.optibuy.shared.api;

import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/**
 * The single exception for expected business and access errors. It carries the HTTP status, the
 * stable {@link ErrorCodes code} and a message; the {@link ApiExceptionHandler} turns it into an RFC
 * 9457 problem response. Use the static factories.
 * <p>
 * The client reads the text of {@code messages_ru} and {@code messages_kk} under the code, or under
 * the key given with {@link #withMessage}. The message passed to a factory is for developers and the
 * log, and is never sent.
 * <p>
 * A code documented with extra fields adds them with {@link #withProperty}. There is no way to send
 * {@code null}: a value that is not there is simply not added, and the field is absent. Passing
 * {@code null} is a programming error and ends in a 500, so check an optional value first.
 * <p>
 * It has no stack trace on purpose: these are normal outcomes, not bugs.
 */
public final class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]*");
    private static final Pattern MESSAGE_KEY = Pattern.compile("[A-Z][A-Z0-9_]*(\\.[a-z][a-zA-Z0-9]*)?");
    private static final Pattern PROPERTY_NAME = Pattern.compile("[a-z][a-zA-Z0-9]*");
    /**
     * The headers an error may set, with the form of their value. An allow list, because many headers
     * change more than they seem to: Spring Security, for one, skips {@code no-store} when it sees
     * {@code Pragma} or {@code Expires}. A contract that needs another header adds it here.
     */
    private static final Map<String, Pattern> ALLOWED_HEADERS = Map.of(
            HttpHeaders.RETRY_AFTER.toLowerCase(Locale.ROOT), Pattern.compile("[0-9]+"));

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> properties;
    private final Map<String, String> headers;
    private final String messageKey;
    private final Object[] messageArgs;

    private ApiException(HttpStatus status, String code, String message, Map<String, Object> properties,
            Map<String, String> headers, String messageKey, Object[] messageArgs) {
        super(message, null, false, false);
        this.status = status;
        this.code = code;
        this.properties = properties;
        this.headers = headers;
        this.messageKey = messageKey;
        this.messageArgs = messageArgs;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    /** The extra fields of the problem response. Read-only. */
    public Map<String, Object> getProperties() {
        return properties;
    }

    /** The extra headers of the response. Read-only. */
    public Map<String, String> getHeaders() {
        return headers;
    }

    /** The key of the text for the client. The code, unless {@link #withMessage} chose another. */
    public String getMessageKey() {
        return messageKey;
    }

    public Object[] getMessageArgs() {
        return messageArgs.clone();
    }

    /**
     * Any error with its own code, for example a module's {@code 403 EMAIL_NOT_VERIFIED}. Not for 500:
     * an unexpected failure is thrown as it is and becomes the generic {@code INTERNAL_ERROR}, with the
     * details in the log.
     *
     * @throws IllegalArgumentException if the status is not 4xx or 5xx or is 500, the code is not
     *         UPPER_SNAKE or the message is blank
     */
    public static ApiException of(HttpStatus status, String code, String message) {
        Objects.requireNonNull(status, "status");
        if (!status.isError() || status == HttpStatus.INTERNAL_SERVER_ERROR) {
            throw new IllegalArgumentException("Not a status for this exception: " + status);
        }
        if (code == null || !CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Error code must be UPPER_SNAKE: " + code);
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Error message must not be blank");
        }
        return new ApiException(status, code, message, Map.of(), Map.of(), code, new Object[0]);
    }

    public static ApiException badRequest(String code, String message) {
        return of(HttpStatus.BAD_REQUEST, code, message);
    }

    public static ApiException unauthenticated() {
        return of(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED, "Authentication is required");
    }

    /** One message for "unknown e-mail" and "wrong password" so accounts cannot be probed. */
    public static ApiException invalidCredentials() {
        return of(HttpStatus.UNAUTHORIZED, ErrorCodes.INVALID_CREDENTIALS, "Invalid e-mail or password");
    }

    public static ApiException accessDenied() {
        return of(HttpStatus.FORBIDDEN, ErrorCodes.ACCESS_DENIED, "Access is denied");
    }

    /** Also used instead of "forbidden" when the caller must not learn that the resource exists. */
    public static ApiException notFound(String message) {
        return of(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, message);
    }

    public static ApiException conflict(String code, String message) {
        return of(HttpStatus.CONFLICT, code, message);
    }

    /** Something that existed is over for good, like an expired invitation. The code says what. */
    public static ApiException gone(String code, String message) {
        return of(HttpStatus.GONE, code, message);
    }

    /** The same {@code Idempotency-Key} came with a different request. */
    public static ApiException idempotencyKeyReused() {
        return of(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCodes.IDEMPOTENCY_KEY_REUSED,
                "This Idempotency-Key was already used with a different request");
    }

    /**
     * Too many requests. The delay is required because the contract requires {@code Retry-After}, and
     * comes from the caller because the policy is not this class's to decide. The header is in whole
     * seconds, rounded up so that a fraction of a second never shortens the wait.
     *
     * @throws IllegalArgumentException if the delay is negative
     * @throws ArithmeticException if the delay in seconds does not fit in a {@code long}
     */
    public static ApiException rateLimited(Duration retryAfter) {
        Objects.requireNonNull(retryAfter, "retryAfter");
        if (retryAfter.isNegative()) {
            throw new IllegalArgumentException("Retry delay must not be negative: " + retryAfter);
        }
        long seconds = Math.addExact(retryAfter.toSeconds(), retryAfter.getNano() > 0 ? 1 : 0);
        return of(HttpStatus.TOO_MANY_REQUESTS, ErrorCodes.RATE_LIMITED, "Too many requests. Try again later")
                .withHeader(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
    }

    /**
     * The same error with one more field in the response, for the fields documented with a code
     * ({@code purchaseId}, {@code attemptsLeft}, {@code changedOfferIds}…). A value can be a string, an
     * {@code int} or {@code long}, a boolean, a UUID, an enum (sent as its name, whatever its
     * {@code toString} says) or a collection of those. These have one stable form in JSON, and this rule
     * keeps out exceptions and objects with internals. A string is sent as it is: it must be safe to
     * show to the client, like the message.
     *
     * @throws IllegalArgumentException if the name is not lowerCamelCase, is one of the
     *         {@linkplain ApiProblems#RESERVED_PROPERTIES standard fields}, or the value is not allowed
     */
    public ApiException withProperty(String name, Object value) {
        if (name == null || !PROPERTY_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Property name must be lowerCamelCase: " + name);
        }
        if (ApiProblems.RESERVED_PROPERTIES.contains(name)) {
            throw new IllegalArgumentException("Property name is reserved: " + name);
        }
        Map<String, Object> copy = new LinkedHashMap<>(properties);
        copy.put(name, checkedValue(name, value));
        return new ApiException(status, code, getMessage(), Collections.unmodifiableMap(copy), headers, messageKey, messageArgs);
    }

    /**
     * The same error with another text for the client, when one code has several texts:
     * {@code notFound("...").withMessage("NOT_FOUND.organization")}. The key is a constant from the code
     * and has to be in the bundles. Arguments go into the text as they are, so they must be safe to show.
     *
     * @throws IllegalArgumentException if the key is not {@code CODE} or {@code CODE.variant}, which is
     *         what keeps text from a request or an exception out of it, or an argument is not a string,
     *         {@code int} or {@code long}
     */
    public ApiException withMessage(String key, Object... args) {
        if (key == null || !MESSAGE_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Message key must be CODE or CODE.variant");
        }
        for (Object arg : args) {
            if (!(arg instanceof String || arg instanceof Integer || arg instanceof Long)) {
                throw new IllegalArgumentException("Message argument cannot be sent");
            }
        }
        return new ApiException(status, code, getMessage(), properties, headers, key, args.clone());
    }

    /**
     * The same error with one more response header.
     *
     * @throws IllegalArgumentException if an error may not set this header or the value does not have
     *         its form
     */
    public ApiException withHeader(String name, String value) {
        Pattern form = name == null ? null : ALLOWED_HEADERS.get(name.toLowerCase(Locale.ROOT));
        if (form == null) {
            throw new IllegalArgumentException("An error cannot set this header");
        }
        if (value == null || !form.matcher(value).matches()) {
            throw new IllegalArgumentException("Malformed value of header " + name);
        }
        Map<String, String> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        copy.putAll(headers);
        copy.put(name, value);
        return new ApiException(status, code, getMessage(), properties, Collections.unmodifiableMap(copy), messageKey, messageArgs);
    }

    private static Object checkedValue(String name, Object value) {
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(element -> simpleValue(name, element)).toList();
        }
        return simpleValue(name, value);
    }

    private static Object simpleValue(String name, Object value) {
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        if (value instanceof String || value instanceof Integer || value instanceof Long
                || value instanceof Boolean || value instanceof UUID) {
            return value;
        }
        throw new IllegalArgumentException("Property " + name + " has a value that cannot be sent");
    }
}
