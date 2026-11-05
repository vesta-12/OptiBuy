package kz.optibuy.shared.measure;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import kz.optibuy.shared.money.InvalidValueException;

/**
 * Where a piece of information came from (§7.3, O-01). {@link Kind#DEMO} keeps made-up data apart from
 * real data. Not related to {@code javax.sql.DataSource}: the name is the contract's.
 * <p>
 * The {@code url} is shown as a link and can come from an imported file, so only {@code http} and
 * {@code https} are accepted, without a user part: a {@code javascript:} link or
 * {@code https://bank.kz@evil.example} must not get as far as a page. The contract does not ask for
 * this, so the rule is temporary until the team decides.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DataSource(Kind kind, String label, String url) {

    public enum Kind {
        SUPPLIER, OPERATOR, IMPORT, CAFE_PRIVATE, USER_MARK, DEMO;

        /** By code only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
        @JsonCreator
        private static Kind fromJson(String code) {
            return valueOf(code);
        }
    }

    private static final Set<String> LINK_SCHEMES = Set.of("http", "https");

    public DataSource {
        if (kind == null) {
            throw new InvalidValueException("kind", "A data source must have a kind");
        }
        if (label != null && label.isBlank()) {
            throw new InvalidValueException("label", "An unknown label is null, not an empty string");
        }
        if (url != null) {
            requireLink(url);
        }
    }

    public static DataSource of(Kind kind) {
        return new DataSource(kind, null, null);
    }

    private static void requireLink(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new InvalidValueException("url", "Not a link");
        }
        if (uri.getScheme() == null || !LINK_SCHEMES.contains(uri.getScheme().toLowerCase(java.util.Locale.ROOT))
                || uri.getRawAuthority() == null || uri.getRawAuthority().contains("@")) {
            throw new InvalidValueException("url", "Only http and https links without a user part are accepted");
        }
    }
}
