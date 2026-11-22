package kz.optibuy.sourcing.service;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import kz.optibuy.sourcing.service.source.ExternalHttp;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST https://graph.facebook.com/{version}/{phone-number-id}/messages}: a template message with the product and the
 * registration link as the two parameters of its body. The token is a secret: it goes into the header and nowhere else, and
 * neither the number nor the answer of the provider is logged.
 */
final class WhatsAppCloudClient implements WhatsAppSender {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppCloudClient.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final ExternalHttp http;
    private final JsonMapper json;
    private final SourcingProperties.WhatsApp settings;

    WhatsAppCloudClient(ExternalHttp http, JsonMapper json, SourcingProperties.WhatsApp settings) {
        this.http = http;
        this.json = json;
        this.settings = settings;
    }

    @Override
    public boolean enabled() {
        return settings.enabled();
    }

    @Override
    public Result send(String to, String language, String query, String registerUrl) {
        if (!enabled()) {
            return Result.REJECTED;
        }
        String url = settings.baseUrl() + "/" + settings.apiVersion() + "/" + settings.phoneNumberId() + "/messages";
        Map<String, Object> body = Map.of("messaging_product", "whatsapp", "to", to.replaceFirst("^\\+", ""), "type", "template",
                "template", Map.of("name", settings.template(), "language", Map.of("code", language),
                        "components", List.of(Map.of("type", "body", "parameters",
                                List.of(parameter(query), parameter(registerUrl))))));
        try {
            http.postJson(url, Map.of("Authorization", "Bearer " + settings.token()), json.writeValueAsString(body), TIMEOUT);
            return Result.SENT;
        } catch (ExternalHttp.StatusException e) {
            log.debug("WhatsApp refused a message: status {}", e.status());
            return e.status() == 429 || e.status() >= 500 ? Result.TEMPORARY_FAILURE : Result.REJECTED;
        } catch (IOException | RuntimeException e) {
            log.debug("WhatsApp was not reached: {}", e.getClass().getSimpleName());
            return Result.TEMPORARY_FAILURE;
        }
    }

    /** A template parameter may not hold line breaks, tabs or runs of spaces. */
    private static Map<String, String> parameter(String text) {
        String clean = text.replaceAll("\\s+", " ").strip();
        return Map.of("type", "text", "text", clean.isEmpty() ? "-" : clean);
    }
}
