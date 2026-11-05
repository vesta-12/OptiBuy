package kz.optibuy.shared.i18n;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.LocaleResolver;

/**
 * Chooses the language of a response: the best supported language in {@code Accept-Language}, then
 * the language of the user's profile, then Russian ({@code D-17}). There is no other language, so
 * nothing ever falls back to English.
 * <p>
 * A language excluded with {@code q=0} is not chosen while another one is possible. If the client
 * excludes everything we have, the answer is still in Russian: a readable error beats a 406.
 */
public final class ApiLocaleResolver implements LocaleResolver {

    private static final Logger log = LoggerFactory.getLogger(ApiLocaleResolver.class);

    private final ObjectProvider<ProfileLocaleProvider> profile;

    public ApiLocaleResolver(ObjectProvider<ProfileLocaleProvider> profile) {
        this.profile = profile;
    }

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        List<Locale.LanguageRange> ranges = parse(String.join(",",
                Collections.list(request.getHeaders(HttpHeaders.ACCEPT_LANGUAGE))));
        Set<Locale> excluded = excluded(ranges);
        for (Locale.LanguageRange range : ranges) {
            Optional<Locale> language = ApiLanguages.of(primarySubtag(range));
            if (range.getWeight() > 0 && language.isPresent() && !excluded.contains(language.get())) {
                return language.get();
            }
        }
        return fallback(excluded);
    }

    /** Not supported: the language comes from the request and the profile, not from a setting of the response. */
    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        throw new UnsupportedOperationException("The language cannot be changed through the resolver");
    }

    /** A malformed header says nothing, so it counts as absent. {@code LanguageRange} keeps the order of equal weights. */
    private static List<Locale.LanguageRange> parse(String header) {
        if (header.isBlank()) {
            return List.of();
        }
        try {
            return Locale.LanguageRange.parse(header);
        } catch (IllegalArgumentException malformed) {
            return List.of();
        }
    }

    /** {@code q=0} on a bare language. {@code ru-RU;q=0} only rules out that region, and {@code ru} is still fine. */
    private static Set<Locale> excluded(List<Locale.LanguageRange> ranges) {
        Set<Locale> excluded = new LinkedHashSet<>();
        for (Locale.LanguageRange range : ranges) {
            if (range.getWeight() == 0 && !range.getRange().contains("-")) {
                ApiLanguages.of(range.getRange()).ifPresent(excluded::add);
            }
        }
        return excluded;
    }

    private Locale fallback(Set<Locale> excluded) {
        List<Locale> candidates = new ArrayList<>();
        profileLanguage().ifPresent(candidates::add);
        candidates.addAll(ApiLanguages.ALL);
        return candidates.stream().filter(language -> !excluded.contains(language)).findFirst()
                .orElse(ApiLanguages.DEFAULT);
    }

    /** Choosing a language must never be the reason an error response fails. */
    private Optional<Locale> profileLanguage() {
        ProfileLocaleProvider provider = profile.getIfAvailable();
        if (provider == null) {
            return Optional.empty();
        }
        try {
            return provider.current().flatMap(locale -> ApiLanguages.of(locale.getLanguage()));
        } catch (RuntimeException e) {
            log.warn("Could not read the language of the profile ({})", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static String primarySubtag(Locale.LanguageRange range) {
        String tag = range.getRange();
        int dash = tag.indexOf('-');
        return dash < 0 ? tag : tag.substring(0, dash);
    }
}
