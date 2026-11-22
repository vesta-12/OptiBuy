package kz.optibuy.sourcing.service.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

/** The real socket transport against a server on the loopback (the guard is not in the way: the target is built by hand). */
class PageTransportTests {

    private final PageTransport transport = new PageTransport.Sockets();

    /** Answers once with the bytes and returns the request it got. */
    private CompletableFuture<String> serve(ServerSocket server, byte[] answer, boolean hangAfterAnswer) {
        // a thread of its own: in the common pool a server of another test, still sleeping in hangAfterAnswer, would hold the
        // only worker of a small CI machine, and this one would not accept until the client had timed out
        return CompletableFuture.supplyAsync(() -> {
            try (Socket socket = server.accept()) {
                InputStream in = socket.getInputStream();
                ByteArrayOutputStream request = new ByteArrayOutputStream();
                int last = 0;
                while (last != 0x0d0a0d0a) {
                    int b = in.read();
                    if (b < 0) {
                        break;
                    }
                    request.write(b);
                    last = (last << 8) | b;
                }
                OutputStream out = socket.getOutputStream();
                out.write(answer);
                out.flush();
                if (hangAfterAnswer) {
                    Thread.sleep(5000);
                }
                return request.toString(StandardCharsets.ISO_8859_1);
            } catch (IOException | InterruptedException e) {
                return "error " + e;
            }
        }, task -> Thread.ofVirtual().start(task));
    }

    private UrlGuard.Target target(ServerSocket server, String path) {
        return new UrlGuard.Target(URI.create("http://shop.example.kz" + path), "shop.example.kz", server.getLocalPort(), false,
                InetAddress.getLoopbackAddress());
    }

    @Test
    void itAsksTheAddressItWasGivenAndNamesTheHostInTheRequest() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<String> request = serve(server, ("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: 5\r\n"
                    + "Connection: close\r\n\r\nhello").getBytes(StandardCharsets.ISO_8859_1), false);

            PageTransport.Response response = transport.get(target(server, "/catalog?a=1"), Duration.ofSeconds(2), 1000);

            assertThat(response.status()).isEqualTo(200);
            assertThat(response.headers()).containsEntry("content-type", "text/html");
            assertThat(new String(response.body(), StandardCharsets.UTF_8)).isEqualTo("hello");
            assertThat(response.truncated()).isFalse();
            assertThat(request.get()).startsWith("GET /catalog?a=1 HTTP/1.1\r\n").contains("Host: shop.example.kz:" + server.getLocalPort() + "\r\n")
                    .contains("Accept-Encoding: identity").contains("Connection: close");
        }
    }

    @Test
    void aBodyLongerThanTheLimitIsCutAndSaidSo() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            serve(server, ("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n" + "x".repeat(5000)).getBytes(StandardCharsets.ISO_8859_1), false);

            PageTransport.Response response = transport.get(target(server, "/"), Duration.ofSeconds(2), 1024);

            assertThat(response.body()).hasSize(1024);
            assertThat(response.truncated()).isTrue();
        }
    }

    @Test
    void aChunkedBodyIsJoined() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            serve(server, ("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nContent-Type: text/html\r\n\r\n"
                    + "5\r\nhello\r\n6\r\n world\r\n0\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1), false);

            PageTransport.Response response = transport.get(target(server, "/"), Duration.ofSeconds(2), 1024);

            assertThat(new String(response.body(), StandardCharsets.UTF_8)).isEqualTo("hello world");
        }
    }

    @Test
    void aRedirectIsReturnedNotFollowed() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            serve(server, "HTTP/1.1 301 Moved\r\nLocation: http://127.0.0.1/\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1), false);

            PageTransport.Response response = transport.get(target(server, "/"), Duration.ofSeconds(2), 1024);

            assertThat(response.status()).isEqualTo(301);
            assertThat(response.headers()).containsEntry("location", "http://127.0.0.1/");
        }
    }

    @Test
    void aServerThatSaysNothingIsCutAtTheTimeout() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            serve(server, new byte[0], true);
            long start = System.nanoTime();

            assertThatThrownBy(() -> transport.get(target(server, "/"), Duration.ofMillis(300), 1024)).isInstanceOf(IOException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        }
    }

    @Test
    void somethingThatIsNotHttpIsAnError() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            serve(server, "SSH-2.0-OpenSSH\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1), false);

            assertThatThrownBy(() -> transport.get(target(server, "/"), Duration.ofSeconds(2), 1024)).isInstanceOf(IOException.class);
        }
    }

    @Test
    void aRefusedConnectionIsAnError() throws Exception {
        int port;
        try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = closed.getLocalPort();
        }
        UrlGuard.Target target = new UrlGuard.Target(URI.create("http://shop.example.kz/"), "shop.example.kz", port, false,
                InetAddress.getLoopbackAddress());

        assertThatThrownBy(() -> transport.get(target, Duration.ofSeconds(1), 1024)).isInstanceOf(IOException.class);
    }
}
