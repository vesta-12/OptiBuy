package kz.optibuy.sourcing.service.source;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The 2GIS directory, Places API 3.0: {@code GET /3.0/items?q=...&fields=items.contact_groups,items.rubrics,items.address_name}
 * limited to Almaty. The region is the configured {@code region-id} or found once with {@code /2.0/region/search?q=Алматы}; if
 * neither works, the word "Алматы" is added to the query. Contacts need a separate permission of the key: a key without it
 * gives candidates without contacts, and the search then looks for their phones on the web.
 * <p>
 * The key is a secret: it is in the URL, so no error and no log line repeats the URL.
 */
public final class TwoGisSource implements SupplierSource {

    public static final String DEFAULT_BASE_URL = "https://catalog.api.2gis.com";
    static final String CITY = "Алматы";
    static final int PAGE_SIZE = 10;
    private static final Duration TIMEOUT = Duration.ofSeconds(6);
    private static final Duration REGION_RETRY = Duration.ofHours(1);
    private static final Pattern FIRM_ID = Pattern.compile("^(\\d{5,})");
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");
    private static final Logger log = LoggerFactory.getLogger(TwoGisSource.class);

    private final ExternalHttp http;
    private final JsonMapper json;
    private final String apiKey;
    private final String baseUrl;
    private volatile String regionId;
    private volatile long regionFailedAt;

    public TwoGisSource(ExternalHttp http, JsonMapper json, String apiKey, String configuredRegionId, String baseUrl) {
        this.http = http;
        this.json = json;
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.baseUrl = baseUrl;
        this.regionId = configuredRegionId == null || configuredRegionId.isBlank() ? null : configuredRegionId.strip();
    }

    @Override
    public CandidateSource kind() {
        return CandidateSource.TWOGIS;
    }

    @Override
    public boolean enabled() {
        return !apiKey.isEmpty();
    }

    @Override
    public List<RawCandidate> search(String query) throws IOException {
        String region = region();
        String q = region == null ? query + " " + CITY : query;
        String url = baseUrl + "/3.0/items?q=" + encode(q) + (region == null ? "" : "&region_id=" + encode(region))
                + "&fields=items.contact_groups,items.rubrics,items.address_name&page_size=" + PAGE_SIZE + "&key=" + encode(apiKey);
        return parse(http.get(url, Map.of(), TIMEOUT));
    }

    /** The region of Almaty: configured, or found once; a failed lookup is not repeated for an hour. */
    private String region() {
        String known = regionId;
        if (known != null) {
            return known;
        }
        if (regionFailedAt != 0 && System.nanoTime() - regionFailedAt < REGION_RETRY.toNanos()) {
            return null;
        }
        try {
            String body = http.get(baseUrl + "/2.0/region/search?q=" + encode(CITY) + "&key=" + encode(apiKey), Map.of(), TIMEOUT);
            JsonNode items = json.readTree(body).path("result").path("items");
            for (JsonNode item : items) {
                String id = item.path("id").asString();
                if (id != null && !id.isBlank()) {
                    regionId = id;
                    return id;
                }
            }
        } catch (IOException | RuntimeException e) {
            log.debug("The 2GIS region of Almaty was not found: {}", e.getClass().getSimpleName());
        }
        regionFailedAt = Math.max(1, System.nanoTime());
        return null;
    }

    /** The items of a Places API 3.0 answer. Public for the test on a saved sample. */
    List<RawCandidate> parse(String body) throws IOException {
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (RuntimeException e) {
            throw new IOException("unreadable answer");
        }
        int code = root.path("meta").path("code").asInt(200);
        if (code != 200 && code != 404) {
            throw new IOException("2GIS code " + code);
        }
        List<RawCandidate> found = new ArrayList<>();
        for (JsonNode item : root.path("result").path("items")) {
            String name = text(item, "name");
            if (name.isBlank()) {
                continue;
            }
            List<String> rubrics = new ArrayList<>();
            for (JsonNode rubric : item.path("rubrics")) {
                String rubricName = text(rubric, "name");
                if (!rubricName.isBlank()) {
                    rubrics.add(rubricName);
                }
            }
            String address = text(item, "address_name");
            found.add(new RawCandidate(name.strip(), address.isBlank() ? null : address.strip(), cardUrl(text(item, "id")),
                    CandidateSource.TWOGIS, rubrics, contacts(item.path("contact_groups")), "", ""));
        }
        return found;
    }

    private static String cardUrl(String id) {
        java.util.regex.Matcher firm = FIRM_ID.matcher(id);
        return firm.find() ? "https://2gis.kz/almaty/firm/" + firm.group(1) : null;
    }

    /** Lenient: the type names of 2GIS are matched by their meaning, and what is not understood is left out. */
    static List<RawContact> contacts(JsonNode groups) {
        Set<RawContact> found = new LinkedHashSet<>();
        for (JsonNode group : groups) {
            for (JsonNode contact : group.path("contacts")) {
                String type = text(contact, "type").toLowerCase(Locale.ROOT);
                String given = text(contact, "value").strip();
                String value = given.isEmpty() ? text(contact, "text").strip() : given;
                if (value.isEmpty()) {
                    continue;
                }
                if (type.contains("whatsapp")) {
                    ContactExtractor.extract(value).stream().filter(c -> c.channel() == SourcingChannel.WHATSAPP).findFirst()
                            .ifPresentOrElse(found::add, () -> Phones.normalize(value)
                                    .ifPresent(phone -> found.add(new RawContact(SourcingChannel.WHATSAPP, phone))));
                } else if (type.contains("telegram")) {
                    handle(value).ifPresent(handle -> found.add(new RawContact(SourcingChannel.TELEGRAM, handle)));
                } else if (type.contains("phone") || type.equals("tel")) {
                    Phones.normalize(value).ifPresent(phone -> found.add(new RawContact(SourcingChannel.PHONE, phone)));
                } else if (type.contains("email") || type.contains("mail")) {
                    String address = value.toLowerCase(Locale.ROOT).replaceFirst("^mailto:", "");
                    if (EMAIL.matcher(address).matches()) {
                        found.add(new RawContact(SourcingChannel.EMAIL, address));
                    }
                } else if (type.contains("website") || type.equals("site") || type.equals("url")) {
                    website(value).ifPresent(url -> found.add(new RawContact(SourcingChannel.WEBSITE, url)));
                }
            }
        }
        return List.copyOf(found);
    }

    static java.util.Optional<String> website(String value) {
        String url = value.strip();
        if (url.isEmpty() || url.contains(" ") || url.length() > 300) {
            return java.util.Optional.empty();
        }
        if (!url.matches("(?i)^[a-z][a-z0-9+.\\-]*://.*")) {
            url = "https://" + url;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") ? java.util.Optional.of(url) : java.util.Optional.empty();
    }

    static java.util.Optional<String> handle(String value) {
        String handle = value.strip().replaceFirst("(?i)^(?:https?://)?(?:t\\.me|telegram\\.me)/", "").replaceFirst("^@", "");
        return handle.matches("[A-Za-z][A-Za-z0-9_]{4,31}") ? java.util.Optional.of(handle.toLowerCase(Locale.ROOT))
                : java.util.Optional.empty();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.asString() : "";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
