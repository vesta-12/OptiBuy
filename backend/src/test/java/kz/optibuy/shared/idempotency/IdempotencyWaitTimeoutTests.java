package kz.optibuy.shared.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;

/** The waiting limit, at 3 seconds; the other idempotency tests wait up to 15 so that they never time out. */
@TestPropertySource(properties = "optibuy.idempotency.wait-timeout=PT3S")
class IdempotencyWaitTimeoutTests extends IdempotencyTestSupport {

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
            assertThat(waitedMillis).isGreaterThanOrEqualTo(2_900).isLessThan(8_000);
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
}
