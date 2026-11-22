package kz.optibuy.sourcing.service.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** 2GIS, SerpAPI and Brave: URLs that are built and answers that are read, on saved samples; no network. */
class SourcesParsingTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String KEY = "secret-api-key-123";

    /** Records the calls and answers by URL. */
    private static final class FakeHttp implements ExternalHttp {
        final List<String> urls = new ArrayList<>();
        final List<Map<String, String>> headers = new ArrayList<>();
        private final Function<String, String> answers;

        FakeHttp(Function<String, String> answers) {
            this.answers = answers;
        }

        @Override
        public String get(String url, Map<String, String> headers, Duration timeout) throws IOException {
            urls.add(url);
            this.headers.add(headers);
            String answer = answers.apply(url);
            if (answer == null) {
                throw new StatusException(500);
            }
            return answer;
        }

        @Override
        public String postJson(String url, Map<String, String> headers, String json, Duration timeout) {
            throw new AssertionError("not used");
        }
    }

    private static String sample(String name) throws IOException {
        try (var in = SourcesParsingTests.class.getResourceAsStream("/sourcing/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // ------------------------------------------------------------------------------------------ 2GIS

    @Test
    void twoGisAsksPlacesApiForAlmatyWithTheFieldsOfTheContract() throws Exception {
        FakeHttp http = new FakeHttp(url -> url.contains("/2.0/region/search") ? "{\"result\":{\"items\":[{\"id\":\"67\",\"name\":\"Алматы\"}]}}"
                : sampleUnchecked("2gis-items.json"));
        TwoGisSource source = new TwoGisSource(http, JSON, KEY, "", TwoGisSource.DEFAULT_BASE_URL);

        List<RawCandidate> found = source.search("сливки оптом");

        assertThat(http.urls.get(0)).startsWith("https://catalog.api.2gis.com/2.0/region/search?q=").contains("key=" + KEY);
        String items = http.urls.get(1);
        assertThat(items).startsWith("https://catalog.api.2gis.com/3.0/items?q=")
                .contains("q=%D1%81%D0%BB%D0%B8%D0%B2%D0%BA%D0%B8+%D0%BE%D0%BF%D1%82%D0%BE%D0%BC", "region_id=67",
                        "fields=items.contact_groups,items.rubrics,items.address_name", "page_size=10", "key=" + KEY);
        assertThat(found).hasSize(2); // the third item has no name

        RawCandidate alma = found.get(0);
        assertThat(alma.name()).isEqualTo("Алма-Молоко");
        assertThat(alma.address()).isEqualTo("улица Райымбека, 212");
        assertThat(alma.source()).isEqualTo(CandidateSource.TWOGIS);
        assertThat(alma.sourceUrl()).isEqualTo("https://2gis.kz/almaty/firm/70000001012345678");
        assertThat(alma.rubrics()).containsExactly("Молочная продукция", "Продукты питания (оптовая торговля)");
        assertThat(alma.contacts()).containsExactlyInAnyOrder(
                new RawContact(SourcingChannel.PHONE, "+77272345678"), new RawContact(SourcingChannel.PHONE, "+77011234567"),
                new RawContact(SourcingChannel.EMAIL, "sales@alma-moloko.example.kz"),
                new RawContact(SourcingChannel.WEBSITE, "http://alma-moloko.example.kz"),
                new RawContact(SourcingChannel.WHATSAPP, "+77011234567"), new RawContact(SourcingChannel.TELEGRAM, "almamoloko"));
        assertThat(found.get(1).name()).isEqualTo("Кафе «Сливки»");
        assertThat(found.get(1).contacts()).isEmpty();
    }

    @Test
    void theRegionIsFoundOnceAndKept() throws Exception {
        FakeHttp http = new FakeHttp(url -> url.contains("/2.0/region/search") ? "{\"result\":{\"items\":[{\"id\":\"67\"}]}}" : "{\"result\":{\"items\":[]}}");
        TwoGisSource source = new TwoGisSource(http, JSON, KEY, null, TwoGisSource.DEFAULT_BASE_URL);

        source.search("a");
        source.search("b");

        assertThat(http.urls.stream().filter(url -> url.contains("region/search"))).hasSize(1);
    }

    @Test
    void aConfiguredRegionNeedsNoLookup() throws Exception {
        FakeHttp http = new FakeHttp(url -> "{\"result\":{\"items\":[]}}");

        new TwoGisSource(http, JSON, KEY, "99", TwoGisSource.DEFAULT_BASE_URL).search("мука");

        assertThat(http.urls).hasSize(1);
        assertThat(http.urls.get(0)).contains("region_id=99");
    }

    @Test
    void withoutARegionTheCityIsAddedToTheQuery() throws Exception {
        FakeHttp http = new FakeHttp(url -> url.contains("region/search") ? null : "{\"result\":{\"items\":[]}}");

        new TwoGisSource(http, JSON, KEY, "", TwoGisSource.DEFAULT_BASE_URL).search("мука");

        String items = http.urls.get(1);
        assertThat(items).doesNotContain("region_id").contains("q=%D0%BC%D1%83%D0%BA%D0%B0+%D0%90%D0%BB%D0%BC%D0%B0%D1%82%D1%8B");
    }

    @Test
    void aFailureOfTheApiIsAnIoExceptionThatDoesNotRepeatTheKey() {
        FakeHttp http = new FakeHttp(url -> null);
        TwoGisSource source = new TwoGisSource(http, JSON, KEY, "67", TwoGisSource.DEFAULT_BASE_URL);

        assertThatThrownBy(() -> source.search("мука")).isInstanceOf(IOException.class).hasMessageNotContaining(KEY);
        assertThatThrownBy(() -> new TwoGisSource(new FakeHttp(url -> "not json"), JSON, KEY, "67", "https://x").search("a"))
                .isInstanceOf(IOException.class).hasMessageNotContaining(KEY);
        assertThatThrownBy(() -> new TwoGisSource(new FakeHttp(url -> "{\"meta\":{\"code\":403}}"), JSON, KEY, "67", "https://x").search("a"))
                .isInstanceOf(IOException.class);
    }

    @Test
    void twoGisIsEnabledOnlyWithAKey() {
        assertThat(new TwoGisSource(new FakeHttp(url -> ""), JSON, "", "", "https://x").enabled()).isFalse();
        assertThat(new TwoGisSource(new FakeHttp(url -> ""), JSON, null, "", "https://x").enabled()).isFalse();
        assertThat(new TwoGisSource(new FakeHttp(url -> ""), JSON, KEY, "", "https://x").enabled()).isTrue();
    }

    // ------------------------------------------------------------------------------------------ SerpAPI

    @Test
    void serpApiAsksGoogleForKazakhstanInRussianAndReadsTheOrganicResults() throws Exception {
        FakeHttp http = new FakeHttp(url -> sampleUnchecked("serpapi-organic.json"));
        WebSearchSource source = new WebSearchSource(http, JSON, WebSearchSource.Provider.SERPAPI, KEY);

        List<RawCandidate> found = source.search("сливки оптом Алматы поставщик");

        assertThat(http.urls.get(0)).startsWith("https://serpapi.com/search.json?engine=google&q=").contains("gl=kz", "hl=ru", "num=10", "api_key=" + KEY);
        assertThat(found).extracting(RawCandidate::name).containsExactly("Сливки 33% оптом", "Молочный дистрибьютор");
        RawCandidate first = found.get(0);
        assertThat(first.source()).isEqualTo(CandidateSource.WEB);
        assertThat(first.sourceUrl()).isEqualTo("https://almamoloko.example.kz/slivki");
        assertThat(first.contacts()).containsExactlyInAnyOrder(new RawContact(SourcingChannel.PHONE, "+77012345678"),
                new RawContact(SourcingChannel.EMAIL, "opt@almamoloko.example.kz"),
                new RawContact(SourcingChannel.WEBSITE, "https://almamoloko.example.kz/slivki"));
        assertThat(first.snippet()).contains("Сливки 33% 1 л оптом");
        assertThat(found.get(1).contacts()).contains(new RawContact(SourcingChannel.PHONE, "+77273004050"));
    }

    // ------------------------------------------------------------------------------------------ Brave

    @Test
    void braveAsksWithTheTokenInAHeaderAndReadsTheWebResults() throws Exception {
        FakeHttp http = new FakeHttp(url -> sampleUnchecked("brave-web.json"));
        WebSearchSource source = new WebSearchSource(http, JSON, WebSearchSource.Provider.BRAVE, KEY);

        List<RawCandidate> found = source.search("сливки оптом Алматы поставщик");

        assertThat(http.urls.get(0)).startsWith("https://api.search.brave.com/res/v1/web/search?q=").contains("country=KZ", "count=10")
                .doesNotContain(KEY);
        assertThat(http.headers.get(0)).containsEntry("X-Subscription-Token", KEY);
        assertThat(found).extracting(RawCandidate::name).containsExactly("Сливки оптом в Алматы");
        assertThat(found.get(0).contacts()).contains(new RawContact(SourcingChannel.WHATSAPP, "+77052223344"),
                new RawContact(SourcingChannel.EMAIL, "info@molochnyi-dvor.example.kz"));
    }

    @Test
    void theWebSourceIsEnabledOnlyWithAProviderAndAKey() {
        assertThat(new WebSearchSource(new FakeHttp(url -> ""), JSON, WebSearchSource.Provider.NONE, KEY).enabled()).isFalse();
        assertThat(new WebSearchSource(new FakeHttp(url -> ""), JSON, WebSearchSource.Provider.BRAVE, "").enabled()).isFalse();
        assertThat(new WebSearchSource(new FakeHttp(url -> ""), JSON, WebSearchSource.Provider.SERPAPI, KEY).enabled()).isTrue();
    }

    @Test
    void theNameOfAHitIsItsTitleUpToTheFirstSeparator() {
        assertThat(WebSearchSource.nameOf("Сливки оптом | Алма Молоко")).isEqualTo("Сливки оптом");
        assertThat(WebSearchSource.nameOf("Алма Молоко - купить сливки")).isEqualTo("Алма Молоко");
        assertThat(WebSearchSource.nameOf("Название: подробности")).isEqualTo("Название");
        assertThat(WebSearchSource.nameOf("  ")).isEmpty();
        assertThat(WebSearchSource.nameOf("x".repeat(200))).hasSize(80);
    }

    private static String sampleUnchecked(String name) {
        try {
            return sample(name);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
