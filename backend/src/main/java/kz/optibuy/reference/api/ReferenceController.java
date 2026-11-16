package kz.optibuy.reference.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.reference.service.ReferenceService;
import kz.optibuy.shared.i18n.ApiMessages;
import tools.jackson.databind.json.JsonMapper;

/**
 * The dictionaries ({@code docs/api/02-reference.md}). They change rarely, so every answer carries a strong
 * {@code ETag}, a hash of the body together with its language. A {@code GET} with the same
 * {@code If-None-Match} is answered {@code 304} without a body by Spring when it writes a
 * {@code ResponseEntity} with an {@code ETag} (only for a successful {@code GET}, so errors never get 304).
 * The language comes from {@code Accept-Language}, hence {@code Vary}.
 */
@RestController
@RequestMapping("/api/reference")
class ReferenceController {

    private final ReferenceService reference;
    private final ApiMessages messages;
    private final JsonMapper json;

    ReferenceController(ReferenceService reference, ApiMessages messages, JsonMapper json) {
        this.reference = reference;
        this.messages = messages;
        this.json = json;
    }

    @GetMapping("/categories")
    ResponseEntity<?> categories(Locale language) {
        return cached(ReferenceResponses.CategoryResponse.list(reference.categories(), language), language);
    }

    @GetMapping("/units")
    ResponseEntity<?> units(Locale language) {
        return cached(ReferenceResponses.UnitsResponse.of(messages, language), language);
    }

    @GetMapping("/delivery-zones")
    ResponseEntity<?> deliveryZones(Locale language) {
        return cached(ReferenceResponses.DeliveryZoneResponse.list(reference.deliveryZones(), language), language);
    }

    private ResponseEntity<Object> cached(Object body, Locale language) {
        return ResponseEntity.ok()
                .eTag(etag(body, language))
                .cacheControl(CacheControl.noCache().cachePrivate())
                .header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE)
                .body(body);
    }

    private String etag(Object body, Locale language) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(language.getLanguage().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(json.writeValueAsBytes(body));
            return "\"" + HexFormat.of().formatHex(digest.digest(), 0, 16) + "\"";
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
