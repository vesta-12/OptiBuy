package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.TestcontainersConfiguration;
import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * The whole path in a running application, the way the stand runs it: the scheduled worker is on, mail goes over
 * SMTP to Mailpit, SMS stays off. A business transaction queues; the worker alone sends. After the test the worker of
 * this context is stopped: the context stays cached, and its worker must not run beside other tests. The context is
 * not closed ({@code @DirtiesContext}): that would stop the PostgreSQL container all contexts share.
 */
@SpringBootTest(properties = {
        "optibuy.outbound.worker.enabled=true", "optibuy.outbound.worker.poll-interval=PT0.2S",
        "optibuy.outbound.mail.enabled=true", "optibuy.outbound.mail.from=noreply@optibuy.test"})
@Import(TestcontainersConfiguration.class)
class OutboundWorkerMailpitTests {

    static final GenericContainer<?> MAILPIT = new GenericContainer<>(SmtpEmailSenderTests.MAILPIT_IMAGE)
            .withExposedPorts(1025, 8025).waitingFor(Wait.forHttp("/api/v1/info").forPort(8025));

    @DynamicPropertySource
    static void smtp(DynamicPropertyRegistry registry) {
        MAILPIT.start();
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
    }

    @AfterAll
    static void stop() {
        MAILPIT.stop();
    }

    @Autowired
    OutboundMessages queue;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    OutboundWorker worker;

    @AfterEach
    void stopTheWorker() throws InterruptedException {
        worker.destroy();
    }

    @Test
    void aQueuedMessageIsSentByTheWorkerAfterTheCommit() throws Exception {
        assertThat(queue.enabled(Channel.EMAIL)).isTrue();
        assertThat(queue.enabled(Channel.SMS)).isFalse();
        String limitsBefore = jdbc.queryForObject("select md5(coalesce(string_agg(t::text, ',' order by t::text), '')) "
                + "from rate_limit_counter t", String.class);
        String to = "worker-" + UUID.randomUUID() + "@example.test";
        UUID id = new TransactionTemplate(transactions).execute(status -> queue.enqueue(
                OutboundMessage.email(to, "Приглашение", "Вас пригласили в OptiBuy", ApiLanguages.RU, "test.worker", null)));

        OutboundTestSupport.await(() -> "SENT".equals(jdbc.queryForObject("select status from outbound_message where id = ?",
                String.class, id)), Duration.ofSeconds(30), "the worker to send");
        assertThat(jdbc.queryForMap("select payload, key_id, attempts from outbound_message where id = ?", id))
                .containsEntry("payload", null).containsEntry("key_id", null).containsEntry("attempts", 1);

        HttpResponse<String> found = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://"
                + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + "/api/v1/search?query="
                + URLEncoder.encode("to:" + to, StandardCharsets.UTF_8))).build(), HttpResponse.BodyHandlers.ofString());
        List<String> subjects = JsonPath.read(found.body(), "$.messages[*].Subject");
        assertThat(subjects).containsExactly("Приглашение");
        // the worker uses none of the login and registration quotas of B0-08
        assertThat(jdbc.queryForObject("select md5(coalesce(string_agg(t::text, ',' order by t::text), '')) "
                + "from rate_limit_counter t", String.class)).isEqualTo(limitsBefore);
    }
}
