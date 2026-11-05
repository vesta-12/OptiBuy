package kz.optibuy.shared.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.context.i18n.LocaleContextHolder;

/**
 * The only place that turns exceptions of controllers into responses. Every response is an
 * RFC 9457 {@code application/problem+json} with the extra properties {@code code} (stable,
 * UPPER_SNAKE) and, for validation, {@code errors[{field, message}]}.
 * <p>
 * Stack traces, SQL and exception messages of unexpected errors are never sent to the client.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handleApiException(ApiException ex, WebRequest request) {
        if (ex.getStatus().is5xxServerError()) {
            log.error("{} {} while processing {}: {}", ex.getStatus().value(), ex.getCode(),
                    request.getDescription(false), ex.getMessage());
        }
        ProblemDetail problem = ApiProblems.of(ex.getStatus(), ex.getCode(), ex.getMessage());
        ex.getProperties().forEach(problem::setProperty);
        HttpHeaders headers = new HttpHeaders();
        ex.getHeaders().forEach(headers::set);
        return handleExceptionInternal(ex, problem, headers, ex.getStatus(), request);
    }

    /** Only reachable when an access check is thrown from inside a controller or service. */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
        return handleApiException(ApiException.accessDenied(), request);
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Object> handleAuthentication(AuthenticationException ex, WebRequest request) {
        return handleApiException(ApiException.unauthenticated(), request);
    }

    /** A sort property that does not exist reached the repository. */
    @ExceptionHandler(PropertyReferenceException.class)
    ResponseEntity<Object> handleUnknownProperty(PropertyReferenceException ex, WebRequest request) {
        return handleApiException(ApiException.badRequest(ErrorCodes.INVALID_SORT,
                "Sorting by '" + ex.getPropertyName() + "' is not supported"), request);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<Object> handleOptimisticLocking(OptimisticLockingFailureException ex, WebRequest request) {
        return handleApiException(ApiException.conflict(ErrorCodes.CONCURRENT_MODIFICATION,
                "The resource was modified concurrently. Reload it and try again"), request);
    }

    /** A constraint nobody handled explicitly. Details (SQL, values) stay out of the response and the log. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, WebRequest request) {
        log.warn("Data integrity violation while processing {} ({})", request.getDescription(false),
                ex.getClass().getSimpleName());
        return handleApiException(ApiException.conflict(ErrorCodes.CONFLICT,
                "The request conflicts with the current state of the data"), request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        log.error("Unhandled exception while processing {}", request.getDescription(false), ex);
        ProblemDetail problem = ApiProblems.of(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.INTERNAL_ERROR,
                "Internal server error");
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = new ArrayList<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.add(new ApiFieldError(error.getField(), error.getDefaultMessage())));
        ex.getBindingResult().getGlobalErrors()
                .forEach(error -> errors.add(new ApiFieldError(error.getObjectName(), error.getDefaultMessage())));
        return validationFailed(ex, errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            String parameter = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                String field = (error instanceof FieldError fieldError) ? fieldError.getField() : parameter;
                errors.add(new ApiFieldError(field, error.getDefaultMessage()));
            }
        });
        return validationFailed(ex, errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = List.of(new ApiFieldError(ex.getPropertyName(),
                "Invalid value '" + ex.getValue() + "'"));
        return validationFailed(ex, errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(MissingServletRequestParameterException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = List.of(new ApiFieldError(ex.getParameterName(), "Parameter is required"));
        return validationFailed(ex, errors, headers, request);
    }

    /** The body could not be parsed. The parser message is not echoed: it can name internal classes. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ApiProblems.of(HttpStatus.BAD_REQUEST, ErrorCodes.MALFORMED_REQUEST,
                "Request body is missing, is not valid JSON or contains a value of a wrong type");
        return handleExceptionInternal(ex, problem, headers, HttpStatus.BAD_REQUEST, request);
    }

    /** Adds the stable {@code code} to everything the Spring base class produces and forces problem+json. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        Object resolved = body;
        if (resolved == null && ex instanceof ErrorResponse errorResponse) {
            resolved = errorResponse.updateAndGetBody(getMessageSource(), LocaleContextHolder.getLocale());
        }
        HttpHeaders responseHeaders = headers;
        if (resolved instanceof ProblemDetail problem) {
            if (problem.getProperties() == null || !problem.getProperties().containsKey(ApiProblems.CODE)) {
                problem.setProperty(ApiProblems.CODE, ErrorCodes.defaultFor(statusCode));
            }
            responseHeaders = new HttpHeaders();
            responseHeaders.putAll(headers);
            responseHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        }
        return super.handleExceptionInternal(ex, resolved, responseHeaders, statusCode, request);
    }

    private ResponseEntity<Object> validationFailed(Exception ex, List<ApiFieldError> errors, HttpHeaders headers,
            WebRequest request) {
        List<ApiFieldError> sorted = errors.stream()
                .sorted(Comparator.comparing(ApiFieldError::field, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ApiFieldError::message, Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
        ProblemDetail problem = ApiProblems.validation("Request validation failed", sorted);
        return handleExceptionInternal(ex, problem, headers, HttpStatus.BAD_REQUEST, request);
    }
}
