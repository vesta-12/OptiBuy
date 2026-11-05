package kz.optibuy.shared.api;

import java.net.URI;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.shared.i18n.ApiMessages;

/**
 * Renders errors that never reached a controller (rejected request line, an exception thrown by a
 * filter, a container-level 4xx) in the same problem+json format. Replaces Boot's
 * {@code BasicErrorController} and its HTML/JSON error page.
 * <p>
 * The servlet container forwards to this path with the ERROR dispatcher type; the security
 * configuration permits only that dispatcher type, a direct request to {@code /error} is denied.
 */
@RestController
class ApiErrorController implements ErrorController {

    private final ApiMessages messages;

    ApiErrorController(ApiMessages messages) {
        this.messages = messages;
    }

    @RequestMapping("${server.error.path:/error}")
    ResponseEntity<ProblemDetail> error(HttpServletRequest request) {
        Object statusAttribute = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = statusAttribute instanceof Integer value && HttpStatus.resolve(value) != null
                ? HttpStatus.resolve(value)
                : HttpStatus.INTERNAL_SERVER_ERROR;
        String code = ErrorCodes.defaultFor(status);
        ApiMessages.Localized detail = messages.text(code, new Object[0], LocaleContextHolder.getLocale());
        ProblemDetail problem = ApiProblems.of(status, code, detail.text());
        if (request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String uri) {
            try {
                problem.setInstance(URI.create(uri));
            } catch (IllegalArgumentException ignored) {
                // an unparsable request URI is exactly what may have caused this error; omit the instance
            }
        }
        HttpHeaders headers = new HttpHeaders();
        detail.addTo(headers);
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
