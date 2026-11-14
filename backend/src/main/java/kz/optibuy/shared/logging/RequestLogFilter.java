package kz.optibuy.shared.logging;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * The outermost filter of the API (B0-10). For each request it
 * <ol>
 *   <li>takes or creates the request id ({@link RequestIds}), writes it to {@code X-Request-Id} of the response
 *       before anything else can commit it, and puts it into the MDC and a request attribute;</li>
 *   <li>after the request, writes one line to the logger {@code kz.optibuy.request}: method, route pattern, status,
 *       duration and the user id if someone is signed in. Never the query string, a header or a body: those carry
 *       search terms, e-mails and tokens. Only the pattern of the mapping that took the request is logged, never the
 *       path itself, whose text is the client's: a path no controller knows shows the catch-all pattern of the static
 *       resources ({@code /**}), or {@code UNMATCHED} if no mapping took it at all.</li>
 * </ol>
 * The error dispatch of a container error ({@code ApiErrorController}) runs after this filter returned: it gets the
 * id back from the request attribute, without a second log line. Turning the request log off is a logging level:
 * {@code LOGGING_LEVEL_KZ_OPTIBUY_REQUEST=warn}.
 */
final class RequestLogFilter extends OncePerRequestFilter {

    static final String LOGGER = "kz.optibuy.request";
    static final String UNMATCHED = "UNMATCHED";
    private static final Logger log = LoggerFactory.getLogger(LOGGER);

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getDispatcherType() == DispatcherType.ERROR) {
            errorDispatch(request, response, chain);
            return;
        }
        String id = RequestIds.acceptOrGenerate(request.getHeader(RequestIds.HEADER));
        request.setAttribute(RequestIds.ATTRIBUTE, id);
        response.setHeader(RequestIds.HEADER, id);
        String previous = MDC.get(RequestIds.MDC_KEY);
        MDC.put(RequestIds.MDC_KEY, id);
        long started = System.nanoTime();
        boolean escaped = true;
        try {
            chain.doFilter(request, response);
            escaped = false;
        } finally {
            try {
                // an exception that leaves the chain becomes a 500 only later, in the container (audit A1)
                logRequest(request, response, System.nanoTime() - started, escaped && !response.isCommitted());
            } finally {
                MDC.remove(LogContext.USER_ID);
                if (previous == null) {
                    MDC.remove(RequestIds.MDC_KEY);
                } else {
                    MDC.put(RequestIds.MDC_KEY, previous);
                }
            }
        }
    }

    private static void errorDispatch(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = request.getAttribute(RequestIds.ATTRIBUTE) instanceof String known ? known : null;
        if (id == null) {
            // an error of the container itself (a malformed request line, a header too large): no REQUEST pass came
            id = RequestIds.acceptOrGenerate(null);
            request.setAttribute(RequestIds.ATTRIBUTE, id);
        }
        if (!response.isCommitted()) {
            response.setHeader(RequestIds.HEADER, id);
        }
        try (LogContext.Scope ignored = LogContext.with(RequestIds.MDC_KEY, id)) {
            chain.doFilter(request, response);
        }
    }

    private static void logRequest(HttpServletRequest request, HttpServletResponse response, long nanos, boolean failed) {
        if (!log.isInfoEnabled()) {
            return;
        }
        String route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String pattern
                ? pattern : UNMATCHED;
        int status = failed ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();
        long millis = TimeUnit.NANOSECONDS.toMillis(nanos);
        var line = log.atInfo()
                .addKeyValue("http.request.method", request.getMethod())
                // the route, not the path (OpenTelemetry's name; ECS has no field for it)
                .addKeyValue("http.route", route)
                .addKeyValue("http.response.status_code", status)
                .addKeyValue("event.duration", nanos);
        if (request.getAttribute(UserLogFilter.ATTRIBUTE) instanceof UUID userId) {
            line = line.addKeyValue(LogContext.USER_ID, userId.toString());
        }
        line.log("{} {} {} {} ms", request.getMethod(), route, status, millis);
    }
}
