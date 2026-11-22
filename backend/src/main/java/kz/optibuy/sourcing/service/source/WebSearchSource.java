package kz.optibuy.sourcing.service.source;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Web search for suppliers: Google through SerpAPI ({@code engine=google}, Kazakhstan, Russian) or Brave Search. The Google
 * Custom Search JSON API is not used: it is closed to new clients and is switched off on 2027-01-01 (D-36).
 * <p>
 * A hit becomes a candidate: the name is the title of the page up to the first separator, the contacts come from the title
 * and the snippet, the page itself is a web site contact. Pages of marketplaces, social networks and directories are not
 * candidates: they name no supplier. The API key is in the URL or a header; no error and no log line repeats it.
 */
public final class WebSearchSource implements SupplierSource {

    /** {@code none} disables the source. */
    public enum Provider { NONE, SERPAPI, BRAVE }

    static final int RESULTS = 10;
    private static final Duration TIMEOUT = Duration.ofSeconds(6);
    private static final int MAX_NAME = 80;
    private static final Set<String> NOT_A_SUPPLIER = Set.of("olx.kz", "kaspi.kz", "krisha.kz", "2gis.kz", "2gis.ru", "2gis.com",
            "instagram.com", "facebook.com", "vk.com", "ok.ru", "youtube.com", "tiktok.com", "twitter.com", "x.com", "pinterest.com",
            "wikipedia.org", "linkedin.com", "t.me", "wa.me", "telegram.me", "yandex.kz", "yandex.ru", "google.com", "google.kz",
            "avito.ru", "ozon.ru", "wildberries.ru", "hh.kz", "hh.ru", "tripadvisor.ru", "tripadvisor.com", "wikimapia.org");

    private final ExternalHttp http;
    private final JsonMapper json;
    private final Provider provider;
    private final String apiKey;
    private final String serpApiBase;
    private final String braveBase;

    public WebSearchSource(ExternalHttp http, JsonMapper json, Provider provider, String apiKey) {
        this(http, json, provider, apiKey, "https://serpapi.com", "https://api.search.brave.com");
    }

    WebSearchSource(ExternalHttp http, JsonMapper json, Provider provider, String apiKey, String serpApiBase, String braveBase) {
        this.http = http;
        this.json = json;
        this.provider = provider;
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.serpApiBase = serpApiBase;
        this.braveBase = braveBase;
    }

    @Override
    public CandidateSource kind() {
        return CandidateSource.WEB;
    }

    @Override
    public boolean enabled() {
        return provider != Provider.NONE && !apiKey.isEmpty();
    }

    @Override
    public List<RawCandidate> search(String query) throws IOException {
        String q = URLEncoder.encode(query, StandardCharsets.UTF_8);
        return switch (provider) {
            case SERPAPI -> parseSerpApi(http.get(serpApiBase + "/search.json?engine=google&q=" + q + "&gl=kz&hl=ru&num=" + RESULTS
                    + "&api_key=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8), Map.of(), TIMEOUT));
            case BRAVE -> parseBrave(http.get(braveBase + "/res/v1/web/search?q=" + q + "&country=KZ&count=" + RESULTS,
                    Map.of("X-Subscription-Token", apiKey), TIMEOUT));
            case NONE -> List.of();
        };
    }

    /** {@code organic_results[] {title, link, snippet}}. */
    List<RawCandidate> parseSerpApi(String body) throws IOException {
        return hits(body, "organic_results", "title", "link", "snippet", false);
    }

    /** {@code web.results[] {title, url, description}}. */
    List<RawCandidate> parseBrave(String body) throws IOException {
        return hits(body, "results", "title", "url", "description", true);
    }

    private List<RawCandidate> hits(String body, String listField, String titleField, String linkField, String snippetField,
            boolean underWeb) throws IOException {
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (RuntimeException e) {
            throw new IOException("unreadable answer");
        }
        JsonNode list = underWeb ? root.path("web").path(listField) : root.path(listField);
        List<RawCandidate> found = new ArrayList<>();
        for (JsonNode hit : list) {
            String title = text(hit, titleField);
            String link = text(hit, linkField);
            String snippet = text(hit, snippetField);
            String host = host(link);
            if (host == null || blocked(host)) {
                continue;
            }
            String name = nameOf(title);
            if (name.isEmpty()) {
                continue;
            }
            List<RawContact> contacts = new ArrayList<>(ContactExtractor.extract(title + " " + snippet));
            contacts.add(new RawContact(SourcingChannel.WEBSITE, link));
            found.add(new RawCandidate(name, null, link, CandidateSource.WEB, List.of(), contacts, title + " " + snippet, ""));
        }
        return found;
    }

    /** The title up to the first separator: "Сливки оптом | Алма Молоко" would still be cut at the bar, which is the best of the cheap rules. */
    static String nameOf(String title) {
        String name = title == null ? "" : title.strip();
        int cut = -1;
        for (String separator : new String[] {" | ", " — ", " – ", " - ", " · ", " :: ", ": "}) {
            int at = name.indexOf(separator);
            if (at > 0 && (cut < 0 || at < cut)) {
                cut = at;
            }
        }
        if (cut > 0) {
            name = name.substring(0, cut).strip();
        }
        name = name.replaceAll("\\s+", " ");
        return name.length() > MAX_NAME ? name.substring(0, MAX_NAME).strip() : name;
    }

    static String host(String link) {
        try {
            URI uri = new URI(link.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https") || uri.getHost() == null) {
                return null;
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean blocked(String host) {
        return NOT_A_SUPPLIER.stream().anyMatch(blocked -> host.equals(blocked) || host.endsWith("." + blocked));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.asString() : "";
    }
}
