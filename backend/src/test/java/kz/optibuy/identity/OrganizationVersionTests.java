package kz.optibuy.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.identity.service.OrganizationService;

/** {@code PATCH /api/organizations/{id}}: the state is read back from the database, not taken from the response. */
class OrganizationVersionTests extends IntegrationTestSupport {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    OrganizationService organizations;

    private TestUser owner;
    private UUID organization;
    private String uri;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("version");
        organization = createOrganization(owner, "Before", "CAFE");
        uri = "/api/organizations/" + organization;
    }

    private String storedName() {
        return jdbc.queryForObject("select name from organization where id = ?", String.class, organization);
    }

    private long storedVersion() {
        return jdbc.queryForObject("select version from organization where id = ?", Long.class, organization);
    }

    private void assertUnchanged(String name, long version) {
        assertThat(storedName()).isEqualTo(name);
        assertThat(storedVersion()).isEqualTo(version);
    }

    private ResultActions rename(String name, long version) throws Exception {
        return owner.client().patch(uri, Map.of("name", name, "version", version));
    }

    // ---------------------------------------------------------------- the rule

    @Test
    void theResponseCarriesTheVersion() throws Exception {
        owner.client().get(uri).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void theRightVersionWinsAndTheVersionGoesUp() throws Exception {
        rename("After", 0).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("After"))
                .andExpect(jsonPath("$.version").value(1));

        assertUnchanged("After", 1);
        owner.client().get(uri).andExpect(jsonPath("$.version").value(1));
    }

    /** The scenario of the task: A read version 0, B saved, A saves from the old copy. */
    @Test
    void aStaleVersionChangesNothing() throws Exception {
        rename("From B", 0).andExpect(status().isOk());

        rename("From A", 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"))
                .andExpect(jsonPath("$.detail").value("Объект уже изменён. Обновите его и повторите"));

        assertUnchanged("From B", 1);
    }

    @Test
    void theStaleErrorSpeaksTheLanguageOfTheRequestAndGivesNothingAway() throws Exception {
        rename("From B", 0).andExpect(status().isOk());

        String response = body(owner.client().withHeader("Accept-Language", "kk").patch(uri, Map.of("name", "From A", "version", 0))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Нысан өзгертілген. Оны жаңартып, қайталап көріңіз")));

        assertThat(response).doesNotContain("Stale", "Hibernate", "jakarta", "kz.optibuy");
    }

    @Test
    void aVersionFromTheFutureChangesNothing() throws Exception {
        rename("From the future", 5).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));

        assertUnchanged("Before", 0);
    }

    @Test
    void theSameNameWritesNothingAndTheVersionStays() throws Exception {
        rename("Before", 0).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));

        assertUnchanged("Before", 0);
    }

    @Test
    void aStaleVersionIsAConflictEvenWhenNothingWouldChange() throws Exception {
        rename("After", 0).andExpect(status().isOk());

        rename("After", 0).andExpect(status().isConflict());

        assertUnchanged("After", 1);
    }

    // ---------------------------------------------------------------- invalid input is not a stale version

    @Test
    void aMissingVersionIsAFieldError() throws Exception {
        owner.client().patch(uri, Map.of("name", "After")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("version"));

        assertUnchanged("Before", 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"name\":\"After\",\"version\":null}", "{\"name\":\"After\",\"version\":-1}"})
    void anInvalidValueIsAFieldError(String json) throws Exception {
        owner.client().send(org.springframework.http.HttpMethod.PATCH, uri, json).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("version"));

        assertUnchanged("Before", 0);
    }

    /** Without the configuration of Jackson, 0.5 would be read as version 0 and the write would go through. */
    @ParameterizedTest
    @ValueSource(strings = {"\"0\"", "\"abc\"", "0.5", "0.0", "true", "[0]", "{}", "99999999999999999999"})
    void theWrongTypeIsAMalformedBody(String version) throws Exception {
        owner.client().send(org.springframework.http.HttpMethod.PATCH, uri, "{\"name\":\"After\",\"version\":" + version + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        assertUnchanged("Before", 0);
    }

    // ---------------------------------------------------------------- access comes first

    @Test
    void anOutsiderLearnsNothingAboutTheVersion() throws Exception {
        TestUser outsider = registerAndLogin("version-outsider");
        String right = bodyWithoutRequestId(outsider.client().patch(uri, Map.of("name", "X", "version", 0)).andExpect(status().isNotFound()));
        String wrong = bodyWithoutRequestId(outsider.client().patch(uri, Map.of("name", "X", "version", 7)).andExpect(status().isNotFound()));

        assertThat(right).isEqualTo(wrong);
        assertUnchanged("Before", 0);
    }

    @Test
    void aMemberWithoutThePermissionLearnsNothingAboutTheVersion() throws Exception {
        TestUser member = registerAndLogin("version-member");
        owner.client().post(uri + "/members", Map.of("email", member.email(), "role", "MEMBER")).andExpect(status().isCreated());

        member.client().patch(uri, Map.of("name", "X", "version", 0)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        member.client().patch(uri, Map.of("name", "X", "version", 7)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        assertUnchanged("Before", 0);
    }

    // ---------------------------------------------------------------- races, on a real database

    /**
     * The case the explicit check cannot catch. A holds the row and has not committed. B reads the old
     * row, so its version is right and it passes the check, and only then waits for the row. When A
     * commits, {@code @Version} stops B.
     */
    @Test
    void aRaceAfterTheCheckIsStoppedByTheDatabase() throws Exception {
        // the CSRF token is fetched now: nothing but the write itself should be left for the other thread
        owner.client().get("/api/auth/csrf").andExpect(status().isOk());
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        CompletableFuture<Integer> secondStatus = new CompletableFuture<>();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            transaction.executeWithoutResult(status -> {
                organizations.rename(organization, owner.id(), "From A", 0);
                executor.submit(() -> {
                    try {
                        secondStatus.complete(rename("From B", 0).andReturn().getResponse().getStatus());
                    } catch (Throwable t) {
                        secondStatus.completeExceptionally(t);
                    }
                });
                awaitABlockedQuery();
            });

            assertThat(secondStatus.get(30, TimeUnit.SECONDS)).isEqualTo(409);
        } finally {
            executor.shutdownNow();
        }
        assertUnchanged("From A", 1);
    }

    /**
     * B must really be waiting for the row, or the test would prove nothing about the race. A row waiter
     * holds a tuple lock. This runs on the connection of A, so it asks {@code pg_locks}, which is live:
     * inside a transaction {@code pg_stat_activity} keeps showing what it showed the first time.
     */
    private void awaitABlockedQuery() {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject("""
                    select count(*) from pg_locks
                    where locktype = 'tuple' and granted and relation = 'organization'::regclass""", Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.onSpinWait();
        }
        throw new AssertionError("The second request never waited for the row, so this run proves nothing");
    }

    @Test
    void ofManyRequestsWithTheSameVersionExactlyOneWins() throws Exception {
        int requests = 8;
        List<ApiClient> clients = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            ApiClient copy = owner.client().copyOfSession();
            copy.get(uri).andExpect(status().isOk());
            clients.add(copy);
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(requests);
        List<Future<Integer>> answers = new ArrayList<>();
        try {
            for (int i = 0; i < requests; i++) {
                ApiClient client = clients.get(i);
                String name = "Writer " + i;
                answers.add(executor.submit(() -> {
                    start.await();
                    return client.patch(uri, Map.of("name", name, "version", 0)).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> answer : answers) {
                statuses.add(answer.get(60, TimeUnit.SECONDS));
            }

            assertThat(statuses).containsOnly(200, 409);
            assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
        } finally {
            executor.shutdownNow();
        }
        assertThat(storedVersion()).isEqualTo(1);
        assertThat(storedName()).startsWith("Writer ");
    }
}
