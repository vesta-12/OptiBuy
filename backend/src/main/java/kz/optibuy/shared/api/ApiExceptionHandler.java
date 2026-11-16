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

import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.logging.RequestIds;
import tools.jackson.core.JacksonException;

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

    private final ApiMessages messages;

    public ApiExceptionHandler(ApiMessages messages) {
        this.messages = messages;
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> handleApiException(ApiException ex, WebRequest request) {
        if (ex.getStatus().is5xxServerError()) {
            log.error("{} {} while processing {}: {}", ex.getStatus().value(), ex.getCode(),
                    request.getDescription(false), ex.getMessage());
        }
        ApiMessages.Localized detail = text(ex.getMessageKey(), ex.getMessageArgs());
        ProblemDetail problem = ApiProblems.of(ex.getStatus(), ex.getCode(), detail.text());
        ex.getProperties().forEach(problem::setProperty);
        HttpHeaders headers = new HttpHeaders();
        ex.getHeaders().forEach(headers::set);
        detail.addTo(headers);
        return handleExceptionInternal(ex, problem, headers, ex.getStatus(), request);
    }

    @ExceptionHandler(FieldValidationException.class)
    ResponseEntity<Object> handleFieldValidation(FieldValidationException ex, WebRequest request) {
        List<ApiFieldError> errors = List.of(new ApiFieldError(ex.getField(), text(ex.getMessageKey()).text()));
        return validationFailed(ex, errors, new HttpHeaders(), request);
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
                "Sorting by '" + ex.getPropertyName() + "' is not supported")
                .withMessage("INVALID_SORT.property", ex.getPropertyName()), request);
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
        ApiMessages.Localized detail = text(ErrorCodes.INTERNAL_ERROR);
        ProblemDetail problem = ApiProblems.of(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.INTERNAL_ERROR, detail.text());
        HttpHeaders headers = new HttpHeaders();
        detail.addTo(headers);
        return handleExceptionInternal(ex, problem, headers, HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = new ArrayList<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.add(new ApiFieldError(error.getField(), fieldText(error))));
        ex.getBindingResult().getGlobalErrors()
                .forEach(error -> errors.add(new ApiFieldError(error.getObjectName(), fieldText(error))));
        return validationFailed(ex, errors, headers, request);
    }

    /** The path the contract shows: {@code items[2].quantity.value}. */
    private static String fieldPath(JacksonException problem, String field) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference reference : problem.getPath()) {
            if (reference.getPropertyName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(reference.getPropertyName());
            } else {
                path.append('[').append(reference.getIndex()).append(']');
            }
        }
        return path.append(path.isEmpty() ? "" : ".").append(field).toString();
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            String parameter = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                String field = (error instanceof FieldError fieldError) ? fieldError.getField() : parameter;
                errors.add(new ApiFieldError(field, fieldText(error)));
            }
        });
        return validationFailed(ex, errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = List.of(new ApiFieldError(ex.getPropertyName(),
                text("VALIDATION.typeMismatch", String.valueOf(ex.getValue())).text()));
        return validationFailed(ex, errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(MissingServletRequestParameterException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiFieldError> errors = List.of(new ApiFieldError(ex.getParameterName(),
                text("VALIDATION.missingParameter").text()));
        return validationFailed(ex, errors, headers, request);
    }

    /**
     * The body could not be read. The parser message is not echoed: it can name internal classes. A value
     * of the right type that breaks a rule of a shared type is a problem with a field, not with the body.
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.getCause() instanceof JacksonException problem && problem.getCause() instanceof InvalidValueException invalid) {
            List<ApiFieldError> errors = List.of(new ApiFieldError(fieldPath(problem, invalid.field()),
                    text(ApiMessages.INVALID_VALUE).text()));
            return validationFailed(ex, errors, headers, request);
        }
        ApiMessages.Localized detail = text(ErrorCodes.MALFORMED_REQUEST);
        ProblemDetail problem = ApiProblems.of(HttpStatus.BAD_REQUEST, ErrorCodes.MALFORMED_REQUEST, detail.text());
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        detail.addTo(responseHeaders);
        return handleExceptionInternal(ex, problem, responseHeaders, HttpStatus.BAD_REQUEST, request);
    }

    /**
     * Gives everything the Spring base class produces the stable {@code code} and our text instead of
     * its English one, and forces problem+json.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        Object resolved = body;
        if (resolved == null && ex instanceof ErrorResponse errorResponse) {
            resolved = errorResponse.updateAndGetBody(getMessageSource(), LocaleContextHolder.getLocale());
        }
        HttpHeaders responseHeaders = headers;
        if (resolved instanceof ProblemDetail problem) {
            responseHeaders = new HttpHeaders();
            responseHeaders.putAll(headers);
            if (problem.getProperties() == null || !problem.getProperties().containsKey(ApiProblems.CODE)) {
                String code = ErrorCodes.defaultFor(statusCode);
                ApiMessages.Localized detail = text(code);
                problem.setProperty(ApiProblems.CODE, code);
                problem.setDetail(detail.text());
                detail.addTo(responseHeaders);
            }
            // a problem Spring built itself (415, 405, 406…) did not pass ApiProblems.of (B0-13 found it)
            if (problem.getProperties() == null || !problem.getProperties().containsKey(RequestIds.PROBLEM_PROPERTY)) {
                RequestIds.current().ifPresent(id -> problem.setProperty(RequestIds.PROBLEM_PROPERTY, id));
            }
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
        ApiMessages.Localized detail = text(ErrorCodes.VALIDATION_FAILED);
        ProblemDetail problem = ApiProblems.validation(detail.text(), sorted);
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.putAll(headers);
        detail.addTo(responseHeaders);
        return handleExceptionInternal(ex, problem, responseHeaders, HttpStatus.BAD_REQUEST, request);
    }

    private ApiMessages.Localized text(String key, Object... args) {
        return messages.text(key, args, LocaleContextHolder.getLocale());
    }

    private String fieldText(MessageSourceResolvable error) {
        return messages.field(error, LocaleContextHolder.getLocale()).text();
    }
}
