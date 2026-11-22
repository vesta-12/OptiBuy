package kz.optibuy.sourcing.service;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import kz.optibuy.sourcing.service.source.SourcingChannel;

/**
 * HMAC-SHA256 of a normalized contact with {@code SOURCING_CONTACT_SECRET}: what {@code sourcing_contacted} stores, so that the
 * list of invited suppliers is not a list of their phones and addresses. The kind of the contact is part of the input
 * ({@code tel:}, {@code mail:}, {@code tg:}); a phone and the WhatsApp of the same number are the same contact.
 */
final class ContactHasher {

    private final SecretKeySpec key;

    ContactHasher(String secret) {
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /** The normalized form of a contact, or {@code null} for one that is not hashed (a web site). */
    static String normalized(SourcingChannel channel, String value) {
        return switch (channel) {
            case PHONE, WHATSAPP -> "tel:" + value.strip();
            case EMAIL -> "mail:" + value.strip().toLowerCase(java.util.Locale.ROOT);
            case TELEGRAM -> "tg:" + value.strip().replaceFirst("^@", "").toLowerCase(java.util.Locale.ROOT);
            case WEBSITE -> null;
        };
    }

    byte[] hash(String normalized) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(normalized.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is required by every Java platform", e);
        }
    }
}
