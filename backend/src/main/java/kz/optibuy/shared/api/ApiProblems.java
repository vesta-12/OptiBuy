package kz.optibuy.shared.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/** Builds the RFC 9457 bodies used by every error response of the application. */
public final class ApiProblems {

    /** Property holding the stable machine-readable code. */
    public static final String CODE = "code";
    /** Property holding the list of {@link ApiFieldError}. */
    public static final String ERRORS = "errors";

    private ApiProblems() {
    }

    public static ProblemDetail of(HttpStatusCode status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty(CODE, code);
        return problem;
    }

    public static ProblemDetail validation(String detail, List<ApiFieldError> errors) {
        ProblemDetail problem = of(HttpStatus.BAD_REQUEST, ErrorCodes.VALIDATION_FAILED, detail);
        problem.setProperty(ERRORS, errors);
        return problem;
    }
}
