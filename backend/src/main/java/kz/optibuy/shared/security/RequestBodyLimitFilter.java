package kz.optibuy.shared.security;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import kz.optibuy.shared.api.ErrorCodes;

/**
 * Bounds the body of every request except {@code multipart/*} ({@code optibuy.request.max-body-size}), before
 * anything reads it: Jackson and the body digest of {@code shared.idempotency} hold a whole body in memory.
 * <ul>
 * <li>With {@code Content-Length}: a larger value is refused at once, without reading. Tomcat itself never hands
 * out more bytes than the declared length.</li>
 * <li>Without it (chunked, or HTTP/2 without the header): at most the limit plus one byte is read into memory; a
 * longer body is refused, a shorter one is passed on from that buffer.</li>
 * </ul>
 * The answer is {@code 413 PAYLOAD_TOO_LARGE} in the usual problem format and language. The filter runs before
 * every filter that could read a body (order in {@code SecurityConfig}), so an oversized request costs no form
 * parsing, session or authentication work; for the same reason the {@code 413} carries no CORS headers (cross-origin
 * access is off by default anyway) and sets the security headers itself. Uploads ({@code multipart}) get their own
 * limits with the files ({@code B0-11}).
 * <p>
 * A buffered body (unknown length, at most the limit) is served from memory once; Tomcat's own form parsing would not
 * see it, which does not matter for a JSON API. With 200 Tomcat threads that is at most about 200 MB at once.
 */
final class RequestBodyLimitFilter extends OncePerRequestFilter {

    private final long maxBytes;
    private final ProblemSecurityHandlers problems;

    RequestBodyLimitFilter(long maxBytes, ProblemSecurityHandlers problems) {
        if (maxBytes < 1 || maxBytes > Integer.MAX_VALUE - 1) {
            throw new IllegalArgumentException("The body limit must be between 1 byte and 2 GB: " + maxBytes);
        }
        this.maxBytes = maxBytes;
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String contentType = request.getContentType();
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/")) {
            chain.doFilter(request, response);
            return;
        }
        long declared = request.getContentLengthLong();
        if (declared > maxBytes) {
            refuse(request, response);
            return;
        }
        if (declared >= 0) {
            chain.doFilter(request, response);
            return;
        }
        // unknown length: read no more than one byte past the limit
        byte[] body = request.getInputStream().readNBytes((int) maxBytes + 1);
        if (body.length > maxBytes) {
            refuse(request, response);
            return;
        }
        // no body at all (a GET): the request stays as it was, its stream is already at the end
        chain.doFilter(body.length == 0 ? request : new BufferedBody(request, body), response);
    }

    private void refuse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        // Tomcat drops the connection rather than read a large unread body (maxSwallowSize)
        response.setHeader("Connection", "close");
        // Spring Security's header writer has not run yet
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        problems.write(request, response, HttpStatus.CONTENT_TOO_LARGE, ErrorCodes.PAYLOAD_TOO_LARGE);
    }

    /** The request with its body served from memory. */
    private static final class BufferedBody extends HttpServletRequestWrapper {

        private final byte[] body;

        BufferedBody(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            InputStream bytes = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() throws IOException {
                    return bytes.read();
                }

                @Override
                public int read(byte[] buffer, int offset, int length) throws IOException {
                    return bytes.read(buffer, offset, length);
                }

                @Override
                public boolean isFinished() {
                    try {
                        return bytes.available() == 0;
                    } catch (IOException e) {
                        return true;
                    }
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new IllegalStateException("The body is already in memory; asynchronous reading is not supported");
                }
            };
        }

        @Override
        public java.io.BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(),
                    encoding == null ? java.nio.charset.StandardCharsets.UTF_8.name() : encoding));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
