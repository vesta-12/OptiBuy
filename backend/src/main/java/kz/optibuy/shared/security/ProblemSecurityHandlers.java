package kz.optibuy.shared.security;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import kz.optibuy.shared.api.ApiProblems;
import kz.optibuy.shared.api.ErrorCodes;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the unified problem+json for failures raised inside the security filter chain, where
 * {@code @RestControllerAdvice} is not reachable: 401 (not authenticated), 403 (forbidden) and
 * 403 {@code CSRF_INVALID} (missing or wrong CSRF token).
 */
final class ProblemSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper jsonMapper;

    ProblemSecurityHandlers(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        write(request, response, ApiProblems.of(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED,
                "Authentication is required"));
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
            AccessDeniedException accessDeniedException) throws IOException {
        if (accessDeniedException instanceof CsrfException) {
            write(request, response, ApiProblems.of(HttpStatus.FORBIDDEN, ErrorCodes.CSRF_INVALID,
                    "CSRF token is missing or invalid"));
        } else {
            write(request, response, ApiProblems.of(HttpStatus.FORBIDDEN, ErrorCodes.ACCESS_DENIED,
                    "Access is denied"));
        }
    }

    private void write(HttpServletRequest request, HttpServletResponse response, ProblemDetail problem)
            throws IOException {
        try {
            problem.setInstance(URI.create(request.getRequestURI()));
        } catch (IllegalArgumentException ignored) {
            // an unparsable request URI is not worth failing the error response for
        }
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        jsonMapper.writeValue(response.getOutputStream(), problem);
    }
}
