package kz.optibuy.shared.security;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.servlet.LocaleResolver;

import kz.optibuy.shared.api.ApiProblems;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.i18n.ApiMessages;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the unified problem+json for failures raised inside the security filter chain, where
 * {@code @RestControllerAdvice} is not reachable: 401 (not authenticated), 403 (forbidden) and
 * 403 {@code CSRF_INVALID} (missing or wrong CSRF token). {@code DispatcherServlet} has not run yet at
 * this point, so the language comes from the resolver directly.
 */
final class ProblemSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper jsonMapper;
    private final ApiMessages messages;
    private final LocaleResolver localeResolver;

    ProblemSecurityHandlers(JsonMapper jsonMapper, ApiMessages messages, LocaleResolver localeResolver) {
        this.jsonMapper = jsonMapper;
        this.messages = messages;
        this.localeResolver = localeResolver;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        write(request, response, HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
            AccessDeniedException accessDeniedException) throws IOException {
        write(request, response, HttpStatus.FORBIDDEN,
                accessDeniedException instanceof CsrfException ? ErrorCodes.CSRF_INVALID : ErrorCodes.ACCESS_DENIED);
    }

    private void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String code)
            throws IOException {
        ApiMessages.Localized detail = messages.text(code, new Object[0], localeResolver.resolveLocale(request));
        ProblemDetail problem = ApiProblems.of(status, code, detail.text());
        try {
            problem.setInstance(URI.create(request.getRequestURI()));
        } catch (IllegalArgumentException ignored) {
            // an unparsable request URI is not worth failing the error response for
        }
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader(HttpHeaders.CONTENT_LANGUAGE, detail.language().toLanguageTag());
        response.addHeader(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE);
        jsonMapper.writeValue(response.getOutputStream(), problem);
    }
}
