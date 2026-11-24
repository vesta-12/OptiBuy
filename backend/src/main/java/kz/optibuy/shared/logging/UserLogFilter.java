package kz.optibuy.shared.logging;

import java.io.IOException;
import java.util.UUID;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Inside the security filter chain, right after the security context is available: puts the id of the signed-in
 * user into the MDC ({@code user.id}) and hands it to {@link RequestLogFilter} for the request log line. Only the
 * internal UUID: the e-mail or phone of a user is never a log field.
 * <p>
 * The user is read both before and after the rest of the chain: before, so that every line of the request carries
 * the field; after, so that the line of a login names the user who just signed in. A logout keeps the id read before.
 */
public final class UserLogFilter extends OncePerRequestFilter {

    static final String ATTRIBUTE = UserLogFilter.class.getName() + ".userId";

    /** D-40: the pseudonymous analytics are not logged with a user, see {@link UserlessRoutes}. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return UserlessRoutes.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        UUID before = currentUser();
        if (before != null) {
            request.setAttribute(ATTRIBUTE, before);
        }
        try (LogContext.Scope ignored = LogContext.with(LogContext.USER_ID, before == null ? null : before.toString())) {
            chain.doFilter(request, response);
        } finally {
            UUID after = currentUser();
            if (after != null) {
                request.setAttribute(ATTRIBUTE, after);
            }
        }
    }

    private static UUID currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof UserIdentity user ? user.id() : null;
    }

    /** Implemented by the principal of the identity module; {@code shared} cannot see that class. */
    public interface UserIdentity {
        UUID id();
    }
}
