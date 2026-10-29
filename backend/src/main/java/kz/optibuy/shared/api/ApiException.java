package kz.optibuy.shared.api;

import org.springframework.http.HttpStatus;

/**
 * The single exception for expected business and access errors. It carries the HTTP status, the
 * stable {@link ErrorCodes code} and a client-safe message; the {@link ApiExceptionHandler} turns it
 * into an RFC 9457 problem response. Use the static factories.
 * <p>
 * It has no stack trace on purpose: these are normal outcomes, not bugs.
 */
public final class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus status;
    private final String code;

    private ApiException(HttpStatus status, String code, String message) {
        super(message, null, false, false);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static ApiException unauthenticated() {
        return new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED, "Authentication is required");
    }

    /** One message for "unknown e-mail" and "wrong password" so accounts cannot be probed. */
    public static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, ErrorCodes.INVALID_CREDENTIALS, "Invalid e-mail or password");
    }

    public static ApiException accessDenied() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorCodes.ACCESS_DENIED, "Access is denied");
    }

    /** Also used instead of "forbidden" when the caller must not learn that the resource exists. */
    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, message);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
