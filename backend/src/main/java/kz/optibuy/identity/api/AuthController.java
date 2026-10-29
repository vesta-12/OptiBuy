package kz.optibuy.identity.api;

import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.DeferredCsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.service.AccountService;
import kz.optibuy.identity.service.OrganizationService;
import kz.optibuy.shared.api.ApiException;

/**
 * Registration, session login and the current user. Logout is not here: it is
 * {@code POST /api/auth/logout}, handled by the Spring Security filter chain (204).
 * <p>
 * Login follows the Spring Security reference ("storing the authentication manually"): verify the
 * credentials, apply the session strategy (new session id, new CSRF token), then save the security
 * context into the session.
 */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AccountService accounts;
    private final OrganizationService organizations;
    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final SecurityContextHolderStrategy securityContextHolderStrategy =
            SecurityContextHolder.getContextHolderStrategy();

    AuthController(AccountService accounts, OrganizationService organizations,
            AuthenticationManager authenticationManager, SessionAuthenticationStrategy sessionAuthenticationStrategy,
            SecurityContextRepository securityContextRepository) {
        this.accounts = accounts;
        this.organizations = organizations;
        this.authenticationManager = authenticationManager;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityContextRepository = securityContextRepository;
    }

    /**
     * Returns the CSRF token and makes the {@code XSRF-TOKEN} cookie appear. The value is the raw
     * token (the same as in the cookie), which is what the {@code X-XSRF-TOKEN} header must carry.
     */
    @GetMapping("/csrf")
    CsrfResponse csrf(HttpServletRequest request) {
        DeferredCsrfToken deferredToken = Objects.requireNonNull(
                (DeferredCsrfToken) request.getAttribute(DeferredCsrfToken.class.getName()),
                "CSRF protection is not active");
        CsrfToken token = deferredToken.get();
        return new CsrfResponse(token.getHeaderName(), token.getParameterName(), token.getToken());
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserResponse register(@Valid @RequestBody RegisterRequest body) {
        return UserResponse.from(accounts.register(body.email(), body.password(), body.displayName()));
    }

    @PostMapping("/login")
    MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
            HttpServletResponse response) {
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(body.email(), body.password()));
        } catch (BadCredentialsException e) {
            // unknown e-mail and wrong password are deliberately indistinguishable
            throw ApiException.invalidCredentials();
        }
        sessionAuthenticationStrategy.onAuthentication(authentication, request, response);
        SecurityContext context = securityContextHolderStrategy.createEmptyContext();
        context.setAuthentication(authentication);
        securityContextHolderStrategy.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        return me((AuthenticatedUser) authentication.getPrincipal());
    }

    @GetMapping("/me")
    MeResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return MeResponse.of(user, organizations.allForUser(user.id()));
    }
}
