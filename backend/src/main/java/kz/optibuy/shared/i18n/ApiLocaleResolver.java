package kz.optibuy.shared.i18n;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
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
 * A language excluded with {@code q=0} is not chosen while another one is possible, even if a region
 * of it is listed: {@code ru-RU,ru;q=0} rules out Russian. If the client excludes everything we have,
 * the answer is still in Russian: a readable error beats a 406.
 * <p>
 * The result is kept for the request once the header decided, the profile gave a language we support or
 * the profile failed: {@code DispatcherServlet} asks every time the locale is read, and the profile step
 * may cost a database query. "No language in the profile" is not kept, because the same request may log
 * the user in a moment later.
 */
public final class ApiLocaleResolver implements LocaleResolver {

    private static final Logger log = LoggerFactory.getLogger(ApiLocaleResolver.class);

    private static final String DECIDED = ApiLocaleResolver.class.getName() + ".DECIDED";

    /** More says nothing useful, and a request without a session must not make us parse 8 KB of ranges. */
    private static final int MAX_ELEMENTS = 32;

    private final ObjectProvider<ProfileLocaleProvider> profile;

    public ApiLocaleResolver(ObjectProvider<ProfileLocaleProvider> profile) {
        this.profile = profile;
    }

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        if (request.getAttribute(DECIDED) instanceof Locale decided) {
            return decided;
        }
        List<Locale.LanguageRange> ranges = parse(Collections.list(request.getHeaders(HttpHeaders.ACCEPT_LANGUAGE)));
        Set<Locale> excluded = excluded(ranges);
        Optional<Locale> header = fromHeader(ranges, excluded);
        if (header.isPresent()) {
            return keep(request, header.get());
        }
        try {
            Optional<Locale> saved = profileLanguage();
            Locale chosen = saved.filter(language -> !excluded.contains(language)).orElseGet(() -> firstAllowed(excluded));
            return saved.isPresent() ? keep(request, chosen) : chosen;
        } catch (RuntimeException e) {
            // Choosing a language must never be the reason an error response fails, or waits for a timeout again.
            log.warn("Could not read the language of the profile ({})", e.getClass().getSimpleName());
            return keep(request, firstAllowed(excluded));
        }
    }

    private static Locale keep(HttpServletRequest request, Locale language) {
        request.setAttribute(DECIDED, language);
        return language;
    }

    private static Locale firstAllowed(Set<Locale> excluded) {
        return ApiLanguages.ALL.stream().filter(language -> !excluded.contains(language)).findFirst()
                .orElse(ApiLanguages.DEFAULT);
    }

    private static Optional<Locale> fromHeader(List<Locale.LanguageRange> ranges, Set<Locale> excluded) {
        for (Locale.LanguageRange range : ranges) {
            Optional<Locale> language = ApiLanguages.of(primarySubtag(range));
            if (range.getWeight() > 0 && language.isPresent() && !excluded.contains(language.get())) {
                return language;
            }
        }
        return Optional.empty();
    }

    /** Not supported: the language comes from the request and the profile, not from a setting of the response. */
    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        throw new UnsupportedOperationException("The language cannot be changed through the resolver");
    }

    /**
     * Element by element, because empty and malformed elements should not cost the good ones (RFC 9110,
     * section 5.6.1). The JDK does not treat a tab as whitespace, the RFC does. The sort is stable, so
     * equal weights keep the order of the header.
     */
    private static List<Locale.LanguageRange> parse(List<String> headerLines) {
        List<Locale.LanguageRange> ranges = new ArrayList<>();
        List<String> elements = headerLines.stream().flatMap(line -> Arrays.stream(line.split(",")))
                .filter(element -> !element.isBlank()).limit(MAX_ELEMENTS).toList();
        for (String element : elements) {
            try {
                ranges.addAll(Locale.LanguageRange.parse(element.replace('\t', ' ')));
            } catch (IllegalArgumentException malformed) {
                // says nothing, so it counts as absent
            }
        }
        ranges.sort(Comparator.comparingDouble(Locale.LanguageRange::getWeight).reversed());
        return ranges;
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

    private Optional<Locale> profileLanguage() {
        ProfileLocaleProvider provider = profile.getIfAvailable();
        return provider == null ? Optional.empty()
                : provider.current().flatMap(locale -> ApiLanguages.of(locale.getLanguage()));
    }

    private static String primarySubtag(Locale.LanguageRange range) {
        String tag = range.getRange();
        int dash = tag.indexOf('-');
        return dash < 0 ? tag : tag.substring(0, dash);
    }
}
