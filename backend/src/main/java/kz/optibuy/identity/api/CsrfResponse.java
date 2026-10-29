package kz.optibuy.identity.api;

/**
 * @param headerName request header that must carry the token ({@code X-XSRF-TOKEN})
 * @param parameterName form parameter name, only for completeness
 * @param token the same value the {@code XSRF-TOKEN} cookie holds
 */
public record CsrfResponse(String headerName, String parameterName, String token) {
}
