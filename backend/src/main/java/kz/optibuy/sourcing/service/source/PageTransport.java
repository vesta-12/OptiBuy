package kz.optibuy.sourcing.service.source;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * One {@code GET} of a page, to an address that {@link UrlGuard} has already chosen. The seam between the guard and the
 * network: tests of the redirect logic replace it.
 */
public interface PageTransport {

    /**
     * @param headers names in lower case
     * @param truncated the body was longer than the limit and was cut
     */
    record Response(int status, Map<String, String> headers, byte[] body, boolean truncated) {
    }

    Response get(UrlGuard.Target target, Duration timeout, int maxBytes) throws IOException;

    /**
     * The real one: a plain socket to the vetted address (never to the name, so nothing is resolved a second time), TLS with
     * the name for SNI and for the certificate check, HTTP/1.1 with {@code Connection: close}, no compression, no redirects.
     * Connecting and every read are limited by the timeout, and the whole answer by three times that.
     */
    final class Sockets implements PageTransport {

        private static final int MAX_HEADER_BYTES = 16 * 1024;

        @Override
        public Response get(UrlGuard.Target target, Duration timeout, int maxBytes) throws IOException {
            int millis = (int) Math.min(timeout.toMillis(), Integer.MAX_VALUE);
            long deadline = System.nanoTime() + timeout.multipliedBy(3).toNanos();
            Socket plain = new Socket();
            try {
                plain.connect(new InetSocketAddress(target.address(), target.port()), millis);
                plain.setSoTimeout(millis);
                Socket socket = target.https() ? tls(plain, target.host(), target.port()) : plain;
                OutputStream out = socket.getOutputStream();
                out.write(request(target).getBytes(StandardCharsets.US_ASCII));
                out.flush();
                InputStream in = socket.getInputStream();
                return read(in, maxBytes, deadline);
            } finally {
                try {
                    plain.close();
                } catch (IOException ignored) {
                    // nothing left to do
                }
            }
        }

        private static SSLSocket tls(Socket plain, String host, int port) throws IOException {
            SSLSocket socket = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, port, true);
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            if (!host.startsWith("[") && !host.matches("[0-9.]+")) {
                parameters.setServerNames(List.of(new SNIHostName(host)));
            }
            socket.setSSLParameters(parameters);
            socket.startHandshake();
            return socket;
        }

        private static String request(UrlGuard.Target target) {
            URI uri = target.uri();
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            if (uri.getRawQuery() != null) {
                path += "?" + uri.getRawQuery();
            }
            int defaultPort = target.https() ? 443 : 80;
            String host = target.host() + (target.port() == defaultPort ? "" : ":" + target.port());
            return "GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUser-Agent: OptiBuyBot/1.0\r\n"
                    + "Accept: text/html,application/xhtml+xml\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n";
        }

        private static Response read(InputStream in, int maxBytes, long deadline) throws IOException {
            String head = readHead(in, deadline);
            String[] lines = head.split("\r\n");
            String[] status = lines[0].split(" ", 3);
            if (status.length < 2 || !status[0].startsWith("HTTP/")) {
                throw new IOException("not an HTTP answer");
            }
            int code;
            try {
                code = Integer.parseInt(status[1]);
            } catch (NumberFormatException e) {
                throw new IOException("not an HTTP answer");
            }
            Map<String, String> headers = new HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon > 0) {
                    headers.putIfAbsent(lines[i].substring(0, colon).strip().toLowerCase(Locale.ROOT), lines[i].substring(colon + 1).strip());
                }
            }
            boolean chunked = headers.getOrDefault("transfer-encoding", "").toLowerCase(Locale.ROOT).contains("chunked");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            boolean truncated = chunked ? readChunked(in, body, maxBytes, deadline) : readPlain(in, body, maxBytes, deadline);
            return new Response(code, headers, body.toByteArray(), truncated);
        }

        private static String readHead(InputStream in, long deadline) throws IOException {
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int lastFour = 0;
            while (lastFour != 0x0d0a0d0a) {
                checkTime(deadline);
                int b = in.read();
                if (b < 0) {
                    throw new IOException("answer ended in the header");
                }
                head.write(b);
                if (head.size() > MAX_HEADER_BYTES) {
                    throw new IOException("header too long");
                }
                lastFour = (lastFour << 8) | b;
            }
            return head.toString(StandardCharsets.ISO_8859_1).stripTrailing();
        }

        private static boolean readPlain(InputStream in, ByteArrayOutputStream body, int maxBytes, long deadline) throws IOException {
            byte[] buffer = new byte[8192];
            while (true) {
                checkTime(deadline);
                int n = in.read(buffer, 0, Math.min(buffer.length, maxBytes - body.size() + 1));
                if (n < 0) {
                    return false;
                }
                int room = maxBytes - body.size();
                if (n > room) {
                    body.write(buffer, 0, room);
                    return true;
                }
                body.write(buffer, 0, n);
            }
        }

        private static boolean readChunked(InputStream in, ByteArrayOutputStream body, int maxBytes, long deadline) throws IOException {
            while (true) {
                String sizeLine = readLine(in, deadline).strip();
                int semicolon = sizeLine.indexOf(';');
                String hex = semicolon >= 0 ? sizeLine.substring(0, semicolon) : sizeLine;
                int size;
                try {
                    size = Integer.parseInt(hex, 16);
                } catch (NumberFormatException e) {
                    throw new IOException("bad chunk");
                }
                if (size == 0) {
                    return false;
                }
                int room = maxBytes - body.size();
                if (size < 0 || size > room) {
                    // never read more than the limit: a chunk may declare up to 2 GB
                    body.write(in.readNBytes(room));
                    return true;
                }
                byte[] chunk = in.readNBytes(size);
                checkTime(deadline);
                body.write(chunk);
                if (chunk.length < size) {
                    return false;
                }
                readLine(in, deadline);
            }
        }

        private static String readLine(InputStream in, long deadline) throws IOException {
            StringBuilder line = new StringBuilder();
            while (true) {
                checkTime(deadline);
                int b = in.read();
                if (b < 0 || b == '\n') {
                    return line.toString();
                }
                if (b != '\r') {
                    line.append((char) b);
                }
                if (line.length() > 64) {
                    throw new IOException("bad chunk");
                }
            }
        }

        private static void checkTime(long deadline) throws IOException {
            if (System.nanoTime() > deadline) {
                throw new IOException("answer too slow");
            }
        }
    }
}
