package kz.optibuy.shared.logging;

import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.web.util.UrlPathHelper;

/**
 * The routes whose request log must not name the user (D-40): the pseudonymous analytics. Their whole point is that the table
 * of events cannot be tied to a person without the secret of the server; a log line with the user id and the time of the request
 * would tie it back. The list is explicit on purpose: a route is added here by a decision, never by a pattern.
 * <p>
 * For such a request {@link UserLogFilter} puts nothing into the MDC and hands nothing to {@link RequestLogFilter}, so neither the
 * line of the request nor any line of the work inside it has {@code user.id}. The method, the route, the status and the duration
 * are still logged.
 */
public final class UserlessRoutes {

    /** Paths as the client sends them, without the query. */
    static final Set<String> PATHS = Set.of("/api/analytics/batch", "/api/analytics/rating");

    private UserlessRoutes() {
    }

    public static boolean matches(HttpServletRequest request) {
        // the path as the dispatcher sees it: without the context, the matrix parameters and doubled slashes
        return PATHS.contains(UrlPathHelper.defaultInstance.getPathWithinApplication(request));
    }
}
