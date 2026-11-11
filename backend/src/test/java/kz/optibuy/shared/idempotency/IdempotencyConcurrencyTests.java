package kz.optibuy.shared.idempotency;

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

    /**
     * Past the waiting limit (3 s here) the second request gets 409 and its transaction is rolled back; the first
     * one is not disturbed, and a later retry gets its result.
     */
    @Test
    void aRequestThatWaitsTooLongGetsAConflictAndALaterRetryGetsTheResult() throws Exception {
        String key = newKey();
        ApiClient a = ownClient(owner);
        ApiClient b = ownClient(owner);
        gate.close();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, notesUri(), held("milk")));
            awaitTrue("the first request holds the key", () -> gate.arrivals() == 1);
            long started = System.nanoTime();
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, notesUri(), held("milk")));
            awaitTrue("the second request waits for the first transaction", () -> observer.transactionWaiters() == 1);

            MockHttpServletResponse timedOut = await(second);
            long waitedMillis = (System.nanoTime() - started) / 1_000_000;
            assertThat(timedOut.getStatus()).isEqualTo(409);
            assertThat(JsonPath.<String>read(timedOut.getContentAsString(), "$.code")).isEqualTo("CONCURRENT_MODIFICATION");
            assertThat(JsonPath.<String>read(timedOut.getContentAsString(), "$.detail"))
                    .isEqualTo("Такой же запрос ещё выполняется. Повторите позже");
            assertThat(waitedMillis).isGreaterThanOrEqualTo(2_900);
            assertThat(observer.transactionWaiters()).as("the timed out transaction is gone").isZero();
            assertThat(first.isDone()).as("the first request is still held").isFalse();

            gate.open();

            MockHttpServletResponse one = await(first);
            assertThat(one.getStatus()).isEqualTo(201);
            MockHttpServletResponse retry = post(b, key, notesUri(), held("milk")).andReturn().getResponse();
            assertThat(retry.getStatus()).isEqualTo(201);
            assertThat(retry.getContentAsByteArray()).isEqualTo(one.getContentAsByteArray());
        }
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
