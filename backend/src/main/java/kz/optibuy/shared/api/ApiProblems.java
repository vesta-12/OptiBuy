package kz.optibuy.shared.api;

import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

import kz.optibuy.shared.logging.RequestIds;

/** Builds the RFC 9457 bodies used by every error response of the application. */
public final class ApiProblems {

    /** Property holding the stable machine-readable code. */
    public static final String CODE = "code";
    /** Property holding the list of {@link ApiFieldError}. */
    public static final String ERRORS = "errors";
    /** Fields with a fixed meaning in every problem response; an error cannot replace them. */
    static final Set<String> RESERVED_PROPERTIES =
            Set.of("type", "title", "status", "detail", "instance", CODE, ERRORS, RequestIds.PROBLEM_PROPERTY);

    private ApiProblems() {
    }

    public static ProblemDetail of(HttpStatusCode status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty(CODE, code);
        // B0-10 (D-24): the id the user can quote to find the log lines; absent only outside a request
        RequestIds.current().ifPresent(id -> problem.setProperty(RequestIds.PROBLEM_PROPERTY, id));
        return problem;
    }

    public static ProblemDetail validation(String detail, List<ApiFieldError> errors) {
        ProblemDetail problem = of(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, detail);
        problem.setProperty(ERRORS, errors);
        return problem;
    }
}
