package kz.optibuy.sourcing.service.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

/** The page fetcher with a fake transport: what it asks the guard, how it follows redirects, what it accepts. */
class SafePageFetcherTests {

    private final List<String> requested = new ArrayList<>();
    private final List<Duration> timeouts = new ArrayList<>();
    private final List<Integer> limits = new ArrayList<>();

    private static final UrlGuard GUARD = new UrlGuard(host -> switch (host) {
        case "private.example" -> new InetAddress[] {InetAddress.getByName("10.0.0.7")};
        default -> new InetAddress[] {InetAddress.getByName("93.184.216.34")};
    });

    private SafePageFetcher fetcher(Function<URI, PageTransport.Response> answers) {
        PageTransport transport = (target, timeout, maxBytes) -> {
            requested.add(target.uri().toString());
            timeouts.add(timeout);
            limits.add(maxBytes);
            return answers.apply(target.uri());
        };
        return new SafePageFetcher(GUARD, transport);
    }

    private static PageTransport.Response html(String body) {
        return new PageTransport.Response(200, Map.of("content-type", "text/html; charset=utf-8"), body.getBytes(StandardCharsets.UTF_8), false);
    }

    private static PageTransport.Response redirect(String to) {
        return new PageTransport.Response(302, Map.of("location", to), new byte[0], false);
    }

    @Test
    void aWebPageIsReadWithTheLimitsOfTheContract() {
        SafePageFetcher fetcher = fetcher(uri -> html("<p>Сливки оптом</p>"));

        assertThat(fetcher.fetch("https://shop.example.kz/")).contains("<p>Сливки оптом</p>");
        assertThat(timeouts).containsExactly(Duration.ofSeconds(4));
        assertThat(limits).containsExactly(512 * 1024);
    }

    @Test
    void thePageIsDecodedWithItsCharset() {
        byte[] body = "<html>Молоко</html>".getBytes(Charset.forName("windows-1251"));
        SafePageFetcher fetcher = fetcher(uri -> new PageTransport.Response(200,
                Map.of("content-type", "text/html; charset=windows-1251"), body, false));

        assertThat(fetcher.fetch("http://shop.example.kz/")).contains("<html>Молоко</html>");
    }

    @Test
    void onlyHtmlIsAccepted() {
        for (String type : List.of("application/json", "application/pdf", "image/png", "application/octet-stream", "")) {
            SafePageFetcher fetcher = fetcher(uri -> new PageTransport.Response(200, Map.of("content-type", type), new byte[] {1}, false));

            assertThat(fetcher.fetch("http://shop.example.kz/")).as(type).isEmpty();
        }
    }

    @Test
    void anErrorStatusIsNoPage() {
        assertThat(fetcher(uri -> new PageTransport.Response(404, Map.of("content-type", "text/html"), new byte[0], false))
                .fetch("http://shop.example.kz/")).isEmpty();
        assertThat(fetcher(uri -> new PageTransport.Response(500, Map.of("content-type", "text/html"), new byte[0], false))
                .fetch("http://shop.example.kz/")).isEmpty();
    }

    @Test
    void aRedirectToAPrivateAddressIsNotFollowed() {
        for (String target : List.of("http://127.0.0.1/admin", "http://localhost/", "http://169.254.169.254/latest/meta-data/",
                "http://private.example/", "http://[::1]/", "http://[::ffff:127.0.0.1]/", "http://2130706433/", "http://10.0.0.1:80/")) {
            requested.clear();
            SafePageFetcher fetcher = fetcher(uri -> uri.getHost().equals("shop.example.kz") ? redirect(target) : html("secret"));

            assertThat(fetcher.fetch("http://shop.example.kz/")).as(target).isEmpty();
            assertThat(requested).as("only the first request went out for " + target).containsExactly("http://shop.example.kz/");
        }
    }

    @Test
    void aRelativeRedirectIsFollowedAndCheckedAgain() {
        SafePageFetcher fetcher = fetcher(uri -> uri.getPath().equals("/") ? redirect("/contacts") : html("<b>ok</b>"));

        assertThat(fetcher.fetch("https://shop.example.kz/")).contains("<b>ok</b>");
        assertThat(requested).containsExactly("https://shop.example.kz/", "https://shop.example.kz/contacts");
    }

    @Test
    void atMostThreeRedirectsAreFollowed() {
        SafePageFetcher fetcher = fetcher(uri -> redirect("/next" + requested.size()));

        assertThat(fetcher.fetch("http://shop.example.kz/")).isEmpty();
        assertThat(requested).hasSize(4); // the page and three redirects; the fourth redirect is not followed

        requested.clear();
        SafePageFetcher threeThenPage = fetcher(uri -> requested.size() <= 3 ? redirect("/next" + requested.size()) : html("done"));
        assertThat(threeThenPage.fetch("http://shop.example.kz/")).contains("done");
    }

    @Test
    void aNameThatResolvesToAPrivateAddressNeverReachesTheTransport() {
        assertThat(fetcher(uri -> html("secret")).fetch("http://private.example/")).isEmpty();
        assertThat(requested).isEmpty();
    }

    @Test
    void forbiddenSchemesPortsAndBrokenUrlsNeverReachTheTransport() {
        SafePageFetcher fetcher = fetcher(uri -> html("x"));
        for (String url : List.of("file:///etc/passwd", "ftp://shop.example.kz/", "http://shop.example.kz:8080/", "http://user:pw@shop.example.kz/",
                "http://", "not a url", "")) {
            assertThat(fetcher.fetch(url)).as(url).isEmpty();
        }
        assertThat(requested).isEmpty();
    }

    @Test
    void aTransportFailureIsNoPage() {
        PageTransport broken = (target, timeout, maxBytes) -> {
            throw new IOException("reset");
        };

        assertThat(new SafePageFetcher(GUARD, broken).fetch("http://shop.example.kz/")).isEmpty();
    }
}
