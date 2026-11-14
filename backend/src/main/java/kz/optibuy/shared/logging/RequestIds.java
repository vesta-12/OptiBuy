package kz.optibuy.shared.logging;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * The id of the current request (B0-10, decision D-24): {@code X-Request-Id} in every response, {@code requestId} in
 * every problem body, {@code http.request.id} in every log line written while the request runs.
 * <p>
 * The client's own id is taken if it is a plain token, {@code [A-Za-z0-9._-]}, 1 to 64 characters (a UUID fits);
 * anything else is replaced by a fresh UUID, so a header cannot break a log line or smuggle text into it. A taken id
 * is not unique: two clients may send the same one. It correlates; it proves nothing and authorizes nothing.
 */
public final class RequestIds {

    public static final String HEADER = "X-Request-Id";
    /** The problem property; never {@code null}: absent outside a request. */
    public static final String PROBLEM_PROPERTY = "requestId";
    /** MDC key, in the naming of the Elastic Common Schema. */
    public static final String MDC_KEY = "http.request.id";
    static final String ATTRIBUTE = RequestIds.class.getName() + ".id";

    private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private RequestIds() {
    }

    /** @return the client's id if it may be used as is, otherwise a new random one */
    static String acceptOrGenerate(String fromClient) {
        if (fromClient != null && ACCEPTED.matcher(fromClient).matches()) {
            return fromClient;
        }
        return UUID.randomUUID().toString();
    }

    /**
     * @return the id of the request this thread is serving, also during the error dispatch of a container error;
     *         empty on a background thread
     */
    public static Optional<String> current() {
        String fromMdc = MDC.get(MDC_KEY);
        if (fromMdc != null) {
            return Optional.of(fromMdc);
        }
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null && attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST) instanceof String id) {
            return Optional.of(id);
        }
        return Optional.empty();
    }

    /** @return whether the value could have come from {@link #current()}: used before storing one */
    public static boolean isValid(String value) {
        return value != null && ACCEPTED.matcher(value).matches();
    }
}
