package kz.optibuy.routes;

import org.springframework.http.HttpMethod;

/** How the checks reach the application: MockMvc on the real filter chain, or a real Tomcat. */
public interface RouteTransport {

    Session newSession();

    enum Csrf { VALID, MISSING, WRONG }

    /** One browser: its own session and CSRF cookies. */
    interface Session {
        Answer call(HttpMethod method, String uri, Object body, Csrf csrf);
    }

    /** @param matchedRoute the route Spring chose; null when the request stopped in a filter or a transport cannot tell */
    record Answer(int status, String body, String matchedRoute) {
    }
}
