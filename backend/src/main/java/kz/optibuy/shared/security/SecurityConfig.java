package kz.optibuy.shared.security;

import java.time.Duration;
import java.util.List;

import jakarta.servlet.DispatcherType;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.micrometer.metrics.actuate.endpoint.MetricsEndpoint;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.LocaleResolver;

import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.logging.RequestIds;
import kz.optibuy.shared.logging.UserLogFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Security model of the application (details: {@code docs/architecture/backend.md}):
 * server-side sessions in PostgreSQL, cookie-based CSRF protection for a single-page app,
 * explicit access rules (everything not listed is denied) and a separate filter chain for the
 * actuator on the management port.
 * <p>
 * Login itself is done by the controller of the identity module with the beans published here
 * ({@link AuthenticationManager}, {@link SessionAuthenticationStrategy},
 * {@link SecurityContextRepository}); logout is handled by the filter chain.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableConfigurationProperties(SecurityProperties.class)
class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /** Verifies a password against the hash loaded by the identity module's {@link UserDetailsService}. */
    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /**
     * Double-submit cookie: the SPA reads {@code XSRF-TOKEN} (so it is not HttpOnly) and echoes it in
     * the {@code X-XSRF-TOKEN} header.
     */
    @Bean
    CsrfTokenRepository csrfTokenRepository(SecurityProperties properties) {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie
                .httpOnly(false)
                .sameSite("Lax")
                .secure(properties.cookieSecure()));
        return repository;
    }

    /** The authentication is stored in the HTTP session, which Spring Session keeps in PostgreSQL. */
    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /**
     * Applied after a successful manual login: a new session id (no session fixation) and a new CSRF
     * token. Spring's {@code CsrfAuthenticationStrategy} is not used on purpose: with the cookie
     * repository it only deletes the cookie (it re-reads the old token from the request), so the SPA
     * would be left without a token. Here the new token is written straight into the response.
     */
    @Bean
    SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrfTokenRepository) {
        SessionAuthenticationStrategy rotateCsrfToken = (authentication, request, response) ->
                csrfTokenRepository.saveToken(csrfTokenRepository.generateToken(request), request, response);
        return new CompositeSessionAuthenticationStrategy(List.of(
                new ChangeSessionIdAuthenticationStrategy(), rotateCsrfToken));
    }

    /** Cross-origin access only for the configured exact origins; with none configured nothing is registered. */
    private static CorsConfigurationSource corsConfigurationSource(SecurityProperties properties) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        if (!properties.corsAllowedOrigins().isEmpty()) {
            CorsConfiguration configuration = new CorsConfiguration();
            configuration.setAllowedOrigins(properties.corsAllowedOrigins());
            configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
            configuration.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "Idempotency-Key", RequestIds.HEADER));
            // not on the browser's short list of headers a cross-origin script may read
            configuration.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER, RequestIds.HEADER));
            configuration.setAllowCredentials(true);
            configuration.setMaxAge(Duration.ofHours(1));
            source.registerCorsConfiguration("/api/**", configuration);
        }
        return source;
    }

    @Bean
    ProblemSecurityHandlers problemSecurityHandlers(JsonMapper jsonMapper, ApiMessages messages, LocaleResolver localeResolver) {
        return new ProblemSecurityHandlers(jsonMapper, messages, localeResolver);
    }

    /**
     * Before every filter that may read a body: {@code formContentFilter} (-9900) reads a form sent with PUT, PATCH or
     * DELETE in full, and Spring Session (MIN+50) and Spring Security (-100) come later still. Only filters that never
     * touch the body run earlier ({@code characterEncodingFilter}, the observation filter). Audit finding F1.
     */
    @Bean
    FilterRegistrationBean<RequestBodyLimitFilter> requestBodyLimitFilter(SecurityProperties properties,
            ProblemSecurityHandlers problems) {
        FilterRegistrationBean<RequestBodyLimitFilter> registration = new FilterRegistrationBean<>(
                new RequestBodyLimitFilter(properties.maxBodySize().toBytes(), problems));
        registration.setOrder(BODY_LIMIT_ORDER);
        return registration;
    }

    static final int BODY_LIMIT_ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    /**
     * Actuator (management port, never published): health without details and, read-only, the metrics (B0-10).
     * Everything else is denied.
     */
    @Bean
    @Order(1)
    SecurityFilterChain managementFilterChain(HttpSecurity http, ProblemSecurityHandlers problems) throws Exception {
        http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(EndpointRequest.to(HealthEndpoint.class)).permitAll()
                        // B0-10: the queue metrics; reachable only on the unpublished management port
                        .requestMatchers(EndpointRequest.to(MetricsEndpoint.class)).permitAll()
                        .anyRequest().denyAll())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain apiFilterChain(HttpSecurity http, SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository, SecurityProperties properties, JsonMapper jsonMapper,
            ProblemSecurityHandlers problems, ApiMessages messages, LocaleResolver localeResolver) throws Exception {
        // Not http.cors(): that filter cannot be given the processor that writes the problem+json rejection.
        CorsFilter corsFilter = new CorsFilter(corsConfigurationSource(properties));
        corsFilter.setCorsProcessor(new ProblemCorsProcessor(jsonMapper, messages, localeResolver));
        http
                .addFilterBefore(corsFilter, CsrfFilter.class)
                // B0-10: user.id in the log lines; not a bean, or Spring Boot would also register it outside the chain
                .addFilterAfter(new UserLogFilter(), SecurityContextHolderFilter.class)
                // spa() = SPA token handler (the header carries the raw cookie value); the repository
                // is replaced afterwards to get SameSite/Secure from the configuration.
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokenRepository))
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                // an API must not create a session just to remember a rejected request
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'")))
                .authorizeHttpRequests(authorize -> authorize
                        // error pages are rendered by ApiErrorController
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        // D-42: the form of the landing; CSRF stays on, the rate limits are in the controller
                        .requestMatchers(HttpMethod.POST, "/api/public/applications").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll());
        return http.build();
    }
}
