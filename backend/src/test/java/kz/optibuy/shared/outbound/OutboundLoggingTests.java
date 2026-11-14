package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import kz.optibuy.shared.logging.LogContext;
import kz.optibuy.shared.logging.RequestIds;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * B0-10: the request that queued a message is named in every log line of its attempts, and the queue has metrics.
 */
@ExtendWith(OutputCaptureExtension.class)
class OutboundLoggingTests extends OutboundTestSupport {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void theRequestIdIsStoredWithTheMessageAndLoggedWithEveryAttempt(CapturedOutput output) {
        Instance app = local();
        app.sender().answer(new SendResult.Retry("TIMEOUT", null), new SendResult.Accepted("ref-1"));
        UUID id;
        try (LogContext.Scope ignored = LogContext.with(RequestIds.MDC_KEY, "req-b010-queued")) {
            id = app.enqueueCommitted(email("request-id"));
        }
        assertThat(requestIdOf(id)).isEqualTo("req-b010-queued");

        // the worker runs later, on a thread that never saw the request
        assertThat(MDC.get(RequestIds.MDC_KEY)).isNull();
        app.processor().deliver(claimOnly(app, id));
        makeDue(id);
        app.processor().deliver(claimOnly(app, id));

        List<JsonNode> lines = jsonLines(output).stream()
                .filter(line -> id.toString().equals(line.at("/optibuy/outbound/message_id").asString(null)))
                .toList();
        assertThat(lines).hasSizeGreaterThanOrEqualTo(2);
        assertThat(lines).allSatisfy(line ->
                assertThat(line.at("/http/request/id").asString(null)).isEqualTo("req-b010-queued"));
        assertThat(lines).anySatisfy(line -> assertThat(line.at("/message").asString()).contains("TIMEOUT"));
        assertThat(lines).anySatisfy(line -> assertThat(line.at("/message").asString()).contains("ACCEPTED"));
        // the fields do not stay on the worker's thread after the attempt
        assertThat(MDC.get(RequestIds.MDC_KEY)).isNull();
        assertThat(MDC.get(OutboundProcessor.MESSAGE_ID)).isNull();
    }

    @Test
    void aMessageQueuedOutsideARequestHasNoRequestId(CapturedOutput output) {
        Instance app = local();
        UUID id = app.enqueueCommitted(email("no-request"));
        assertThat(requestIdOf(id)).isNull();

        app.processor().deliver(claimOnly(app, id));
        assertThat(jsonLines(output).stream()
                .filter(line -> id.toString().equals(line.at("/optibuy/outbound/message_id").asString(null))))
                .isNotEmpty()
                .allSatisfy(line -> assertThat(line.at("/http/request/id").isMissingNode()).isTrue());
    }

    @Test
    void anIdThatCouldNotComeFromARequestIsNotStored() {
        Instance app = local();
        UUID id;
        try (LogContext.Scope ignored = LogContext.with(RequestIds.MDC_KEY, "two words")) {
            id = app.enqueueCommitted(email("bad-id"));
        }
        assertThat(requestIdOf(id)).isNull();
    }

    @Test
    void theDatabaseRefusesARequestIdOutsideTheFormat() {
        Instance app = local();
        UUID id = app.enqueueCommitted(email("check"));
        assertThat(rejected("update outbound_message set request_id = 'a b' where id = ?", id)).isTrue();
        assertThat(rejected("update outbound_message set request_id = ? where id = ?", "x".repeat(65), id)).isTrue();
        assertThat(rejected("update outbound_message set request_id = 'ok.id-1_A' where id = ?", id)).isFalse();
    }

    // ---------------------------------------------------------------- metrics

    @Test
    void theGaugesCountTheTableAndAreReadAtMostOncePerRefresh() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-14T10:00:00Z"));
        OutboundMetrics metrics = new OutboundMetrics(jdbc, clock);
        MeterRegistry registry = new SimpleMeterRegistry();
        metrics.bindTo(registry);
        Instance app = local();
        app.enqueueCommitted(email("gauge-1"));
        double before = gauge(registry, "PENDING");
        assertThat(before).isGreaterThanOrEqualTo(1);
        assertThat(registry.get("optibuy.outbound.oldest.due.age").gauge().value()).isGreaterThanOrEqualTo(0);

        app.enqueueCommitted(email("gauge-2"));
        assertThat(gauge(registry, "PENDING")).as("cached within the refresh").isEqualTo(before);

        clock.advance(OutboundMetrics.REFRESH);
        assertThat(gauge(registry, "PENDING")).isEqualTo(before + 1);
        for (String status : OutboundMetrics.STATUSES) {
            assertThat(gauge(registry, status)).as(status).isGreaterThanOrEqualTo(0);
        }
    }

    @Test
    void theOldestDueAgeCountsOnlyWhatIsOverdue() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-14T10:00:00Z"));
        OutboundMetrics metrics = new OutboundMetrics(jdbc, clock);
        MeterRegistry registry = new SimpleMeterRegistry();
        metrics.bindTo(registry);
        UUID id = local().enqueueCommitted(email("old"));
        jdbc.update("update outbound_message set status = 'PENDING', created_at = now() - interval '2 hours',"
                + " due_at = now() + interval '1 hour' where id = ?", id);
        jdbc.update("update outbound_message set due_at = now() + interval '1 hour' where status in ('PENDING', 'PROCESSING')");

        assertThat(registry.get("optibuy.outbound.oldest.due.age").gauge().value())
                .as("an old message waiting out a retry delay is not overdue").isEqualTo(0);

        clock.advance(OutboundMetrics.REFRESH);
        jdbc.update("update outbound_message set due_at = now() - interval '2 hours' where id = ?", id);
        assertThat(registry.get("optibuy.outbound.oldest.due.age").gauge().value())
                .isGreaterThanOrEqualTo(Duration.ofHours(2).toSeconds());
    }

    @Test
    void aFailedReadGivesNaNInsteadOfAnOldOrMadeUpValue() {
        DriverManagerDataSource nowhere = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:1/none", "u", "p");
        OutboundMetrics metrics = new OutboundMetrics(new JdbcTemplate(nowhere), Clock.systemUTC());
        MeterRegistry registry = new SimpleMeterRegistry();
        metrics.bindTo(registry);

        assertThat(gauge(registry, "PENDING")).isNaN();
        assertThat(registry.get("optibuy.outbound.oldest.due.age").gauge().value()).isNaN();
    }

    @Test
    void attemptsAreCountedByChannelAndTheStatusTheyEndedIn() {
        MeterRegistry registry = new SimpleMeterRegistry();
        OutboundMetrics metrics = new OutboundMetrics(jdbc, Clock.systemUTC());
        metrics.bindTo(registry);
        OutboundProperties properties = defaults();
        OutboundCipher cipher = new OutboundCipher(properties);
        OutboundStore store = new OutboundStore(jdbc, transactions);
        FakeSender sender = new FakeSender();
        OutboundProcessor processor = new OutboundProcessor(properties, cipher, store,
                new RetryPolicy(properties.retry(), () -> 0.5), sender, sender, metrics);
        Instance app = new Instance(properties, new OutboundMessages(properties, cipher, store), store, processor, sender,
                jdbc, transactions);
        sender.answer(new SendResult.Retry("TIMEOUT", null), new SendResult.Reject("RECIPIENT_REJECTED"),
                new SendResult.Accepted("ref"));
        UUID retried = app.enqueueCommitted(email("count-1"));
        UUID rejected = app.enqueueCommitted(email("count-2"));
        UUID sent = app.enqueueCommitted(sms("count-3"));
        for (UUID id : List.of(retried, rejected, sent)) {
            processor.deliver(claimOnly(app, id));
        }

        assertThat(attempts(registry, "EMAIL", "PENDING")).isEqualTo(1);
        assertThat(attempts(registry, "EMAIL", "FAILED")).isEqualTo(1);
        assertThat(attempts(registry, "SMS", "SENT")).isEqualTo(1);
        assertThat(attempts(registry, "EMAIL", "SENT")).isZero();
        metrics.attempted(Channel.EMAIL, "SOMETHING_NEW");
        assertThat(registry.find("optibuy.outbound.attempts").tag("result", "SOMETHING_NEW").counter())
                .as("no tag is made up from a value").isNull();
    }

    // ---------------------------------------------------------------- helpers

    /** Claims due messages until this one is among them; the others go back unsent. */
    private ClaimedMessage claimOnly(Instance app, UUID id) {
        ClaimedMessage mine = null;
        for (ClaimedMessage claimed : app.claim(50)) {
            if (claimed.id().equals(id)) {
                mine = claimed;
            } else {
                app.processor().release(claimed);
            }
        }
        assertThat(mine).as("claimed " + id).isNotNull();
        return mine;
    }

    private String requestIdOf(UUID id) {
        return jdbc.queryForObject("select request_id from outbound_message where id = ?", String.class, id);
    }

    private boolean rejected(String sql, Object... args) {
        try {
            jdbc.update(sql, args);
            return false;
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            return true;
        }
    }

    private static double gauge(MeterRegistry registry, String status) {
        return registry.get("optibuy.outbound.messages").tag("status", status).gauge().value();
    }

    private static double attempts(MeterRegistry registry, String channel, String result) {
        return registry.get("optibuy.outbound.attempts").tag("channel", channel).tag("result", result).counter().count();
    }

    private static List<JsonNode> jsonLines(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.startsWith("{")).map(JSON::readTree).toList();
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
