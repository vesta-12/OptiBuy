package kz.optibuy.shared.outbound;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Metrics of the outbound queue (B0-10), on the actuator of the management port only ({@code /actuator/metrics}):
 * <ul>
 *   <li>{@code optibuy.outbound.messages{status}} — rows per status; the share of {@code FAILED} among the finished
 *       ones is {@code FAILED / (SENT + FAILED + EXPIRED)} over the retention period;</li>
 *   <li>{@code optibuy.outbound.oldest.due.age} — seconds the most overdue message has been waiting to be claimed:
 *       since the smallest {@code due_at} among {@code PENDING} or {@code PROCESSING} rows that are already due,
 *       0 if none is due; a message waiting out a retry delay does not count; a growing value means nothing is
 *       being sent;</li>
 *   <li>{@code optibuy.outbound.attempts{channel, result}} — attempts of this instance by the status they ended in
 *       ({@code SENT}, {@code PENDING} for a retry, {@code FAILED}, {@code EXPIRED}, {@code STALE}).</li>
 * </ul>
 * The two gauges read the database at most once per {@link #REFRESH}, whoever asks and however often; a failed read
 * gives {@code NaN} until the next one. No tag carries a recipient, a provider's text or anything else unbounded.
 */
class OutboundMetrics implements MeterBinder {

    static final Duration REFRESH = Duration.ofSeconds(30);
    static final List<String> STATUSES = List.of("PENDING", "PROCESSING", "SENT", "FAILED", "EXPIRED");
    private static final List<String> RESULTS = List.of(OutboundStore.SENT, OutboundStore.PENDING, OutboundStore.FAILED,
            OutboundStore.EXPIRED, OutboundProcessor.STALE);
    private static final Logger log = LoggerFactory.getLogger(OutboundMetrics.class);

    /** For tests that build a processor by hand. */
    static final OutboundMetrics NONE = new OutboundMetrics(null, Clock.systemUTC());

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Map<Channel, Map<String, Counter>> attempts = new EnumMap<>(Channel.class);
    private volatile Snapshot snapshot;

    OutboundMetrics(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (String status : STATUSES) {
            Gauge.builder("optibuy.outbound.messages", this, metrics -> metrics.current().count(status))
                    .tag("status", status)
                    .description("Outbound messages in the table, by status")
                    .register(registry);
        }
        Gauge.builder("optibuy.outbound.oldest.due.age", this, metrics -> metrics.current().oldestDueSeconds())
                .baseUnit("seconds")
                .description("Seconds the most overdue message has been waiting to be claimed; growing value means nothing is being sent")
                .register(registry);
        for (Channel channel : Channel.values()) {
            Map<String, Counter> byResult = new HashMap<>();
            for (String result : RESULTS) {
                byResult.put(result, Counter.builder("optibuy.outbound.attempts")
                        .tag("channel", channel.name())
                        .tag("result", result)
                        .description("Send attempts of this instance by the status they ended in")
                        .register(registry));
            }
            attempts.put(channel, byResult);
        }
    }

    /** Called by the processor after each attempt; unknown results are not counted rather than becoming new tags. */
    void attempted(Channel channel, String result) {
        Map<String, Counter> byResult = attempts.get(channel);
        Counter counter = byResult == null ? null : byResult.get(result);
        if (counter != null) {
            counter.increment();
        }
    }

    private Snapshot current() {
        Snapshot last = snapshot;
        Instant now = clock.instant();
        if (last != null && last.readAt().plus(REFRESH).isAfter(now)) {
            return last;
        }
        Snapshot fresh = read(now);
        snapshot = fresh;
        return fresh;
    }

    private Snapshot read(Instant now) {
        if (jdbc == null) {
            return Snapshot.failed(now);
        }
        try {
            Map<String, Double> counts = new HashMap<>();
            for (String status : STATUSES) {
                counts.put(status, 0d);
            }
            jdbc.query("select status, count(*) from outbound_message group by status",
                    row -> {
                        counts.put(row.getString(1), (double) row.getLong(2));
                    });
            Double oldest = jdbc.queryForObject("""
                    select coalesce(extract(epoch from now() - min(due_at)), 0)::float8 from outbound_message
                    where status in ('PENDING', 'PROCESSING') and due_at <= now()""", Double.class);
            return new Snapshot(now, counts, oldest == null ? 0 : oldest);
        } catch (RuntimeException e) {
            log.warn("outbound metrics could not be read: {}", e.getClass().getName());
            return Snapshot.failed(now);
        }
    }

    private record Snapshot(Instant readAt, Map<String, Double> counts, double oldestDueSeconds) {

        static Snapshot failed(Instant at) {
            return new Snapshot(at, Map.of(), Double.NaN);
        }

        double count(String status) {
            return counts.getOrDefault(status, Double.NaN);
        }
    }
}
