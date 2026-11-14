package kz.optibuy.shared.outbound;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The SQL of the queue. Every time comes from the database clock, so instances with drifting clocks agree.
 * <p>
 * Writes after a claim are fenced: they match {@code status = 'PROCESSING' and lease_token = ?}, so a worker whose
 * lease was taken over changes nothing. Whenever a message stops being sendable its ciphertext and key id are
 * erased in the same statement (the table's checks insist on it).
 */
@Component
class OutboundStore {

    static final String SENT = "SENT";
    static final String FAILED = "FAILED";
    static final String EXPIRED = "EXPIRED";
    static final String PENDING = "PENDING";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    @Autowired
    OutboundStore(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Joins the caller's transaction: the row commits or rolls back with the business operation. */
    void insert(UUID id, Channel channel, String category, Locale language, OutboundCipher.Sealed sealed,
            int maxAttempts, Duration timeToLive, String requestId) {
        jdbc.update("""
                insert into outbound_message (id, channel, category, language, status, key_id, payload, attempts,
                                              max_attempts, due_at, created_at, expires_at, request_id)
                values (?, ?, ?, ?, 'PENDING', ?, ?, 0, ?, now(), now(), now() + ? * interval '1 millisecond', ?)""",
                id, channel.name(), category, language.getLanguage(), sealed.keyId(), sealed.bytes(), maxAttempts,
                timeToLive.toMillis(), requestId);
    }

    /**
     * In one short transaction of its own: finishes the due messages that can no longer be sent (time to live over,
     * or the last attempt's lease ran out), then claims up to {@code limit} due ones. {@code SKIP LOCKED} lets
     * workers on other instances take other rows instead of waiting; the new {@code lease_token} is what fences the
     * previous holder of a taken-over message.
     */
    List<ClaimedMessage> claim(int limit, Duration lease, Set<Channel> channels) {
        return transaction.execute(status -> {
            // a claim is milliseconds of work; a stuck one must not hold the scheduler thread or the connection
            jdbc.execute("set local statement_timeout = '10s'");
            jdbc.update("""
                    with doomed as (
                        select id from outbound_message
                        where status in ('PENDING', 'PROCESSING') and due_at <= now()
                          and (expires_at <= now() or attempts >= max_attempts)
                        order by due_at, id
                        limit ?
                        for update skip locked)
                    update outbound_message m set
                        status = case when m.expires_at <= now() then 'EXPIRED' else 'FAILED' end,
                        failure = case when m.expires_at <= now() then coalesce(m.failure, 'EXPIRED')
                                       when m.status = 'PROCESSING' then 'LEASE_EXPIRED'
                                       else coalesce(m.failure, 'ATTEMPTS_EXHAUSTED') end,
                        key_id = null, payload = null, lease_token = null, due_at = null, finished_at = now()
                    from doomed where m.id = doomed.id""", Math.max(limit, 100));
            return jdbc.query("""
                    with picked as (
                        select id from outbound_message
                        where status in ('PENDING', 'PROCESSING') and due_at <= now()
                          and expires_at > now() and attempts < max_attempts
                          and channel = any(?)
                        order by due_at, id
                        limit ?
                        for update skip locked)
                    update outbound_message m set
                        status = 'PROCESSING', lease_token = gen_random_uuid(), attempts = m.attempts + 1,
                        due_at = now() + ? * interval '1 millisecond'
                    from picked where m.id = picked.id
                    returning m.id, m.channel, m.category, m.language, m.key_id, m.payload, m.lease_token, m.attempts,
                              m.max_attempts, m.due_at, m.expires_at, m.request_id""",
                    OutboundStore::claimed, (Object) channels.stream().map(Channel::name).toArray(String[]::new), limit,
                    lease.toMillis());
        });
    }

    /**
     * Gives a claimed message back unsent, as if it had not been claimed: due now, the attempt not counted. For a
     * worker that claimed and then could not start the send (shutting down).
     *
     * @return {@code false} if the lease was taken over meanwhile
     */
    boolean release(ClaimedMessage message) {
        return jdbc.update("""
                update outbound_message set status = 'PENDING', attempts = attempts - 1, lease_token = null, due_at = now()
                where id = ? and status = 'PROCESSING' and lease_token = ?""", message.id(), message.leaseToken()) == 1;
    }

    /** @return {@code false} if the lease was taken over: the result belongs to the new holder */
    boolean markSent(ClaimedMessage message, String providerReference) {
        return jdbc.update("""
                update outbound_message set status = 'SENT', provider_reference = ?, failure = null,
                    key_id = null, payload = null, lease_token = null, due_at = null, finished_at = now()
                where id = ? and status = 'PROCESSING' and lease_token = ?""",
                providerReference, message.id(), message.leaseToken()) == 1;
    }

    /** @return {@code false} if the lease was taken over */
    boolean reject(ClaimedMessage message, String failure) {
        return jdbc.update("""
                update outbound_message set status = 'FAILED', failure = ?,
                    key_id = null, payload = null, lease_token = null, due_at = null, finished_at = now()
                where id = ? and status = 'PROCESSING' and lease_token = ?""",
                failure, message.id(), message.leaseToken()) == 1;
    }

    /**
     * Back to {@code PENDING} after {@code delay}, unless that was the last attempt ({@code FAILED}) or the next one
     * would come too late ({@code EXPIRED}). Either way {@code failure} keeps the code of the attempt that just
     * failed: the status already says the message expired, the code says why it never got through.
     *
     * @return the new status, or {@code null} if the lease was taken over
     */
    String retry(ClaimedMessage message, String failure, Duration delay) {
        List<String> next = jdbc.queryForList("""
                with decided as (
                    select id, case when attempts >= max_attempts then 'FAILED'
                                    when now() + ? * interval '1 millisecond' >= expires_at then 'EXPIRED'
                                    else 'PENDING' end as next
                    from outbound_message where id = ?)
                update outbound_message m set
                    status = d.next,
                    failure = ?,
                    lease_token = null,
                    due_at = case when d.next = 'PENDING' then now() + ? * interval '1 millisecond' end,
                    key_id = case when d.next = 'PENDING' then m.key_id end,
                    payload = case when d.next = 'PENDING' then m.payload end,
                    finished_at = case when d.next = 'PENDING' then null else now() end
                from decided d
                where m.id = d.id and m.status = 'PROCESSING' and m.lease_token = ?
                returning m.status""", String.class,
                delay.toMillis(), message.id(), failure, delay.toMillis(), message.leaseToken());
        return next.isEmpty() ? null : next.getFirst();
    }

    /**
     * Deletes up to {@code batchSize} messages finished more than {@code retention} ago. Only finished rows, which
     * no worker touches any more; {@code SKIP LOCKED} keeps two cleanups from waiting on each other.
     */
    int deleteFinished(Duration retention, int batchSize) {
        return jdbc.update("""
                delete from outbound_message where id in (
                    select id from outbound_message
                    where finished_at is not null and finished_at < now() - ? * interval '1 millisecond'
                    order by finished_at
                    limit ?
                    for update skip locked)""", retention.toMillis(), batchSize);
    }

    private static ClaimedMessage claimed(ResultSet row, int index) throws SQLException {
        return new ClaimedMessage(row.getObject("id", UUID.class), Channel.valueOf(row.getString("channel")),
                row.getString("category"), Locale.of(row.getString("language")), row.getString("key_id"),
                row.getBytes("payload"), row.getObject("lease_token", UUID.class), row.getInt("attempts"),
                row.getInt("max_attempts"), row.getTimestamp("due_at").toInstant(), row.getTimestamp("expires_at").toInstant(),
                row.getString("request_id"));
    }
}
