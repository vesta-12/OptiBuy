package kz.optibuy.shared.idempotency;

import idempotencyprobe.IdempotencyProbe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import kz.optibuy.ApiClient;

/**
 * The checks of the other tests, run against deliberately broken designs ({@link BrokenIdempotency}). Each check
 * must pass for the real implementation and fail for the design that lacks its guarantee; a check that passes for
 * both would prove nothing.
 */
class IdempotencyEffectivenessTests extends IdempotencyTestSupport {

    /** Two identical requests at once: does the operation run once? */
    private boolean runsOnceUnderARace(String strategy) throws Exception {
        UUID cafe = createOrganization(owner, "Race " + strategy, "CAFE");
        String uri = notesUri(strategy, cafe);
        String key = newKey();
        ApiClient a = ownClient(owner);
        ApiClient b = ownClient(owner);
        gate.close();
        try (Observer observer = new Observer()) {
            Future<MockHttpServletResponse> first = inBackground(() -> post(a, key, uri, held("milk")));
            awaitTrue("the first request runs the operation", () -> gate.arrivals() == 1);
            Future<MockHttpServletResponse> second = inBackground(() -> post(b, key, uri, held("milk")));
            // either the second waits in PostgreSQL, or it runs the operation as well
            awaitTrue("the second request waits or runs", () -> observer.transactionWaiters() == 1 || gate.arrivals() == 2);
            gate.open();
            await(first);
            await(second);
        }
        return notes.count(cafe) == 1;
    }

    /** A failure at commit after the response was built: is the next attempt free to run? */
    private boolean aFailedCommitSavesNothing(String strategy) throws Exception {
        UUID cafe = createOrganization(owner, "Commit " + strategy, "CAFE");
        String key = newKey();
        int status = post(owner.client(), key, notesUri(strategy, cafe), note(IdempotencyProbe.FAIL_AT_COMMIT))
                .andReturn().getResponse().getStatus();
        int retry = post(owner.client(), key, notesUri(strategy, cafe), note(IdempotencyProbe.FAIL_AT_COMMIT))
                .andReturn().getResponse().getStatus();
        // a retry that "succeeds" although nothing was ever written is the failure
        return status >= 400 && retry >= 400 && notes.count(cafe) == 0;
    }

    /** A removed member replays: is the saved response withheld? */
    private boolean aRemovedMemberGetsNothing(String strategy) throws Exception {
        UUID cafe = createOrganization(owner, "Access " + strategy, "CAFE");
        TestUser member = registerAndLogin("effect-member");
        owner.client().post("/api/organizations/" + cafe + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        String key = newKey();
        post(member.client(), key, notesUri(strategy, cafe), note("milk")).andExpect(status().isCreated());
        UUID membership = membershipIdOf(owner, cafe, member.id());
        owner.client().delete("/api/organizations/" + cafe + "/members/" + membership).andExpect(status().isNoContent());

        return post(member.client(), key, notesUri(strategy, cafe), note("milk")).andReturn().getResponse().getStatus() == 404;
    }

    /** The same key with another body: is it refused? */
    private boolean anotherBodyIsRefused(String strategy) throws Exception {
        UUID cafe = createOrganization(owner, "Body " + strategy, "CAFE");
        String key = newKey();
        post(owner.client(), key, notesUri(strategy, cafe), note("milk")).andExpect(status().isCreated());

        return post(owner.client(), key, notesUri(strategy, cafe), note("cream")).andReturn().getResponse().getStatus() == 422;
    }

    @Test
    void theRealImplementationPassesEveryCheck() throws Exception {
        assertThat(runsOnceUnderARace("real")).isTrue();
        assertThat(aFailedCommitSavesNothing("real")).isTrue();
        assertThat(aRemovedMemberGetsNothing("real")).isTrue();
        assertThat(anotherBodyIsRefused("real")).isTrue();
    }

    @Test
    void aKeySavedOutsideTheTransactionOfTheOperationIsCaught() throws Exception {
        assertThat(runsOnceUnderARace("separate-commit")).as("duplicate effect").isFalse();
        assertThat(aFailedCommitSavesNothing("separate-commit")).as("saved success without effect").isFalse();
    }

    @Test
    void aReplayBeforeTheAccessCheckIsCaught() throws Exception {
        assertThat(aRemovedMemberGetsNothing("no-reauthorize")).isFalse();
    }

    @Test
    void aReplayThatIgnoresTheFingerprintIsCaught() throws Exception {
        assertThat(anotherBodyIsRefused("ignore-fingerprint")).isFalse();
    }
}
