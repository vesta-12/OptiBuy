package idempotencyprobe;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationMembership;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.idempotency.BrokenIdempotency;
import kz.optibuy.shared.idempotency.Idempotency;
import kz.optibuy.shared.idempotency.IdempotentRequest;
import tools.jackson.databind.json.JsonMapper;

/**
 * Operations that exist only in the tests: no production endpoint needs {@code Idempotency-Key} yet. They use the
 * real {@link Idempotency}, the real {@link OrganizationAccess}, real transactions and a real table, and
 * {@code /notes} can also run one of the deliberately broken designs of {@link BrokenIdempotency}.
 * <p>
 * The business effect is a row in {@code idempotency_probe.note}. The schema is not {@code public}, so the route
 * checks of {@code B0-06}, which fingerprint the public schema, never see it.
 */
@TestConfiguration(proxyBeanMethods = false)
public class IdempotencyProbe {

    public static final String BASE = "/api/test-idempotency";

    /** Text of a note whose transaction fails at commit, after the response was saved. */
    public static final String FAIL_AT_COMMIT = "fail-at-commit";

    @Bean
    Gate idempotencyProbeGate() {
        return new Gate();
    }

    @Bean
    Notes idempotencyProbeNotes(JdbcTemplate jdbc) {
        return new Notes(jdbc);
    }

    @Bean
    BrokenIdempotency brokenIdempotency(JdbcTemplate jdbc, PlatformTransactionManager transactions, JsonMapper json,
            Idempotency real) {
        return new BrokenIdempotency(jdbc, transactions, json, real);
    }

    public record NoteRequest(String text, boolean hold, boolean fail, boolean crash) {
    }

    public record NoteResponse(UUID id, UUID organizationId, String text, UUID createdBy) {
    }

    /**
     * Where a test stops an operation inside its transaction. Every operation that asks to hold counts as an
     * arrival and waits until the test opens the gate; that is how a test knows how many requests really ran the
     * operation at once. {@link #failNextArrival()} makes the next arrival fail after the gate opens.
     */
    public static final class Gate {

        private volatile CountDownLatch open = new CountDownLatch(0);
        private final AtomicInteger arrivals = new AtomicInteger();
        private final AtomicBoolean failNext = new AtomicBoolean();

        public void close() {
            arrivals.set(0);
            failNext.set(false);
            open = new CountDownLatch(1);
        }

        public void open() {
            open.countDown();
        }

        public void failNextArrival() {
            failNext.set(true);
        }

        public int arrivals() {
            return arrivals.get();
        }

        void pass() {
            arrivals.incrementAndGet();
            boolean fail = failNext.getAndSet(false);
            try {
                if (!open.await(60, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("The test never opened the gate");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            if (fail) {
                throw ApiException.conflict(ErrorCodes.CONFLICT, "The probe failed on purpose");
            }
        }
    }

    /** The business table of the probe. */
    public static final class Notes {

        private final JdbcTemplate jdbc;

        Notes(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
            jdbc.execute("create schema if not exists idempotency_probe");
            jdbc.execute("""
                    create table if not exists idempotency_probe.note (
                        id uuid primary key, organization_id uuid not null, text varchar(200) not null, created_by uuid not null)""");
            jdbc.execute("""
                    create or replace function idempotency_probe.fail_at_commit() returns trigger language plpgsql as $$
                    begin
                        if new.text = '%s' then raise exception 'probe: fails at commit' using errcode = 'check_violation'; end if;
                        return null;
                    end $$""".formatted(FAIL_AT_COMMIT));
            jdbc.execute("drop trigger if exists tr_fail_at_commit on idempotency_probe.note");
            jdbc.execute("""
                    create constraint trigger tr_fail_at_commit after insert on idempotency_probe.note
                    deferrable initially deferred for each row execute function idempotency_probe.fail_at_commit()""");
        }

        NoteResponse insert(UUID organizationId, String text, UUID userId) {
            UUID id = UUID.randomUUID();
            jdbc.update("insert into idempotency_probe.note (id, organization_id, text, created_by) values (?, ?, ?, ?)",
                    id, organizationId, text, userId);
            return new NoteResponse(id, organizationId, text, userId);
        }

        String lockTimeout() {
            return jdbc.queryForObject("select current_setting('lock_timeout')", String.class);
        }

        public int count(UUID organizationId) {
            return jdbc.queryForObject("select count(*) from idempotency_probe.note where organization_id = ?", Integer.class,
                    organizationId);
        }
    }

    /** An implementation of the contract of {@link Idempotency#execute}, so that a broken one can take its place. */
    public interface Strategy {
        ResponseEntity<byte[]> execute(IdempotentRequest request, Runnable authorize, Supplier<? extends ResponseEntity<?>> operation);
    }

    /**
     * Registered as a member class of this configuration. The package is outside {@code kz.optibuy}, so the component
     * scan of the application never registers it in another test context.
     */
    @RestController
    static class ProbeController {

        private final Map<String, Strategy> strategies;
        private final OrganizationAccess access;
        private final Notes notes;
        private final Gate gate;
        private final Idempotency idempotency;
        private final EntityManager entityManager;

        ProbeController(Idempotency idempotency, BrokenIdempotency broken, OrganizationAccess access, Notes notes, Gate gate,
                EntityManager entityManager) {
            this.idempotency = idempotency;
            this.entityManager = entityManager;
            this.strategies = Map.of(
                    "real", idempotency::execute,
                    "separate-commit", broken::separateCommit,
                    "no-reauthorize", broken::replayWithoutAuthorization,
                    "ignore-fingerprint", broken::ignoringFingerprint);
            this.access = access;
            this.notes = notes;
            this.gate = gate;
        }

        @PostMapping(BASE + "/{strategy}/organizations/{organizationId}/notes")
        ResponseEntity<byte[]> createNote(@PathVariable String strategy, @PathVariable UUID organizationId,
                @RequestBody NoteRequest body, @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest http) {
            Strategy chosen = strategies.get(strategy);
            if (chosen == null) {
                throw ApiException.notFound("No such strategy");
            }
            return chosen.execute(IdempotentRequest.from(http, user.id(), "test.note-create"),
                    () -> access.require(organizationId, user.id(), Permission.ORGANIZATION_READ),
                    () -> created(note(organizationId, body, user)));
        }

        /** Another operation with the same kind of body: the same key here is another key. */
        @PostMapping(BASE + "/real/organizations/{organizationId}/labels")
        ResponseEntity<byte[]> createLabel(@PathVariable UUID organizationId, @RequestBody NoteRequest body,
                @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest http) {
            return idempotency.execute(IdempotentRequest.from(http, user.id(), "test.label-create"),
                    () -> access.require(organizationId, user.id(), Permission.ORGANIZATION_READ),
                    () -> created(note(organizationId, body, user)));
        }

        /** Needs a permission only an owner has. */
        @PostMapping(BASE + "/real/organizations/{organizationId}/settings")
        ResponseEntity<byte[]> changeSettings(@PathVariable UUID organizationId, @RequestBody NoteRequest body,
                @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest http) {
            return idempotency.execute(IdempotentRequest.from(http, user.id(), "test.settings-change"),
                    () -> access.require(organizationId, user.id(), Permission.ORGANIZATION_UPDATE),
                    () -> ResponseEntity.ok(note(organizationId, body, user)));
        }

        /** No request body and no response body. */
        @PostMapping(BASE + "/real/organizations/{organizationId}/pings")
        ResponseEntity<byte[]> ping(@PathVariable UUID organizationId, @AuthenticationPrincipal AuthenticatedUser user,
                HttpServletRequest http) {
            return idempotency.execute(IdempotentRequest.from(http, user.id(), "test.ping"),
                    () -> access.require(organizationId, user.id(), Permission.ORGANIZATION_READ),
                    () -> {
                        notes.insert(organizationId, "ping", user.id());
                        return ResponseEntity.noContent().build();
                    });
        }

        /**
         * Writes through JPA and does not flush: Hibernate inserts at the commit, after the response was saved. The
         * future operations of B2-08 and B1-18 will work like this.
         */
        @PostMapping(BASE + "/real/organizations/{organizationId}/jpa-organizations")
        ResponseEntity<byte[]> createWithJpa(@PathVariable UUID organizationId, @RequestBody NoteRequest body,
                @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest http) {
            return idempotency.execute(IdempotentRequest.from(http, user.id(), "test.jpa-create"),
                    () -> access.require(organizationId, user.id(), Permission.ORGANIZATION_READ),
                    () -> {
                        Organization created = new Organization("JPA " + body.text(), OrganizationType.CAFE);
                        entityManager.persist(created);
                        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", created.getId()));
                    });
        }

        /**
         * An access check that reads a managed entity. Inside one persistence context a second query would return
         * the instance already loaded, with the role it had before the wait, unless the context is cleared.
         */
        @PostMapping(BASE + "/real/organizations/{organizationId}/entity-checked")
        ResponseEntity<byte[]> entityChecked(@PathVariable UUID organizationId, @RequestBody NoteRequest body,
                @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest http) {
            return idempotency.execute(IdempotentRequest.from(http, user.id(), "test.entity-checked"),
                    () -> {
                        OrganizationMembership membership = entityManager.createQuery("""
                                select m from OrganizationMembership m where m.organization.id = :organization and m.user.id = :user""",
                                OrganizationMembership.class)
                                .setParameter("organization", organizationId).setParameter("user", user.id())
                                .getResultStream().findFirst()
                                .orElseThrow(() -> ApiException.notFound("Organization not found"));
                        if (membership.getRole() != MembershipRole.OWNER) {
                            throw ApiException.accessDenied();
                        }
                    },
                    () -> created(note(organizationId, body, user)));
        }

        /** Reports the lock timeout the operation itself runs with. */
        @PostMapping(BASE + "/real/organizations/{organizationId}/lock-timeouts")
        ResponseEntity<byte[]> lockTimeout(@PathVariable UUID organizationId, @AuthenticationPrincipal AuthenticatedUser user,
                HttpServletRequest http) {
            return idempotency.execute(IdempotentRequest.from(http, user.id(), "test.lock-timeout"),
                    () -> access.require(organizationId, user.id(), Permission.ORGANIZATION_READ),
                    () -> ResponseEntity.ok(Map.of("lockTimeout", notes.lockTimeout())));
        }

        /** An operation that tries to send a cookie: refused, because a replay would have to repeat it. */
        @PostMapping(BASE + "/real/organizations/{organizationId}/cookies")
        ResponseEntity<byte[]> cookie(@PathVariable UUID organizationId, @RequestBody NoteRequest body,
                @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest http) {
            return idempotency.execute(IdempotentRequest.from(http, user.id(), "test.cookie"),
                    () -> access.require(organizationId, user.id(), Permission.ORGANIZATION_READ),
                    () -> ResponseEntity.ok().header("Set-Cookie", "stolen=1").body(note(organizationId, body, user)));
        }

        private NoteResponse note(UUID organizationId, NoteRequest body, AuthenticatedUser user) {
            if (body.hold()) {
                gate.pass();
            }
            NoteResponse note = notes.insert(organizationId, body.text(), user.id());
            if (body.fail()) {
                throw ApiException.conflict(ErrorCodes.CONFLICT, "The probe failed on purpose");
            }
            if (body.crash()) {
                throw new IllegalStateException("The probe crashed on purpose: secret-internal-detail");
            }
            return note;
        }

        private static ResponseEntity<NoteResponse> created(NoteResponse note) {
            return ResponseEntity.status(HttpStatus.CREATED).location(URI.create(BASE + "/notes/" + note.id())).body(note);
        }
    }

    /** How long a test waits for something that must happen. */
    public static final Duration PATIENCE = Duration.ofSeconds(20);
}
