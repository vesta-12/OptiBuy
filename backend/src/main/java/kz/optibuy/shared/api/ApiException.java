package kz.optibuy.shared.api;

import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/**
 * The single exception for expected business and access errors. It carries the HTTP status, the
 * stable {@link ErrorCodes code} and a client-safe message; the {@link ApiExceptionHandler} turns it
 * into an RFC 9457 problem response. Use the static factories.
 * <p>
 * A code documented with extra fields adds them with {@link #withProperty}. There is no way to send
 * {@code null}: a value that is not there is simply not added, and the field is absent.
 * <p>
 * It has no stack trace on purpose: these are normal outcomes, not bugs.
 */
public final class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]*");
    private static final Pattern PROPERTY_NAME = Pattern.compile("[a-z][a-zA-Z0-9]*");
    private static final Pattern HEADER_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9-]*");
    private static final Pattern HEADER_VALUE = Pattern.compile("[\\x20-\\x7E]+");
    /** The response framing and cookies are not for an error to decide. */
    private static final Set<String> FORBIDDEN_HEADERS =
            Set.of("content-type", "content-length", "transfer-encoding", "set-cookie");

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> properties;
    private final Map<String, String> headers;

    private ApiException(HttpStatus status, String code, String message, Map<String, Object> properties,
            Map<String, String> headers) {
        super(message, null, false, false);
        this.status = status;
        this.code = code;
        this.properties = properties;
        this.headers = headers;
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

    /**
     * Any error with its own code, for example a module's {@code 403 EMAIL_NOT_VERIFIED}.
     *
     * @throws IllegalArgumentException if the status is not 4xx or 5xx, the code is not UPPER_SNAKE or
     *         the message is blank
     */
    public static ApiException of(HttpStatus status, String code, String message) {
        Objects.requireNonNull(status, "status");
        if (!status.isError()) {
            throw new IllegalArgumentException("Not an error status: " + status);
        }
        if (code == null || !CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Error code must be UPPER_SNAKE: " + code);
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("Error message must not be blank");
        }
        return new ApiException(status, code, message, Map.of(), Map.of());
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
     * seconds, rounded up so that a client following it is not rejected again.
     *
     * @throws IllegalArgumentException if the delay is negative
     */
    public static ApiException rateLimited(Duration retryAfter) {
        Objects.requireNonNull(retryAfter, "retryAfter");
        if (retryAfter.isNegative()) {
            throw new IllegalArgumentException("Retry delay must not be negative: " + retryAfter);
        }
        long seconds = retryAfter.toSeconds() + (retryAfter.getNano() > 0 ? 1 : 0);
        return of(HttpStatus.TOO_MANY_REQUESTS, ErrorCodes.RATE_LIMITED, "Too many requests. Try again later")
                .withHeader(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
    }

    /**
     * The same error with one more field in the response, for the fields documented with a code
     * ({@code purchaseId}, {@code attemptsLeft}, {@code changedOfferIds}…). A value can be a string, a
     * number, a boolean, a UUID, an enum or a collection of those: nothing else is safe to serialize
     * into a response.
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
        return new ApiException(status, code, getMessage(), Collections.unmodifiableMap(copy), headers);
    }

    /**
     * The same error with one more response header.
     *
     * @throws IllegalArgumentException if the name or value is malformed (this is what stops header
     *         injection) or the header controls framing or cookies
     */
    public ApiException withHeader(String name, String value) {
        if (name == null || !HEADER_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Malformed header name: " + name);
        }
        if (FORBIDDEN_HEADERS.contains(name.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Header cannot be set by an error: " + name);
        }
        if (value == null || !HEADER_VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException("Malformed value of header " + name);
        }
        Map<String, String> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        copy.putAll(headers);
        copy.put(name, value);
        return new ApiException(status, code, getMessage(), properties, Collections.unmodifiableMap(copy));
    }

    private static Object checkedValue(String name, Object value) {
        if (value instanceof Collection<?> collection) {
            for (Object element : collection) {
                if (!isSimple(element)) {
                    throw new IllegalArgumentException("Property " + name + " has an element that cannot be sent");
                }
            }
            return List.copyOf(collection);
        }
        if (!isSimple(value)) {
            throw new IllegalArgumentException("Property " + name + " has a value that cannot be sent");
        }
        return value;
    }

    private static boolean isSimple(Object value) {
        return value instanceof String || value instanceof Number || value instanceof Boolean
                || value instanceof UUID || value instanceof Enum<?>;
    }
}
