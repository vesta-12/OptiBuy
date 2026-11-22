package kz.optibuy.sourcing.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The tables of the module in SQL ({@code V014__sourcing.sql}). Every read of a request or a candidate names the organization:
 * a cafe never reaches the request of another. The lists inside a candidate (reasons, contacts, channels) are JSON text; the
 * service reads and writes them.
 */
@Repository
public class SourcingStore {

    public record RequestRow(UUID id, UUID organizationId, String query, String quantity, String note, String language,
            UUID categoryId, String message, Instant createdAt) {
    }

    public record CandidateRow(UUID id, UUID requestId, int position, String name, String address, String source,
            String sourceUrl, String reasons, String contacts, String contactedChannels, Instant firstContactedAt) {
    }

    /** A notice that is due: what is needed to send it and nothing else. */
    public record NoticeRow(UUID id, String channel, String recipient, String query, String language, int attempts) {
    }

    private static final RowMapper<RequestRow> REQUEST = (row, n) -> new RequestRow(row.getObject("id", UUID.class),
            row.getObject("organization_id", UUID.class), row.getString("query"), row.getString("quantity"), row.getString("note"),
            row.getString("language"), row.getObject("category_id", UUID.class), row.getString("message"),
            row.getTimestamp("created_at").toInstant());

    private static final RowMapper<CandidateRow> CANDIDATE = (row, n) -> new CandidateRow(row.getObject("id", UUID.class),
            row.getObject("request_id", UUID.class), row.getInt("position"), row.getString("name"), row.getString("address"),
            row.getString("source"), row.getString("source_url"), row.getString("reasons"), row.getString("contacts"),
            row.getString("contacted_channels"),
            row.getTimestamp("first_contacted_at") == null ? null : row.getTimestamp("first_contacted_at").toInstant());

    private final NamedParameterJdbcTemplate jdbc;

    SourcingStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------------------------------ requests

    public void insertRequest(RequestRow request, UUID userId) {
        jdbc.update("""
                insert into sourcing_request (id, organization_id, created_by_user_id, query, quantity, note, language, category_id, message, created_at)
                values (:id, :org, :user, :query, :quantity, :note, :language, :category, :message, :at)""",
                new MapSqlParameterSource().addValue("id", request.id()).addValue("org", request.organizationId())
                        .addValue("user", userId).addValue("query", request.query()).addValue("quantity", request.quantity())
                        .addValue("note", request.note()).addValue("language", request.language())
                        .addValue("category", request.categoryId()).addValue("message", request.message())
                        .addValue("at", Timestamp.from(request.createdAt())));
    }

    public void insertCandidate(CandidateRow candidate) {
        jdbc.update("""
                insert into sourcing_candidate (id, request_id, position, name, address, source, source_url, reasons, contacts)
                values (:id, :request, :position, :name, :address, :source, :url, cast(:reasons as jsonb), cast(:contacts as jsonb))""",
                new MapSqlParameterSource().addValue("id", candidate.id()).addValue("request", candidate.requestId())
                        .addValue("position", candidate.position()).addValue("name", candidate.name())
                        .addValue("address", candidate.address()).addValue("source", candidate.source())
                        .addValue("url", candidate.sourceUrl()).addValue("reasons", candidate.reasons())
                        .addValue("contacts", candidate.contacts()));
    }

    /** The request of this organization; another organization's is not found. */
    public Optional<RequestRow> findRequest(UUID organizationId, UUID requestId) {
        return jdbc.query("select * from sourcing_request where id = :id and organization_id = :org",
                new MapSqlParameterSource().addValue("id", requestId).addValue("org", organizationId), REQUEST).stream().findFirst();
    }

    public List<CandidateRow> candidates(UUID requestId) {
        return jdbc.query("select * from sourcing_candidate where request_id = :request order by position",
                new MapSqlParameterSource("request", requestId), CANDIDATE);
    }

    /** One candidate of a request of this organization, row-locked: the mark and the dedup of the invitation run under it. */
    public Optional<CandidateRow> lockCandidate(UUID organizationId, UUID requestId, UUID candidateId) {
        return jdbc.query("""
                select c.* from sourcing_candidate c join sourcing_request r on r.id = c.request_id
                where c.id = :candidate and c.request_id = :request and r.organization_id = :org for update of c""",
                new MapSqlParameterSource().addValue("candidate", candidateId).addValue("request", requestId)
                        .addValue("org", organizationId), CANDIDATE).stream().findFirst();
    }

    public void markContacted(UUID candidateId, String channelsJson, Instant firstContactedAt) {
        jdbc.update("update sourcing_candidate set contacted_channels = cast(:channels as jsonb), first_contacted_at = :first where id = :id",
                new MapSqlParameterSource().addValue("id", candidateId).addValue("channels", channelsJson)
                        .addValue("first", firstContactedAt == null ? null : Timestamp.from(firstContactedAt)));
    }

    // ------------------------------------------------------------------------------------------ invitations

    /**
     * @return {@code true} if the contact was not in the list and is now; {@code false} if it was already there. A second
     *         transaction that inserts the same hash waits for the first to end, then gets {@code false}: one invitation
     *         per supplier, however many cafes press at once
     */
    public boolean insertContacted(byte[] hash, Instant now) {
        return jdbc.update("insert into sourcing_contacted (contact_hash, first_contacted_at) values (:hash, :at) on conflict do nothing",
                new MapSqlParameterSource().addValue("hash", hash).addValue("at", Timestamp.from(now))) == 1;
    }

    public void insertNotice(UUID id, UUID candidateId, String channel, String recipient, String query, String language,
            Instant sendAfter, Instant now) {
        jdbc.update("""
                insert into sourcing_notice (id, candidate_id, channel, recipient, query, language, send_after, status, attempts, created_at)
                values (:id, :candidate, :channel, :recipient, :query, :language, :after, 'PENDING', 0, :now)""",
                new MapSqlParameterSource().addValue("id", id).addValue("candidate", candidateId).addValue("channel", channel)
                        .addValue("recipient", recipient).addValue("query", query).addValue("language", language)
                        .addValue("after", Timestamp.from(sendAfter)).addValue("now", Timestamp.from(now)));
    }

    /**
     * Takes the notices that are due, in a short transaction: they stay {@code PENDING} but their time moves by {@code lease},
     * so no other worker takes them while this one sends, and one that dies is taken over later. Counts the attempt.
     */
    public List<NoticeRow> claimDueNotices(Instant now, int limit, java.time.Duration lease) {
        return jdbc.query("""
                update sourcing_notice n set send_after = :until, attempts = n.attempts + 1
                where n.id in (select id from sourcing_notice where status = 'PENDING' and send_after <= :now
                               order by send_after limit :limit for update skip locked)
                returning n.id, n.channel, n.recipient, n.query, n.language, n.attempts""",
                new MapSqlParameterSource().addValue("now", Timestamp.from(now)).addValue("until", Timestamp.from(now.plus(lease)))
                        .addValue("limit", limit),
                (row, n) -> new NoticeRow(row.getObject("id", UUID.class), row.getString("channel"), row.getString("recipient"),
                        row.getString("query"), row.getString("language"), row.getInt("attempts")));
    }

    /** Finishes a notice that is still pending: the recipient is erased. */
    public boolean finishNotice(UUID id, String status, Instant now) {
        return jdbc.update("update sourcing_notice set status = :status, recipient = null, finished_at = :now where id = :id and status = 'PENDING'",
                new MapSqlParameterSource().addValue("id", id).addValue("status", status).addValue("now", Timestamp.from(now))) == 1;
    }

    /** After a temporary failure: tries again at {@code at}. */
    public void retryNoticeAt(UUID id, Instant at) {
        jdbc.update("update sourcing_notice set send_after = :at where id = :id and status = 'PENDING'",
                new MapSqlParameterSource().addValue("id", id).addValue("at", Timestamp.from(at)));
    }

    // ------------------------------------------------------------------------------------------ retention

    /** The requests older than the cutoff go with their candidates. The list of contacted contacts stays. */
    public int deleteRequestsBefore(Instant cutoff) {
        return jdbc.update("delete from sourcing_request where created_at < :cutoff", new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }

    public int deleteFinishedNoticesBefore(Instant cutoff) {
        return jdbc.update("delete from sourcing_notice where status <> 'PENDING' and finished_at < :cutoff",
                new MapSqlParameterSource("cutoff", Timestamp.from(cutoff)));
    }
}
