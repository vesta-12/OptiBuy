package kz.optibuy.sourcing.service.source;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link PageFetcher} that follows the rules of the contract: {@link UrlGuard} before every request (the first one and each
 * redirect), at most {@value #MAX_REDIRECTS} redirects followed by hand, 4 seconds to connect and for every read, at most
 * 512 KB, only {@code text/html}. A refused or failed fetch is "no page"; the log says which kind, never which URL.
 */
public final class SafePageFetcher implements PageFetcher {

    static final int MAX_REDIRECTS = 3;
    static final Duration TIMEOUT = Duration.ofSeconds(4);
    static final int MAX_BYTES = 512 * 1024;

    private static final Logger log = LoggerFactory.getLogger(SafePageFetcher.class);
    private static final Pattern CHARSET = Pattern.compile("(?i)charset\\s*=\\s*\"?([A-Za-z0-9_\\-]+)");

    private final UrlGuard guard;
    private final PageTransport transport;

    public SafePageFetcher(UrlGuard guard, PageTransport transport) {
        this.guard = guard;
        this.transport = transport;
    }

    @Override
    public Optional<String> fetch(String url) {
        try {
            URI current = new URI(url.strip());
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                UrlGuard.Target target = guard.check(current);
                PageTransport.Response response = transport.get(target, TIMEOUT, MAX_BYTES);
                int status = response.status();
                if (status >= 300 && status < 400) {
                    String location = response.headers().get("location");
                    if (location == null || location.isBlank()) {
                        return Optional.empty();
                    }
                    current = current.resolve(new URI(location.strip()));
                    continue;
                }
                if (status / 100 != 2) {
                    return Optional.empty();
                }
                String type = response.headers().getOrDefault("content-type", "").toLowerCase(Locale.ROOT);
                if (!type.startsWith("text/html") && !type.startsWith("application/xhtml+xml")) {
                    return Optional.empty();
                }
                return Optional.of(new String(response.body(), charsetOf(type, response.body())));
            }
            log.debug("A page was not fetched: too many redirects");
            return Optional.empty();
        } catch (UrlGuard.BlockedUrlException e) {
            log.debug("A page was not fetched: {}", e.getMessage());
            return Optional.empty();
        } catch (IOException | URISyntaxException | IllegalArgumentException e) {
            log.debug("A page was not fetched: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static Charset charsetOf(String contentType, byte[] body) {
        Matcher header = CHARSET.matcher(contentType);
        if (header.find()) {
            return forName(header.group(1));
        }
        // a charset in the first KB of the page: <meta charset="windows-1251">
        Matcher meta = CHARSET.matcher(new String(body, 0, Math.min(body.length, 2048), StandardCharsets.ISO_8859_1));
        return meta.find() ? forName(meta.group(1)) : StandardCharsets.UTF_8;
    }

    private static Charset forName(String name) {
        try {
            return Charset.forName(name);
        } catch (IllegalArgumentException e) {
            return StandardCharsets.UTF_8;
        }
    }
}
