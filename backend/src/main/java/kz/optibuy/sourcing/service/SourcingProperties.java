package kz.optibuy.sourcing.service;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

import kz.optibuy.sourcing.service.source.WebSearchSource;

/**
 * Settings of {@code optibuy.sourcing.*} (D-36). Every secret comes from the environment and has no default. The module
 * starts with everything empty (no source, no key): the API then answers {@code 503 SOURCING_UNAVAILABLE}. The secret of the
 * contact list is needed only when a source is configured, because only then can a contact be marked.
 *
 * @param twogis the 2GIS Places API ({@code TWOGIS_API_KEY}); enabled if the key is set
 * @param web the web search: {@code none}, {@code serpapi} or {@code brave} ({@code WEB_SEARCH_PROVIDER}, {@code WEB_SEARCH_API_KEY})
 * @param contactSecret key of the HMAC of the contacts that were invited, at least 32 bytes ({@code SOURCING_CONTACT_SECRET})
 * @param registerUrl where a supplier registers, for the invitation ({@code SOURCING_REGISTER_URL}); empty: no invitation is sent
 * @param noticeDelay how long after the first "write" the invitation is sent
 * @param searchTimeout the budget of all sources for one request
 * @param retention how long a request and its candidates are kept
 * @param notice the channels of the invitation
 * @param worker the background sender of invitations
 * @param cleanup the deletion of old requests
 * @param classifier the retraining of the category classifier
 */
@ConfigurationProperties("optibuy.sourcing")
public record SourcingProperties(TwoGis twogis, Web web, String contactSecret, String registerUrl, Duration noticeDelay,
        Duration searchTimeout, Duration retention, Notice notice, Worker worker, Cleanup cleanup, Classifier classifier) {

    static final int MIN_SECRET_BYTES = 32;

    /** @param regionId the 2GIS region of Almaty; empty: found by name once */
    public record TwoGis(String apiKey, String regionId, String baseUrl) {

        public TwoGis {
            apiKey = apiKey == null ? "" : apiKey.strip();
            regionId = regionId == null ? "" : regionId.strip();
            baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://catalog.api.2gis.com" : baseUrl.strip();
        }
    }

    public record Web(String provider, String apiKey) {

        public Web {
            provider = provider == null || provider.isBlank() ? "none" : provider.strip().toLowerCase(Locale.ROOT);
            apiKey = apiKey == null ? "" : apiKey.strip();
            if (!provider.equals("none") && !provider.equals("serpapi") && !provider.equals("brave")) {
                throw new IllegalArgumentException("optibuy.sourcing.web.provider must be none, serpapi or brave");
            }
        }

        public WebSearchSource.Provider parsed() {
            return WebSearchSource.Provider.valueOf(provider.toUpperCase(Locale.ROOT));
        }
    }

    public record Notice(WhatsApp whatsapp) {

        public Notice {
            whatsapp = whatsapp == null ? new WhatsApp("", "", "", "v21.0", "https://graph.facebook.com") : whatsapp;
        }
    }

    /** WhatsApp Business Cloud API; enabled only if the token, the number id and the approved template are all set. */
    public record WhatsApp(String token, String phoneNumberId, String template, String apiVersion, String baseUrl) {

        public WhatsApp {
            token = token == null ? "" : token.strip();
            phoneNumberId = phoneNumberId == null ? "" : phoneNumberId.strip();
            template = template == null ? "" : template.strip();
            apiVersion = apiVersion == null || apiVersion.isBlank() ? "v21.0" : apiVersion.strip();
            baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://graph.facebook.com" : baseUrl.strip();
        }

        public boolean enabled() {
            return !token.isEmpty() && !phoneNumberId.isEmpty() && !template.isEmpty();
        }
    }

    public record Worker(boolean enabled, Duration interval) {

        public Worker {
            interval = interval == null ? Duration.ofMinutes(1) : interval;
        }
    }

    public record Cleanup(boolean enabled, Duration interval) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(6) : interval;
        }
    }

    public record Classifier(boolean retrainEnabled, Duration retrainInterval) {

        public Classifier {
            retrainInterval = retrainInterval == null ? Duration.ofHours(1) : retrainInterval;
        }
    }

    public SourcingProperties {
        twogis = twogis == null ? new TwoGis("", "", "") : twogis;
        web = web == null ? new Web("none", "") : web;
        contactSecret = contactSecret == null ? "" : contactSecret;
        registerUrl = registerUrl == null ? "" : registerUrl.strip();
        noticeDelay = Objects.requireNonNullElse(noticeDelay, Duration.ofMinutes(10));
        searchTimeout = Objects.requireNonNullElse(searchTimeout, Duration.ofSeconds(12));
        retention = Objects.requireNonNullElse(retention, Duration.ofDays(30));
        notice = notice == null ? new Notice(null) : notice;
        worker = worker == null ? new Worker(true, null) : worker;
        cleanup = cleanup == null ? new Cleanup(true, null) : cleanup;
        classifier = classifier == null ? new Classifier(true, null) : classifier;
        if (noticeDelay.isNegative() || searchTimeout.isNegative() || searchTimeout.isZero() || retention.isNegative() || retention.isZero()) {
            throw new IllegalArgumentException("optibuy.sourcing durations must be positive");
        }
        boolean source = !twogis.apiKey().isEmpty() || (web.parsed() != WebSearchSource.Provider.NONE && !web.apiKey().isEmpty());
        if (source && contactSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("optibuy.sourcing.contact-secret (SOURCING_CONTACT_SECRET) must be at least "
                    + MIN_SECRET_BYTES + " bytes when a search source is configured");
        }
    }

    /** Whether the secret for the list of invited contacts is usable. */
    boolean hasContactSecret() {
        return contactSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length >= MIN_SECRET_BYTES;
    }
}
