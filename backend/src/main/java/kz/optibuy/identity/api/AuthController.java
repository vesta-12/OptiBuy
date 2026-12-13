package kz.optibuy.identity.api;

import java.util.Objects;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.identity.service.AccountService;
import kz.optibuy.identity.service.OrganizationService;
import kz.optibuy.identity.service.RegistrationPolicy;
import kz.optibuy.identity.service.TourService;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.ratelimit.ClientAddress;
import kz.optibuy.shared.ratelimit.RateLimiter;
import kz.optibuy.staff.StaffAccess;

/**
 * Registration, session login and the current user. Logout is not here: it is
 * {@code POST /api/auth/logout}, handled by the Spring Security filter chain (204).
 * <p>
 * Login follows the Spring Security reference ("storing the authentication manually"): verify the
 * credentials, apply the session strategy (new session id, new CSRF token), then save the security
 * context into the session.
 * <p>
 * Rate limits ({@code B0-08}, {@code D-22}) are taken after CSRF and validation and before any work: a login
 * attempt counts against the client address and the normalized e-mail, whether the account exists or not, so the
 * answer never tells which; a registration counts against the client address. A refused request gets
 * {@code 429 RATE_LIMITED} and no password is checked or hashed. Each count commits on its own, before the
 * operation, so a failed login is counted however it ends.
 */
@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AccountService accounts;
    private final OrganizationService organizations;
    private final StaffAccess staffAccess;
    private final TourService tours;
    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final SecurityContextRepository securityContextRepository;
    private final RateLimiter rateLimiter;
    private final ClientAddress clientAddress;
    private final RateLimiter.Policy loginByAddress;
    private final RateLimiter.Policy loginByEmail;
    private final RateLimiter.Policy registerByAddress;
    private final RateLimiter.Policy passwordByUser;
    private final RegistrationPolicy registration;
    private final SecurityContextHolderStrategy securityContextHolderStrategy =
            SecurityContextHolder.getContextHolderStrategy();

    AuthController(AccountService accounts, OrganizationService organizations,
            StaffAccess staffAccess, TourService tours, AuthenticationManager authenticationManager, SessionAuthenticationStrategy sessionAuthenticationStrategy,
            SecurityContextRepository securityContextRepository, RateLimiter rateLimiter, ClientAddress clientAddress,
            RegistrationPolicy registration) {
        this.registration = registration;
        this.accounts = accounts;
        this.organizations = organizations;
        this.staffAccess = staffAccess;
        this.tours = tours;
        this.authenticationManager = authenticationManager;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.securityContextRepository = securityContextRepository;
        this.rateLimiter = rateLimiter;
        this.clientAddress = clientAddress;
        this.loginByAddress = rateLimiter.policy("auth-login-ip");
        this.loginByEmail = rateLimiter.policy("auth-login-email");
        this.registerByAddress = rateLimiter.policy("auth-register-ip");
        this.passwordByUser = rateLimiter.policy("auth-password-user");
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
    UserResponse register(@Valid @RequestBody RegisterRequest body, HttpServletRequest request) {
        registration.requireOpen();
        rateLimiter.acquire(registerByAddress.subject(clientAddress.of(request)));
        return UserResponse.from(accounts.register(body.email(), body.password(), body.displayName()));
    }

    @PostMapping("/login")
    MeResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request,
            HttpServletResponse response) {
        rateLimiter.acquire(loginByAddress.subject(clientAddress.of(request)),
                loginByEmail.subject(UserAccount.normalizeEmail(body.email())));
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(body.email(), body.password()));
        } catch (BadCredentialsException e) {
            // unknown e-mail and wrong password are deliberately indistinguishable
            throw ApiException.invalidCredentials();
        }
        AuthenticatedUser principal = (AuthenticatedUser) authentication.getPrincipal();
        // D-42: only a correct password reaches this point, so a wrong one never learns that the account is blocked
        accounts.signedIn(principal.id());
        sessionAuthenticationStrategy.onAuthentication(authentication, request, response);
        SecurityContext context = securityContextHolderStrategy.createEmptyContext();
        context.setAuthentication(authentication);
        securityContextHolderStrategy.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        return me(principal);
    }

    @GetMapping("/me")
    MeResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return MeResponse.of(accounts.get(user.id()), organizations.allForUser(user.id()),
                staffAccess.roleOf(user.id()).orElse(null), TourStateDto.from(tours.of(user.id())));
    }

    /** D-42: {@code null} leaves a field; an empty phone clears it. */
    @PatchMapping("/me")
    MeResponse updateMe(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody UpdateMeRequest body) {
        accounts.updateProfile(user.id(), body.displayName(), body.phone());
        return me(user);
    }

    /** D-42: the other sessions of the user end, this one stays. */
    @PostMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody ChangePasswordRequest body,
            HttpServletRequest request) {
        rateLimiter.acquire(passwordByUser.subject(user.id().toString()));
        HttpSession session = request.getSession(false);
        accounts.changePassword(user.id(), body.currentPassword(), body.newPassword(), session == null ? null : session.getId());
    }

    /** D-31: replaces the onboarding tour state of the current user; the last write wins. */
    @PutMapping("/me/tour")
    TourStateDto replaceTour(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody TourStateDto body) {
        return TourStateDto.from(tours.replace(user.id(), body.active(), body.seen()));
    }
}
