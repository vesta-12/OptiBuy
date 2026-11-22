package kz.optibuy.sourcing.service.source;

import java.util.Objects;

/**
 * A contact as a source or a page gave it, already normalized: phone and WhatsApp as E.164 ({@code +77011234567}), e-mail in
 * lower case, Telegram without {@code @} in lower case, a web site as an http(s) URL.
 */
public record RawContact(SourcingChannel channel, String value) {

    public RawContact {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(value, "value");
    }

    /** Never prints the value: it is a phone number or an address. */
    @Override
    public String toString() {
        return "RawContact[" + channel + "]";
    }
}
