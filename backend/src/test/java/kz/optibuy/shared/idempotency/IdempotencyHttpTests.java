package kz.optibuy.shared.idempotency;

import idempotencyprobe.IdempotencyProbe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;

/** Idempotency as a client sees it: the real session, CSRF, access checks and database. */
class IdempotencyHttpTests extends IdempotencyTestSupport {

    @Autowired
    Idempotency idempotency;

    @Autowired
    PlatformTransactionManager transactions;

    // ---------------------------------------------------------------- the first request and its replay

    @Test
    void theFirstRequestRunsAndTheRetryGetsTheSameResponseWithoutRunningAgain() throws Exception {
        String key = newKey();
        MockHttpServletResponse first = post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated())
                .andReturn().getResponse();
        MockHttpServletResponse retry = post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated())
                .andReturn().getResponse();

        assertThat(retry.getContentAsByteArray()).isEqualTo(first.getContentAsByteArray());
        assertThat(retry.getHeader("Location")).isEqualTo(first.getHeader("Location")).startsWith(IdempotencyProbe.BASE + "/notes/");
        assertThat(retry.getContentType()).isEqualTo(first.getContentType()).isEqualTo("application/json");
        assertThat(JsonPath.<String>read(first.getContentAsString(), "$.text")).isEqualTo("milk");
        assertThat(noteCount()).isEqualTo(1);
        assertThat(keyRows(owner.id())).isEqualTo(1);
    }

    /** The response of a replay is written by the filters again: security headers stay, nothing of the first one is copied. */
    @Test
    void aReplayKeepsTheSecurityHeadersOfTheCurrentResponse() throws Exception {
        String key = newKey();
        post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated());

        MockHttpServletResponse retry = post(owner.client(), key, notesUri(), note("milk")).andReturn().getResponse();

        assertThat(retry.getHeader("Content-Security-Policy")).isEqualTo("default-src 'none'; frame-ancestors 'none'");
        assertThat(retry.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(retry.getHeaderNames()).doesNotContain("Set-Cookie");
    }

    /** "The client lost the response": a new session of the same user still gets the result. */
    @Test
    void anotherSessionOfTheSameUserGetsTheSavedResponse() throws Exception {
        String key = newKey();
        String first = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));

        ApiClient newSession = newClient();
        newSession.post("/api/auth/login", Map.of("email", owner.email(), "password", PASSWORD)).andExpect(status().isOk());
        String retry = body(post(newSession, key, notesUri(), note("milk")).andExpect(status().isCreated()));

        assertThat(retry).isEqualTo(first);
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    void anEmptyResponseIsReplayedEmpty() throws Exception {
        String key = newKey();
        String uri = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/pings";
        MockHttpServletResponse first = owner.client().withHeader(KEY, key).send(HttpMethod.POST, uri, null)
                .andExpect(status().isNoContent()).andReturn().getResponse();
        MockHttpServletResponse retry = owner.client().withHeader(KEY, key).send(HttpMethod.POST, uri, null)
                .andExpect(status().isNoContent()).andReturn().getResponse();

        assertThat(first.getContentAsByteArray()).isEmpty();
        assertThat(retry.getContentAsByteArray()).isEmpty();
        assertThat(retry.getContentType()).isNull();
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    void theKeyIsAUuidInAnyCase() throws Exception {
        String key = newKey();
        String first = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));

        String upper = body(post(owner.client(), key.toUpperCase(), notesUri(), note("milk")).andExpect(status().isCreated()));

        assertThat(upper).isEqualTo(first);
        assertThat(noteCount()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- the same key for a different request

    @Test
    void aDifferentBodyWithTheSameKeyIsRefusedAndChangesNothing() throws Exception {
        String key = newKey();
        String first = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));

        post(owner.client(), key, notesUri(), note("cream")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"))
                .andExpect(jsonPath("$.detail").value("Этот Idempotency-Key уже использован с другим запросом"));

        assertThat(noteCount()).isEqualTo(1);
        assertThat(body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()))).isEqualTo(first);
    }

    /** The fingerprint is the raw body: the same JSON written differently is a different request (B0-07.md). */
    @Test
    void theSameJsonWrittenDifferentlyIsADifferentRequest() throws Exception {
        String key = newKey();
        owner.client().withHeader(KEY, key).postRaw(notesUri(), "{\"text\":\"milk\",\"hold\":false,\"fail\":false,\"crash\":false}")
                .andExpect(status().isCreated());

        owner.client().withHeader(KEY, key).postRaw(notesUri(), "{\"text\": \"milk\", \"hold\":false,\"fail\":false,\"crash\":false}")
                .andExpect(status().isUnprocessableContent());

        assertThat(noteCount()).isEqualTo(1);
    }

    /** The path holds the organization: the same key for another object is another request, not a replay. */
    @Test
    void anotherPathOrQueryWithTheSameKeyIsRefused() throws Exception {
        UUID second = createOrganization(owner, "Second cafe", "CAFE");
        String key = newKey();
        post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated());

        post(owner.client(), key, notesUri("real", second), note("milk")).andExpect(status().isUnprocessableContent());
        post(owner.client(), key, notesUri() + "?draft=true", note("milk")).andExpect(status().isUnprocessableContent());

        assertThat(notes.count(second)).isZero();
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    void anotherOperationWithTheSameKeyIsAnotherKey() throws Exception {
        String key = newKey();
        String labels = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/labels";

        String note = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));
        String label = body(post(owner.client(), key, labels, note("milk")).andExpect(status().isCreated()));

        assertThat(label).isNotEqualTo(note);
        assertThat(noteCount()).isEqualTo(2);
        assertThat(keyRows(owner.id())).isEqualTo(2);
    }

    @Test
    void anotherUserWithTheSameKeyGetsOnlyItsOwnResult() throws Exception {
        TestUser other = registerAndLogin("idempotency-other");
        UUID otherOrganization = createOrganization(other, "Other cafe", "CAFE");
        String key = newKey();
        String mine = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));

        String theirs = body(post(other.client(), key, notesUri("real", otherOrganization), note("milk"))
                .andExpect(status().isCreated()));
        // the other user aims at my organization with my key and my body
        String refused = body(post(other.client(), key, notesUri(), note("milk")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND")));

        assertThat(theirs).isNotEqualTo(mine);
        assertThat(refused).doesNotContain(JsonPath.<String>read(mine, "$.id"));
        assertThat(noteCount()).isEqualTo(1);
        assertThat(notes.count(otherOrganization)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- access is checked before a replay

    @Test
    void aMemberWhoWasRemovedDoesNotGetTheSavedResponse() throws Exception {
        TestUser member = registerAndLogin("idempotency-member");
        owner.client().post("/api/organizations/" + organization + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        String key = newKey();
        String first = body(post(member.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));
        // positive control: while a member, the replay works
        assertThat(body(post(member.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()))).isEqualTo(first);

        UUID membership = membershipIdOf(owner, organization, member.id());
        owner.client().delete("/api/organizations/" + organization + "/members/" + membership).andExpect(status().isNoContent());

        String refused = body(post(member.client(), key, notesUri(), note("milk")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND")));
        assertThat(refused).doesNotContain(JsonPath.<String>read(first, "$.id"), "milk");
        assertThat(noteCount()).isEqualTo(1);
    }

    /** No endpoint changes a role yet (B1-01), so the role is changed in the table, as that endpoint will do. */
    @Test
    void aMemberWhoLostThePermissionGetsForbiddenInsteadOfTheSavedResponse() throws Exception {
        TestUser coOwner = registerAndLogin("idempotency-co-owner");
        owner.client().post("/api/organizations/" + organization + "/members", Map.of("email", coOwner.email(), "role", "OWNER"))
                .andExpect(status().isCreated());
        String settings = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/settings";
        String key = newKey();
        String first = body(post(coOwner.client(), key, settings, note("open")).andExpect(status().isOk()));
        assertThat(body(post(coOwner.client(), key, settings, note("open")).andExpect(status().isOk()))).isEqualTo(first);

        jdbc.update("update organization_membership set role = 'MEMBER' where organization_id = ? and user_id = ?",
                organization, coOwner.id());

        String refused = body(post(coOwner.client(), key, settings, note("open")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED")));
        assertThat(refused).doesNotContain(JsonPath.<String>read(first, "$.id"));
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    void aMemberWithoutThePermissionIsForbiddenAndNoKeyIsSaved() throws Exception {
        TestUser member = registerAndLogin("idempotency-plain-member");
        owner.client().post("/api/organizations/" + organization + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        String settings = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/settings";

        post(member.client(), newKey(), settings, note("open")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        // positive control: the owner may
        post(owner.client(), newKey(), settings, note("open")).andExpect(status().isOk());

        assertThat(keyRows(member.id())).isZero();
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    void anOutsiderGetsNotFoundAndNoKeyIsSaved() throws Exception {
        TestUser outsider = registerAndLogin("idempotency-outsider");

        post(outsider.client(), newKey(), notesUri(), note("milk")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        assertThat(keyRows(outsider.id())).isZero();
        assertThat(noteCount()).isZero();
    }

    // ---------------------------------------------------------------- the header and the security chain

    @Test
    void withoutTheHeaderNothingRuns() throws Exception {
        owner.client().withoutHeader(KEY).post(notesUri(), note("milk")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.detail").value("Нет заголовка Idempotency-Key"));
        owner.client().withoutHeader(KEY).withHeader("Accept-Language", "kk").post(notesUri(), note("milk"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(jsonPath("$.detail").value("Idempotency-Key тақырыбы жоқ"));

        assertThat(noteCount()).isZero();
        assertThat(keyRows(owner.id())).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "abc", "1-1-1-1-1", "{3f1c2a9e-7b4d-4e8f-9a1b-2c3d4e5f6a7b}",
            "3f1c2a9e7b4d4e8f9a1b2c3d4e5f6a7b", "3f1c2a9e-7b4d-4e8f-9a1b-2c3d4e5f6a7b ", "3f1c2a9e-7b4d-4e8f-9a1b-2c3d4e5f6a7bb",
            "зf1c2a9e-7b4d-4e8f-9a1b-2c3d4e5f6a7b"})
    void aMalformedKeyIsRefusedWithoutEchoingIt(String key) throws Exception {
        String response = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST")));

        if (!key.isBlank()) {
            // the generated requestId is random hex and may contain a short key such as "abc" by chance
            assertThat(response.replaceAll("\"requestId\":\"[^\"]*\"", "")).doesNotContain(key.strip());
        }
        assertThat(noteCount()).isZero();
        assertThat(keyRows(owner.id())).isZero();
    }

    @Test
    void theHeaderSentTwiceIsRefused() throws Exception {
        owner.client().get("/api/auth/csrf");
        String token = owner.client().cookie(ApiClient.CSRF_COOKIE);
        mockMvc.perform(MockMvcRequestBuilders.post(notesUri())
                        .cookie(new jakarta.servlet.http.Cookie("SESSION", owner.client().sessionCookie()),
                                new jakarta.servlet.http.Cookie(ApiClient.CSRF_COOKIE, token))
                        .header(ApiClient.CSRF_HEADER, token)
                        .header(KEY, newKey(), newKey())
                        .contentType("application/json").content(json.writeValueAsString(note("milk"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        assertThat(noteCount()).isZero();
    }

    @Test
    void anAnonymousRequestIsUnauthenticated() throws Exception {
        newClient().withHeader(KEY, newKey()).post(notesUri(), note("milk")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        assertThat(noteCount()).isZero();
    }

    @Test
    void aRequestWithoutCsrfIsRefusedEvenWithASavedKey() throws Exception {
        String key = newKey();
        post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated());

        owner.client().withHeader(KEY, key).postWithoutCsrf(notesUri(), note("milk")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        owner.client().withHeader(KEY, newKey()).postWithoutCsrf(notesUri(), note("cream")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        assertThat(noteCount()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- a failure saves nothing

    @Test
    void aBusinessFailureRollsBackTheKeyAndTheSameRequestCanRunAgain() throws Exception {
        String key = newKey();
        gate.failNextArrival();

        post(owner.client(), key, notesUri(), held("milk")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        assertThat(keyRows(owner.id())).isZero();
        assertThat(noteCount()).isZero();

        String retry = body(post(owner.client(), key, notesUri(), held("milk")).andExpect(status().isCreated()));
        assertThat(JsonPath.<String>read(retry, "$.text")).isEqualTo("milk");
        assertThat(noteCount()).isEqualTo(1);
        assertThat(keyRows(owner.id())).isEqualTo(1);
    }

    @Test
    void aFailureAfterTheEffectRollsBackBoth() throws Exception {
        String key = newKey();
        post(owner.client(), key, notesUri(), Map.of("text", "milk", "hold", false, "fail", true, "crash", false))
                .andExpect(status().isConflict());

        assertThat(noteCount()).isZero();
        assertThat(keyRows(owner.id())).isZero();
    }

    @Test
    void anUnexpectedErrorIsASafe500AndSavesNothing() throws Exception {
        String response = body(post(owner.client(), newKey(), notesUri(),
                Map.of("text", "milk", "hold", false, "fail", false, "crash", true))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR")));

        assertThat(response).doesNotContain("secret-internal-detail", "IllegalStateException", "kz.optibuy", "idempotency_key");
        assertThat(noteCount()).isZero();
        assertThat(keyRows(owner.id())).isZero();
    }

    /** The response is already saved when the commit fails: the saved response must go with the rest. */
    @Test
    void aFailureAtCommitLeavesNoSavedSuccess() throws Exception {
        String key = newKey();
        int status = post(owner.client(), key, notesUri(), note(IdempotencyProbe.FAIL_AT_COMMIT)).andReturn().getResponse().getStatus();

        assertThat(status).isGreaterThanOrEqualTo(400);
        assertThat(noteCount()).isZero();
        assertThat(keyRows(owner.id())).isZero();
    }

    @Test
    void anOperationThatSetsACookieIsRefusedAndSavesNothing() throws Exception {
        String uri = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/cookies";
        ResultActions result = post(owner.client(), newKey(), uri, note("milk")).andExpect(status().isInternalServerError());

        assertThat(result.andReturn().getResponse().getHeaders("Set-Cookie")).noneMatch(cookie -> cookie.startsWith("stolen="));
        assertThat(noteCount()).isZero();
        assertThat(keyRows(owner.id())).isZero();
    }

    /** The operations of B2-08 and B1-18 will write through JPA, flushed at the commit after the response was saved. */
    @Test
    void aWriteThroughJpaFlushedAtTheCommitHappensOnceAndIsReplayed() throws Exception {
        String uri = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/jpa-organizations";
        String key = newKey();
        String first = body(post(owner.client(), key, uri, note(key)).andExpect(status().isCreated()));
        String retry = body(post(owner.client(), key, uri, note(key)).andExpect(status().isCreated()));

        assertThat(retry).isEqualTo(first);
        UUID id = UUID.fromString(JsonPath.read(first, "$.id"));
        assertThat(jdbc.queryForObject("select name from organization where id = ?", String.class, id)).isEqualTo("JPA " + key);
        assertThat(jdbc.queryForObject("select count(*) from organization where name = ?", Integer.class, "JPA " + key)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- misuse

    /** A body the fingerprint cannot see must not be ignored: the same key with another body would be replayed. */
    @Test
    void aBodyThatWasNotReadAsRequestBodyIsRefusedLoudly() throws Exception {
        String uri = IdempotencyProbe.BASE + "/real/organizations/" + organization + "/pings";
        owner.client().withHeader(KEY, newKey()).postRaw(uri, "{\"text\":\"milk\"}")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));

        assertThat(noteCount()).isZero();
        assertThat(keyRows(owner.id())).isZero();
    }

    @Test
    void itRefusesToJoinAnOuterTransaction() {
        IdempotentRequest request = new IdempotentRequest(owner.id(), "test.inside", IdempotencyKey.parse(newKey()), new byte[32]);

        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status ->
                idempotency.execute(request, () -> { }, () -> org.springframework.http.ResponseEntity.noContent().build())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside");
        assertThat(keyRows(owner.id())).isZero();
    }
}
