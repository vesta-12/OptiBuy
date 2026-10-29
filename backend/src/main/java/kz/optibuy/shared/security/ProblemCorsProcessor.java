package kz.optibuy.shared.security;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.DefaultCorsProcessor;

import kz.optibuy.shared.api.ApiProblems;
import kz.optibuy.shared.api.ErrorCodes;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring answers a disallowed cross-origin request with the plain text "Invalid CORS request".
 * This processor keeps the decision and only changes the body to the unified problem+json.
 */
final class ProblemCorsProcessor extends DefaultCorsProcessor {

    private final JsonMapper jsonMapper;

    ProblemCorsProcessor(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void rejectRequest(ServerHttpResponse response) throws IOException {
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        try {
            jsonMapper.writeValue(response.getBody(),
                    ApiProblems.of(HttpStatus.FORBIDDEN, ErrorCodes.ACCESS_DENIED, "Invalid CORS request"));
        } catch (RuntimeException e) {
            throw new UncheckedIOException(new IOException("Cannot write the CORS rejection", e));
        }
        response.flush();
    }
}
