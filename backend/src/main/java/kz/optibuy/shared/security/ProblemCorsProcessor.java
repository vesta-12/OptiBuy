package kz.optibuy.shared.security;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.servlet.LocaleResolver;

import kz.optibuy.shared.api.ApiProblems;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.i18n.ApiLanguages;
import kz.optibuy.shared.i18n.ApiMessages;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring answers a disallowed cross-origin request with the plain text "Invalid CORS request".
 * This processor keeps the decision and only changes the body to the unified problem+json. The
 * rejection happens before the security context is loaded, so a profile language plays no part here.
 */
final class ProblemCorsProcessor extends DefaultCorsProcessor {

    private final JsonMapper jsonMapper;
    private final ApiMessages messages;
    private final LocaleResolver localeResolver;

    ProblemCorsProcessor(JsonMapper jsonMapper, ApiMessages messages, LocaleResolver localeResolver) {
        this.jsonMapper = jsonMapper;
        this.messages = messages;
        this.localeResolver = localeResolver;
    }

    @Override
    protected void rejectRequest(ServerHttpResponse response) throws IOException {
        Locale requested = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? localeResolver.resolveLocale(attributes.getRequest()) : ApiLanguages.DEFAULT;
        ApiMessages.Localized detail = messages.text("ACCESS_DENIED.cors", new Object[0], requested);
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        detail.addTo(response.getHeaders());
        try {
            jsonMapper.writeValue(response.getBody(),
                    ApiProblems.of(HttpStatus.FORBIDDEN, ErrorCodes.ACCESS_DENIED, detail.text()));
        } catch (RuntimeException e) {
            throw new UncheckedIOException(new IOException("Cannot write the CORS rejection", e));
        }
        response.flush();
    }
}
