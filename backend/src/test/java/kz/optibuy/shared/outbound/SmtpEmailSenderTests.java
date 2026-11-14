package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * The SMTP sender over real sockets: a real SMTP server (Mailpit, as on the stand) for acceptance and content, and a
 * scripted one for the answers Mailpit never gives. No message leaves this machine.
 */
class SmtpEmailSenderTests {

    static final String MAILPIT_IMAGE = "axllent/mailpit:v1.27.0";
    static GenericContainer<?> mailpit;
    private final ExecutorService servers = Executors.newCachedThreadPool();

    @BeforeAll
    static void startMailpit() {
        mailpit = new GenericContainer<>(MAILPIT_IMAGE).withExposedPorts(1025, 8025)
                .waitingFor(Wait.forHttp("/api/v1/info").forPort(8025));
        mailpit.start();
    }

    @AfterAll
    static void stopMailpit() {
        mailpit.stop();
    }

    static SmtpEmailSender sender(String host, int port, Duration timeout) {
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost(host);
        mail.setPort(port);
        return new SmtpEmailSender(mail, new OutboundProperties.Mail(true, "noreply@optibuy.test", timeout));
    }

    static String mailpitApi(String path) throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025) + path)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }

    @Test
    void aRealSmtpServerReceivesTheMessageAsSent() throws Exception {
        UUID id = UUID.randomUUID();
        String to = "buyer-" + id + "@example.test";
        SendResult result = sender(mailpit.getHost(), mailpit.getMappedPort(1025), Duration.ofSeconds(10))
                .send(new EmailSender.Email(id, to, "Код входа", "Ваш код: 123456\nНикому его не сообщайте.", ApiLanguages.KK));
        assertThat(result).isEqualTo(new SendResult.Accepted(null));

        String found = mailpitApi("/api/v1/search?query=" + java.net.URLEncoder.encode("to:" + to, StandardCharsets.UTF_8));
        List<String> ids = JsonPath.read(found, "$.messages[*].ID");
        assertThat(ids).hasSize(1);
        String message = mailpitApi("/api/v1/message/" + ids.getFirst());
        assertThat((String) JsonPath.read(message, "$.Subject")).isEqualTo("Код входа");
        assertThat((String) JsonPath.read(message, "$.Text")).contains("Ваш код: 123456");
        assertThat((String) JsonPath.read(message, "$.MessageID")).isEqualTo(id + "@optibuy.test");
        assertThat((String) JsonPath.read(message, "$.From.Address")).isEqualTo("noreply@optibuy.test");
        String headers = mailpitApi("/api/v1/message/" + ids.getFirst() + "/headers");
        assertThat(headers).contains("Content-Language").contains("kk");
    }

    @Test
    void theSameMessageKeepsItsMessageIdOnEveryAttempt() throws Exception {
        UUID id = UUID.randomUUID();
        String to = "again-" + id + "@example.test";
        SmtpEmailSender sender = sender(mailpit.getHost(), mailpit.getMappedPort(1025), Duration.ofSeconds(10));
        for (int i = 0; i < 2; i++) {
            assertThat(sender.send(new EmailSender.Email(id, to, "S", "B", ApiLanguages.RU))).isInstanceOf(SendResult.Accepted.class);
        }
        String found = mailpitApi("/api/v1/search?query=" + java.net.URLEncoder.encode("to:" + to, StandardCharsets.UTF_8));
        List<String> messageIds = JsonPath.read(found, "$.messages[*].MessageID");
        assertThat(messageIds).containsExactly(id + "@optibuy.test", id + "@optibuy.test");
    }

    @Test
    void nobodyListening() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        assertThat(sender("127.0.0.1", port, Duration.ofSeconds(2)).send(email()))
                .isEqualTo(new SendResult.Retry("CONNECTION", null));
    }

    @Test
    void aServerThatNeverAnswersTimesOut() throws Exception {
        try (ServerSocket silent = new ServerSocket(0)) {
            servers.submit(() -> {
                try (Socket accepted = silent.accept()) {
                    Thread.sleep(10_000);
                }
                return null;
            });
            long started = System.nanoTime();
            assertThat(sender("127.0.0.1", silent.getLocalPort(), Duration.ofSeconds(1)).send(email()))
                    .isEqualTo(new SendResult.Retry("TIMEOUT", null));
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
        }
    }

    /**
     * Audit F1: a server that sends one byte just before every read timeout is never cut off by the socket timeout.
     * The whole conversation is cut at six operation timeouts.
     */
    @Test
    void aServerThatDribblesIsCutOffAtTheDeadline() throws Exception {
        try (ServerSocket dribbling = new ServerSocket(0)) {
            servers.submit(() -> {
                try (Socket accepted = dribbling.accept()) {
                    OutputStream out = accepted.getOutputStream();
                    for (int i = 0; i < 200; i++) {
                        out.write('2');
                        out.flush();
                        Thread.sleep(300);
                    }
                }
                return null;
            });
            long started = System.nanoTime();
            assertThat(sender("127.0.0.1", dribbling.getLocalPort(), Duration.ofSeconds(1)).send(email()))
                    .isEqualTo(new SendResult.Retry("TIMEOUT", null));
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isBetween(Duration.ofSeconds(5), Duration.ofSeconds(14));
        }
    }

    /** Audit F1: implicit TLS ({@code smtps}) honours the same limits; Jakarta Mail reads them under its own prefix. */
    @Test
    void smtpsHonoursTheTimeouts() throws Exception {
        try (ServerSocket silent = new ServerSocket(0)) {
            servers.submit(() -> {
                try (Socket accepted = silent.accept()) {
                    Thread.sleep(30_000);
                }
                return null;
            });
            JavaMailSenderImpl mail = new JavaMailSenderImpl();
            mail.setProtocol("smtps");
            mail.setHost("127.0.0.1");
            mail.setPort(silent.getLocalPort());
            SmtpEmailSender sender = new SmtpEmailSender(mail, new OutboundProperties.Mail(true, "noreply@optibuy.test",
                    Duration.ofSeconds(1)));
            long started = System.nanoTime();
            assertThat(sender.send(email())).isEqualTo(new SendResult.Retry("TIMEOUT", null));
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(12));
        }
    }

    /** Re-audit R4: implicit TLS whose handshake dribbles is cut by the deadline, not left to the read timeout. */
    @Test
    void anSmtpsHandshakeThatDribblesIsCutOffAtTheDeadline() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            servers.submit(() -> dribbleTls(server.accept()));
            JavaMailSenderImpl mail = new JavaMailSenderImpl();
            mail.setProtocol("smtps");
            mail.setHost("127.0.0.1");
            mail.setPort(server.getLocalPort());
            long started = System.nanoTime();
            assertThat(new SmtpEmailSender(mail, new OutboundProperties.Mail(true, "noreply@optibuy.test", Duration.ofSeconds(1)))
                    .send(email())).isEqualTo(new SendResult.Retry("TIMEOUT", null));
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isBetween(Duration.ofSeconds(5), Duration.ofSeconds(14));
        }
    }

    /** Re-audit R4: the same after STARTTLS, on a socket the TLS factory wrapped around the plain one. */
    @Test
    void aStarttlsHandshakeThatDribblesIsCutOffAtTheDeadline() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            servers.submit(() -> {
                Socket client = server.accept();
                BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
                OutputStream out = client.getOutputStream();
                reply(out, "220 scripted ESMTP");
                String line;
                while ((line = in.readLine()) != null) {
                    if (line.startsWith("EHLO")) {
                        reply(out, "250-scripted");
                        reply(out, "250 STARTTLS");
                    } else if (line.startsWith("STARTTLS")) {
                        reply(out, "220 go ahead");
                        // like a real server, answer the client's hello: bytes sent earlier could land in the buffer of
                        // the client's line reader, not in its TLS layer, and break the handshake for another reason
                        in.read();
                        return dribbleTls(client);
                    } else {
                        reply(out, "250 ok");
                    }
                }
                return null;
            });
            JavaMailSenderImpl mail = new JavaMailSenderImpl();
            mail.setHost("127.0.0.1");
            mail.setPort(server.getLocalPort());
            mail.getJavaMailProperties().setProperty("mail.smtp.starttls.enable", "true");
            mail.getJavaMailProperties().setProperty("mail.smtp.starttls.required", "true");
            long started = System.nanoTime();
            assertThat(new SmtpEmailSender(mail, new OutboundProperties.Mail(true, "noreply@optibuy.test", Duration.ofSeconds(1)))
                    .send(email())).isEqualTo(new SendResult.Retry("TIMEOUT", null));
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isBetween(Duration.ofSeconds(5), Duration.ofSeconds(14));
        }
    }

    /** A TLS record header that announces 16 KB, then one byte every 300 ms: every read gets something. */
    private static Void dribbleTls(Socket client) throws Exception {
        try (client) {
            OutputStream out = client.getOutputStream();
            out.write(new byte[] {0x16, 0x03, 0x03, 0x40, 0x00});
            for (int i = 0; i < 200; i++) {
                out.write(0x02);
                out.flush();
                Thread.sleep(300);
            }
        }
        return null;
    }

    /** Re-audit R2: the server accepted the message and then never answers QUIT. Still accepted, sent once. */
    @Test
    void anAcceptedMessageStaysAcceptedWhenQuitHangs() throws Exception {
        assertThat(scripted(command -> command.startsWith("QUIT") ? "" : null))
                .isEqualTo(new SendResult.Accepted(null));
    }

    /** Re-audit R5: a policy refusal at RCPT (5.7.x, relay denied) is our account, not the address: retried. */
    @Test
    void aRelayRefusalIsAConfigurationProblem() throws Exception {
        assertThat(scripted(command -> command.startsWith("RCPT") ? "554 5.7.1 Relay access denied" : null))
                .isEqualTo(new SendResult.Retry("PROVIDER_CONFIG", null));
        assertThat(scripted(command -> command.startsWith("RCPT") ? "550 5.1.1 User unknown" : null))
                .isEqualTo(new SendResult.Reject("RECIPIENT_REJECTED"));
    }

    /** Re-audit R3: the TLS of spring.mail.ssl.bundle is kept (wrapped), and ssl.trust, which would be ignored, is refused. */
    @Test
    void theConfiguredTlsIsKept() throws Exception {
        java.util.concurrent.atomic.AtomicInteger created = new java.util.concurrent.atomic.AtomicInteger();
        javax.net.ssl.SSLSocketFactory base = (javax.net.ssl.SSLSocketFactory) javax.net.ssl.SSLSocketFactory.getDefault();
        javax.net.ssl.SSLSocketFactory bundle = new javax.net.ssl.SSLSocketFactory() {
            @Override public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
            @Override public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }
            @Override public Socket createSocket() throws java.io.IOException { created.incrementAndGet(); return base.createSocket(); }
            @Override public Socket createSocket(Socket s, String h, int p, boolean a) throws java.io.IOException { created.incrementAndGet(); return base.createSocket(s, h, p, a); }
            @Override public Socket createSocket(String h, int p) throws java.io.IOException { created.incrementAndGet(); return base.createSocket(h, p); }
            @Override public Socket createSocket(String h, int p, java.net.InetAddress l, int lp) throws java.io.IOException { created.incrementAndGet(); return base.createSocket(h, p, l, lp); }
            @Override public Socket createSocket(java.net.InetAddress h, int p) throws java.io.IOException { created.incrementAndGet(); return base.createSocket(h, p); }
            @Override public Socket createSocket(java.net.InetAddress h, int p, java.net.InetAddress l, int lp) throws java.io.IOException { created.incrementAndGet(); return base.createSocket(h, p, l, lp); }
        };
        try (ServerSocket silent = new ServerSocket(0)) {
            servers.submit(() -> {
                try (Socket accepted = silent.accept()) {
                    Thread.sleep(5_000);
                }
                return null;
            });
            JavaMailSenderImpl mail = new JavaMailSenderImpl();
            mail.setProtocol("smtps");
            mail.setHost("127.0.0.1");
            mail.setPort(silent.getLocalPort());
            mail.getJavaMailProperties().put("mail.smtps.ssl.socketFactory", bundle);
            new SmtpEmailSender(mail, new OutboundProperties.Mail(true, "noreply@optibuy.test", Duration.ofSeconds(1))).send(email());
            assertThat(created.get()).as("sockets made by the configured factory").isPositive();
        }
        JavaMailSenderImpl trusting = new JavaMailSenderImpl();
        trusting.getJavaMailProperties().setProperty("mail.smtp.ssl.trust", "*");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new SmtpEmailSender(trusting,
                new OutboundProperties.Mail(true, "noreply@optibuy.test", Duration.ofSeconds(1))))
                .hasMessageContaining("ssl.bundle");
    }

    @Test
    void theSenderRefusedAtMailFromIsAConfigurationProblem() throws Exception {
        assertThat(scripted(command -> command.startsWith("MAIL FROM") ? "553 5.7.1 Sender address rejected" : null))
                .isEqualTo(new SendResult.Retry("PROVIDER_CONFIG", null));
        assertThat(scripted(command -> command.startsWith("MAIL FROM") ? "530 5.7.0 Authentication required" : null))
                .isEqualTo(new SendResult.Retry("PROVIDER_AUTH", null));
    }

    /** UTF-8 addresses are legitimate (audit F7): sent with SMTPUTF8 to a server that offers it. */
    @Test
    void aUtf8AddressReachesAServerWithSmtputf8() throws Exception {
        UUID id = UUID.randomUUID();
        String to = "получатель-" + id.toString().substring(0, 8) + "@пример.test";
        assertThat(sender(mailpit.getHost(), mailpit.getMappedPort(1025), Duration.ofSeconds(10))
                .send(new EmailSender.Email(id, to, "S", "B", ApiLanguages.RU))).isEqualTo(new SendResult.Accepted(null));
        String found = mailpitApi("/api/v1/messages?limit=50");
        List<String> recipients = JsonPath.read(found, "$.messages[*].To[*].Address");
        assertThat(recipients).contains(to);
    }

    @Test
    void aRecipientRefusedForGood() throws Exception {
        assertThat(scripted(command -> command.startsWith("RCPT") ? "550 5.1.1 No such user" : null))
                .isEqualTo(new SendResult.Reject("RECIPIENT_REJECTED"));
    }

    @Test
    void aRecipientRefusedForNow() throws Exception {
        assertThat(scripted(command -> command.startsWith("RCPT") ? "452 4.2.2 Mailbox full" : null))
                .isEqualTo(new SendResult.Retry("PROVIDER_BUSY", null));
    }

    @Test
    void aMessageRefusedForGood() throws Exception {
        assertThat(scripted(command -> command.equals(".") ? "554 5.7.1 Rejected as spam" : null))
                .isEqualTo(new SendResult.Reject("MESSAGE_REJECTED"));
    }

    @Test
    void aServerBusyAtTheStart() throws Exception {
        assertThat(scripted(command -> command.equals("GREETING") ? "421 4.3.2 Try again later" : null))
                .isIn(new SendResult.Retry("PROVIDER_BUSY", null), new SendResult.Retry("PROVIDER_ERROR", null),
                        new SendResult.Retry("CONNECTION", null));
    }

    private static EmailSender.Email email() {
        return new EmailSender.Email(UUID.randomUUID(), "x@example.test", "S", "B", ApiLanguages.RU);
    }

    /**
     * A minimal SMTP server: {@code answer} may replace the reply to a command ({@code GREETING} for the banner,
     * {@code .} for the end of the data); otherwise it answers like a server that accepts everything.
     */
    private SendResult scripted(Function<String, String> answer) throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            servers.submit(() -> {
                try (Socket client = server.accept();
                        BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII))) {
                    OutputStream out = client.getOutputStream();
                    String greeting = answer.apply("GREETING");
                    reply(out, greeting != null ? greeting : "220 scripted ESMTP");
                    if (greeting != null && !greeting.startsWith("2")) {
                        return null;
                    }
                    boolean data = false;
                    String line;
                    while ((line = in.readLine()) != null) {
                        if (data) {
                            if (line.equals(".")) {
                                data = false;
                                String custom = answer.apply(".");
                                reply(out, custom != null ? custom : "250 2.0.0 queued");
                            }
                            continue;
                        }
                        String custom = answer.apply(line);
                        if (custom != null && custom.isEmpty()) {
                            continue; // no answer at all
                        } else if (custom != null) {
                            reply(out, custom);
                        } else if (line.startsWith("EHLO")) {
                            reply(out, "250 scripted");
                        } else if (line.startsWith("DATA")) {
                            data = true;
                            reply(out, "354 go ahead");
                        } else if (line.startsWith("QUIT")) {
                            reply(out, "221 bye");
                            return null;
                        } else {
                            reply(out, "250 2.0.0 ok");
                        }
                    }
                }
                return null;
            });
            return sender("127.0.0.1", server.getLocalPort(), Duration.ofSeconds(5)).send(email());
        }
    }

    private static void reply(OutputStream out, String line) throws java.io.IOException {
        out.write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }
}
