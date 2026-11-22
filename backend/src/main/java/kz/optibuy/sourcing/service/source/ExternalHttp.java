package kz.optibuy.sourcing.service.source;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

/**
 * The calls to the APIs of the sources and of WhatsApp: fixed hosts from the configuration, not addresses from a page. An
 * error text never repeats the URL: it holds an API key.
 */
public interface ExternalHttp {

    /** @return the body of a 2xx answer */
    String get(String url, Map<String, String> headers, Duration timeout) throws IOException;

    /** @return the body of a 2xx answer */
    String postJson(String url, Map<String, String> headers, String json, Duration timeout) throws IOException;

    /** A non-2xx answer. */
    class StatusException extends IOException {

        private static final long serialVersionUID = 1L;

        private final int status;

        public StatusException(int status) {
            super("HTTP " + status);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }
}
