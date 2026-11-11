package kz.optibuy.shared.idempotency;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import tools.jackson.databind.json.JsonMapper;

/**
 * The part of a successful response that is saved and replayed: the status, {@code Location} and the JSON body
 * as the exact text sent the first time.
 * <p>
 * Nothing else is kept. Cookies, the CSRF token, the session and the security headers belong to the current
 * response and are written by the filters each time; a replay must never carry those of the first one. An
 * operation that sets any other header is refused here, so that a header is not dropped silently on replay.
 */
record SavedResponse(int status, String location, String body) {

    private static final Set<String> KEPT_HEADERS = Set.of(HttpHeaders.LOCATION.toLowerCase(java.util.Locale.ROOT));

    SavedResponse {
        if (status < 200 || status > 299) {
            throw new IllegalArgumentException("Only a success is saved: " + status);
        }
    }

    /**
     * @throws IllegalStateException if the result is not a success, sets another header than {@code Location},
     *         or chose a content type: the body is always JSON
     */
    static SavedResponse of(ResponseEntity<?> result, JsonMapper json) {
        if (result == null || !result.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("An idempotent operation must return a success; a failure is thrown");
        }
        for (String name : result.getHeaders().headerNames()) {
            if (!KEPT_HEADERS.contains(name.toLowerCase(java.util.Locale.ROOT))) {
                throw new IllegalStateException("An idempotent operation cannot set the header " + name);
            }
        }
        if (result.getBody() instanceof byte[] || result.getBody() instanceof CharSequence) {
            throw new IllegalStateException("An idempotent operation returns an object; it is written as JSON");
        }
        URI location = result.getHeaders().getLocation();
        String body = result.hasBody() ? json.writeValueAsString(result.getBody()) : null;
        return new SavedResponse(result.getStatusCode().value(), location == null ? null : location.toString(), body);
    }

    /** The same bytes, status and {@code Location} every time: the first response is built from here too. */
    ResponseEntity<byte[]> toResponse() {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
        if (location != null) {
            builder.header(HttpHeaders.LOCATION, location);
        }
        if (body == null) {
            return builder.build();
        }
        return builder.contentType(MediaType.APPLICATION_JSON).body(body.getBytes(StandardCharsets.UTF_8));
    }
}
