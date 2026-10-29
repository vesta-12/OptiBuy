package kz.optibuy.shared.security;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param cookieSecure value of the {@code Secure} attribute of the XSRF-TOKEN cookie. The session
 *        cookie is configured by {@code server.servlet.session.cookie.secure}; both come from the
 *        environment variable {@code SESSION_COOKIE_SECURE}. {@code false} is for local HTTP only.
 * @param corsAllowedOrigins exact origins allowed to call the API from a browser with credentials;
 *        empty means no cross-origin access (the normal case behind a same-origin proxy)
 */
@ConfigurationProperties(prefix = "optibuy.security")
public record SecurityProperties(@DefaultValue("true") boolean cookieSecure, List<String> corsAllowedOrigins) {

    public SecurityProperties {
        corsAllowedOrigins = corsAllowedOrigins == null
                ? List.of()
                : corsAllowedOrigins.stream().map(String::strip).filter(origin -> !origin.isEmpty()).toList();
        if (corsAllowedOrigins.contains("*")) {
            throw new IllegalArgumentException(
                    "optibuy.security.cors-allowed-origins must list exact origins: '*' cannot be used with credentials");
        }
    }
}
