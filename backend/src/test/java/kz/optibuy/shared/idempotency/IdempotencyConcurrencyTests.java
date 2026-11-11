package kz.optibuy.shared.idempotency;

import idempotencyprobe.IdempotencyProbe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;

/**
 * Races on a real PostgreSQL. Every test first proves that the requests really overlapped: the first one is held
 * inside its transaction (it has claimed the key and not committed), and the others are seen in {@code pg_locks}
 * waiting for its transaction. Only then is the first one let go.
 */
class IdempotencyConcurrencyTests extends IdempotencyTestSupport {

    @Test
    void theSecondOfTwoIdenticalRequestsWaitsAndGetsTheCommittedResult() throws Exception {
        String key = newKey();
        ApiClient a = ownClient(owner);
        ApiClient b = ownClient(owner);
        gate.close();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request holds the key inside its transaction", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);
            assertThat(gate.arrivals()).as("the second request did not run the operation").isEqualTo(1);

            gate.open();

            MockHttpServletResponse one = await(first);
            MockHttpServletResponse two = await(second);
            assertThat(one.getStatus()).isEqualTo(201);
            assertThat(two.getStatus()).isEqualTo(201);
            assertThat(two.getContentAsByteArray()).isEqualTo(one.getContentAsByteArray());
            assertThat(two.getHeader("Location")).isEqualTo(one.getHeader("Location"));
        }
        assertThat(gate.arrivals()).isEqualTo(1);
        assertThat(noteCount()).isEqualTo(1);
        assertThat(keyRows(owner.id())).isEqualTo(1);
    }

    /**
     * Twelve requests with one key. The pool has four connections (TestcontainersConfiguration): the first request
     * holds one, three wait in PostgreSQL for its transaction, the rest wait for a connection and come later.
     */
    @Test
    void ofTwelveIdenticalRequestsExactlyOneRunsAndAllGetItsResult() throws Exception {
        String key = newKey();
        int requests = 12;
        List<ApiClient> clients = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            clients.add(ownClient(owner));
        }
        gate.close();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> responses = new ArrayList<>();
        try (Observer observer = new Observer()) {
            for (ApiClient client : clients) {
                responses.add(inBackground(() -> {
                    start.await();
                    return post(client, key, notesUri(), held("milk"));
                }));
            }
            start.countDown();
            awaitTrue("one request runs the operation", () -> gate.arrivals() == 1);
            awaitTrue("three requests wait in PostgreSQL for its transaction", () -> observer.transactionWaiters() == 3);
            assertThat(gate.arrivals()).isEqualTo(1);

            gate.open();

            List<byte[]> bodies = new ArrayList<>();
            for (Future<MockHttpServletResponse> response : responses) {
                MockHttpServletResponse done = await(response);
                assertThat(done.getStatus()).isEqualTo(201);
                bodies.add(done.getContentAsByteArray());
            }
            assertThat(bodies).allSatisfy(body -> assertThat(body).isEqualTo(bodies.getFirst()));
        }
        assertThat(gate.arrivals()).isEqualTo(1);
        assertThat(noteCount()).isEqualTo(1);
        assertThat(keyRows(owner.id())).isEqualTo(1);
    }

    @Test
    void aDifferentBodyRacingForTheSameKeyGetsTheReuseError() throws Exception {
        String key = newKey();
        ApiClient a = ownClient(owner);
        ApiClient b = ownClient(owner);
        gate.close();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request holds the key", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("cream")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            gate.open();

            assertThat(await(first).getStatus()).isEqualTo(201);
            MockHttpServletResponse refused = await(second);
            assertThat(refused.getStatus()).isEqualTo(422);
            assertThat(JsonPath.<String>read(refused.getContentAsString(), "$.code")).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        }
        assertThat(noteCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select text from idempotency_probe.note where organization_id = ?", String.class,
                organization)).isEqualTo("milk");
    }

    /** When the first transaction rolls back, the waiting request inherits the key and runs the operation itself. */
    @Test
    void whenTheFirstRollsBackTheWaitingRequestRunsTheOperation() throws Exception {
        String key = newKey();
        ApiClient a = ownClient(owner);
        ApiClient b = ownClient(owner);
        gate.close();
        gate.failNextArrival();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request holds the key", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            gate.open();

            assertThat(await(first).getStatus()).isEqualTo(409);
            MockHttpServletResponse ran = await(second);
            assertThat(ran.getStatus()).isEqualTo(201);
            UUID created = UUID.fromString(JsonPath.read(ran.getContentAsString(), "$.id"));
            assertThat(jdbc.queryForObject("select count(*) from idempotency_probe.note where id = ?", Integer.class, created))
                    .isEqualTo(1);
        }
        assertThat(gate.arrivals()).isEqualTo(2);
        assertThat(noteCount()).isEqualTo(1);
        assertThat(keyRows(owner.id())).isEqualTo(1);
    }


    /** Access is checked again after the wait: a membership removed meanwhile wins over the saved response. */
    @Test
    void aMembershipRemovedWhileWaitingIsCheckedBeforeTheReplay() throws Exception {
        TestUser member = registerAndLogin("idempotency-waiting-member");
        owner.client().post("/api/organizations/" + organization + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        UUID membership = membershipIdOf(owner, organization, member.id());
        String key = newKey();
        ApiClient a = ownClient(member);
        ApiClient b = ownClient(member);
        gate.close();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request holds the key", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            owner.client().delete("/api/organizations/" + organization + "/members/" + membership).andExpect(status().isNoContent());
            gate.open();

            MockHttpServletResponse one = await(first);
            assertThat(one.getStatus()).isEqualTo(201);
            MockHttpServletResponse two = await(second);
            assertThat(two.getStatus()).isEqualTo(404);
            assertThat(two.getContentAsString()).doesNotContain(JsonPath.<String>read(one.getContentAsString(), "$.id"));
        }
        assertThat(noteCount()).isEqualTo(1);
    }

    /** The first attempt rolls back and the waiting request inherits the key: it may run only with access it still has. */
    @Test
    void aMembershipRemovedWhileWaitingIsCheckedBeforeTheInheritedOperationRuns() throws Exception {
        TestUser member = registerAndLogin("idem-heir");
        owner.client().post("/api/organizations/" + organization + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        UUID membership = membershipIdOf(owner, organization, member.id());
        String key = newKey();
        ApiClient a = ownClient(member);
        ApiClient b = ownClient(member);
        gate.close();
        gate.failNextArrival();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request holds the key", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            owner.client().delete("/api/organizations/" + organization + "/members/" + membership).andExpect(status().isNoContent());
            gate.open();

            assertThat(await(first).getStatus()).isEqualTo(409);
            assertThat(await(second).getStatus()).isEqualTo(404);
        }
        assertThat(gate.arrivals()).as("the second request never reached the operation").isEqualTo(1);
        assertThat(noteCount()).isZero();
        assertThat(keyRows(member.id())).isZero();
    }

    /** An access check that reads entities is not fooled by what the first check loaded before the wait. */
    @Test
    void aRoleLoweredWhileWaitingIsSeenEvenByACheckThatReadsEntities() throws Exception {
        TestUser coOwner = registerAndLogin("idempotency-entity-owner");
        owner.client().post("/api/organizations/" + organization + "/members", Map.of("email", coOwner.email(), "role", "OWNER"))
                .andExpect(status().isCreated());
        String uri = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/entity-checked";
        String key = newKey();
        ApiClient a = ownClient(coOwner);
        ApiClient b = ownClient(coOwner);
        gate.close();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, uri, held("milk")));
            awaitTrue("the first request holds the key", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, uri, held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            jdbc.update("update organization_membership set role = 'MEMBER' where organization_id = ? and user_id = ?",
                    organization, coOwner.id());
            gate.open();

            assertThat(await(first).getStatus()).isEqualTo(201);
            MockHttpServletResponse two = await(second);
            assertThat(two.getStatus()).isEqualTo(403);
            assertThat(JsonPath.<String>read(two.getContentAsString(), "$.code")).isEqualTo("ACCESS_DENIED");
        }
        assertThat(noteCount()).isEqualTo(1);
    }

    /** Two requests race for a key whose saved row has expired: the old response is never returned. */
    @Test
    void aRaceOverAnExpiredKeyRunsOnceAndNeverReturnsTheOldResponse() throws Exception {
        String key = newKey();
        String old = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));
        expireKeysOf(owner.id());
        ApiClient a = ownClient(owner);
        ApiClient b = ownClient(owner);
        gate.close();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request deleted the old row and holds the key", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            gate.open();

            MockHttpServletResponse one = await(first);
            MockHttpServletResponse two = await(second);
            assertThat(one.getStatus()).isEqualTo(201);
            assertThat(two.getStatus()).isEqualTo(201);
            assertThat(two.getContentAsString()).isEqualTo(one.getContentAsString()).isNotEqualTo(old);
        }
        assertThat(gate.arrivals()).isEqualTo(1);
        assertThat(noteCount()).isEqualTo(2);
        assertThat(keyRows(owner.id())).isEqualTo(1);
    }

    @Test
    void aRaceOverAnExpiredKeyWhoseFirstAttemptRollsBack() throws Exception {
        String key = newKey();
        String old = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));
        expireKeysOf(owner.id());
        ApiClient a = ownClient(owner);
        ApiClient b = ownClient(owner);
        gate.close();
        gate.failNextArrival();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request deleted the old row and holds the key", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            gate.open();

            assertThat(await(first).getStatus()).isEqualTo(409);
            MockHttpServletResponse two = await(second);
            assertThat(two.getStatus()).isEqualTo(201);
            assertThat(two.getContentAsString()).isNotEqualTo(old);
        }
        assertThat(gate.arrivals()).isEqualTo(2);
        assertThat(noteCount()).isEqualTo(2);
        assertThat(keyRows(owner.id())).isEqualTo(1);
    }

    private void expireKeysOf(UUID userId) {
        jdbc.update("update idempotency_key set created_at = now() - interval '2 days', expires_at = now() - interval '1 second' "
                + "where user_id = ?", userId);
    }

    /** The waiting limit applies to the claim only; the operation keeps the database's own lock settings. */
    @Test
    void theOperationRunsWithoutTheWaitingLimit() throws Exception {
        String uri = "/api/test-idempotency/real/organizations/" + organization + "/lock-timeouts";
        String defaultValue = jdbc.queryForObject("select current_setting('lock_timeout')", String.class);

        owner.client().withHeader(KEY, newKey()).send(org.springframework.http.HttpMethod.POST, uri, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lockTimeout").value(defaultValue));
    }
}
