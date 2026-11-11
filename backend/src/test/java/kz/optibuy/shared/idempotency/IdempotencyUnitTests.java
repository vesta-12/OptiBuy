package kz.optibuy.shared.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import kz.optibuy.shared.api.ApiException;
import tools.jackson.databind.json.JsonMapper;

/** The parts that need no database: the key, the fingerprint, the saved response and the settings. */
class IdempotencyUnitTests {

    private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String KEY = "3f1c2a9e-7b4d-4e8f-9a1b-2c3d4e5f6a7b";
    private static final byte[] BODY = RequestBodyDigest.sha256("{\"a\":1}".getBytes());

    // ---------------------------------------------------------------- the key

    @Test
    void aCanonicalUuidIsAKeyInEitherCase() {
        assertThat(IdempotencyKey.parse(KEY).value()).isEqualTo(UUID.fromString(KEY));
        assertThat(IdempotencyKey.parse(KEY.toUpperCase())).isEqualTo(IdempotencyKey.parse(KEY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "abc", "1-1-1-1-1", "3f1c2a9e7b4d4e8f9a1b2c3d4e5f6a7b", " " + KEY, KEY + "\n", KEY + "0",
            "{" + KEY + "}", "urn:uuid:" + KEY})
    void anythingElseIsABadRequest(String header) {
        assertThatThrownBy(() -> IdempotencyKey.parse(header)).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.getCode()).isEqualTo("BAD_REQUEST");
            assertThat(e.getMessageKey()).isEqualTo(header.isEmpty()
                    ? "BAD_REQUEST.idempotencyKeyMissing" : "BAD_REQUEST.idempotencyKeyMalformed");
        });
    }

    @Test
    void aMissingKeyHasItsOwnText() {
        assertThatThrownBy(() -> IdempotencyKey.parse(null)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getMessageKey()).isEqualTo("BAD_REQUEST.idempotencyKeyMissing"));
        assertThatThrownBy(() -> IdempotencyKey.parse("x")).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getMessageKey()).isEqualTo("BAD_REQUEST.idempotencyKeyMalformed"));
    }

    @Test
    void theKeyIsNotPrinted() {
        assertThat(IdempotencyKey.parse(KEY).toString()).doesNotContain(KEY);
        assertThat(new IdempotentRequest(USER, "test.op", IdempotencyKey.parse(KEY), new byte[32]).toString()).doesNotContain(KEY);
    }

    // ---------------------------------------------------------------- the fingerprint

    @Test
    void theSameRequestHasTheSameFingerprint() {
        assertThat(IdempotentRequest.fingerprint("POST", "/api/x", "a=1", BODY))
                .isEqualTo(IdempotentRequest.fingerprint("POST", "/api/x", "a=1", BODY))
                .hasSize(32);
    }

    /** Every part counts, and an absent part differs from an empty one; shifting text between parts changes it too. */
    @Test
    void anyDifferenceGivesAnotherFingerprint() {
        List<byte[]> fingerprints = List.of(
                IdempotentRequest.fingerprint("POST", "/api/x", "a=1", BODY),
                IdempotentRequest.fingerprint("PUT", "/api/x", "a=1", BODY),
                IdempotentRequest.fingerprint("POST", "/api/y", "a=1", BODY),
                IdempotentRequest.fingerprint("POST", "/api/x", "a=2", BODY),
                IdempotentRequest.fingerprint("POST", "/api/x", "", BODY),
                IdempotentRequest.fingerprint("POST", "/api/x", null, BODY),
                IdempotentRequest.fingerprint("POST", "/api/x", "a=1", null),
                IdempotentRequest.fingerprint("POST", "/api/x", "a=1", RequestBodyDigest.sha256(new byte[0])),
                IdempotentRequest.fingerprint("POST", "/api/x", "a=1", RequestBodyDigest.sha256("{\"a\":2}".getBytes())),
                IdempotentRequest.fingerprint("POST", "/api/xa=1", null, BODY),
                IdempotentRequest.fingerprint("POST/api/x", "", "a=1", BODY));
        Set<String> distinct = new HashSet<>();
        fingerprints.forEach(f -> distinct.add(java.util.HexFormat.of().formatHex(f)));
        assertThat(distinct).hasSameSizeAs(fingerprints);
    }

    @Test
    void theRequestIsReadFromTheServletRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/organizations/o/notes");
        request.setQueryString("draft=true");
        request.addHeader(IdempotencyKey.HEADER, KEY);
        request.setAttribute(RequestBodyDigest.ATTRIBUTE, BODY);

        IdempotentRequest read = IdempotentRequest.from(request, USER, "test.note-create");

        assertThat(read.userId()).isEqualTo(USER);
        assertThat(read.key()).isEqualTo(IdempotencyKey.parse(KEY));
        assertThat(read.fingerprint()).isEqualTo(IdempotentRequest.fingerprint("POST", "/api/organizations/o/notes", "draft=true", BODY));
    }

    /** A form or a multipart body is not seen by RequestBodyDigest: refused instead of left out of the fingerprint. */
    @Test
    void aBodyWithoutADigestIsAProgrammingError() {
        MockHttpServletRequest form = new MockHttpServletRequest("POST", "/api/x");
        form.addHeader(IdempotencyKey.HEADER, KEY);
        form.setContentType("application/x-www-form-urlencoded");
        form.setContent("text=milk".getBytes());
        assertThatThrownBy(() -> IdempotentRequest.from(form, USER, "test.op")).isInstanceOf(IllegalStateException.class);

        MockHttpServletRequest chunked = new MockHttpServletRequest("POST", "/api/x");
        chunked.addHeader(IdempotencyKey.HEADER, KEY);
        chunked.addHeader("Transfer-Encoding", "chunked");
        assertThatThrownBy(() -> IdempotentRequest.from(chunked, USER, "test.op")).isInstanceOf(IllegalStateException.class);

        MockHttpServletRequest empty = new MockHttpServletRequest("POST", "/api/x");
        empty.addHeader(IdempotencyKey.HEADER, KEY);
        empty.setContent(new byte[0]);
        assertThat(IdempotentRequest.from(empty, USER, "test.op").fingerprint())
                .isEqualTo(IdempotentRequest.fingerprint("POST", "/api/x", null, null));
    }

    @Test
    void aRepeatedOrMissingHeaderIsABadRequest() {
        MockHttpServletRequest twice = new MockHttpServletRequest("POST", "/api/x");
        twice.addHeader(IdempotencyKey.HEADER, KEY);
        twice.addHeader(IdempotencyKey.HEADER, KEY);
        assertThatThrownBy(() -> IdempotentRequest.from(twice, USER, "test.op")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> IdempotentRequest.from(new MockHttpServletRequest("POST", "/api/x"), USER, "test.op"))
                .isInstanceOf(ApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "checkout", "Procurement.checkout", "procurement.", ".checkout", "procurement checkout", "procurement.Checkout"})
    void anOperationNameIsADottedLowerCaseName(String operation) {
        assertThatThrownBy(() -> new IdempotentRequest(USER, operation, IdempotencyKey.parse(KEY), new byte[32]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new IdempotentRequest(USER, "procurement.checkout", IdempotencyKey.parse(KEY), new byte[32]).operation())
                .isEqualTo("procurement.checkout");
        assertThatThrownBy(() -> new IdempotentRequest(USER, "a." + "b".repeat(99), IdempotencyKey.parse(KEY), new byte[32]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theFingerprintIsCopiedInAndOut() {
        byte[] fingerprint = new byte[32];
        IdempotentRequest request = new IdempotentRequest(USER, "test.op", IdempotencyKey.parse(KEY), fingerprint);
        fingerprint[0] = 1;
        request.fingerprint()[1] = 1;
        assertThat(request.fingerprint()).isEqualTo(new byte[32]);
        assertThatThrownBy(() -> new IdempotentRequest(USER, "test.op", IdempotencyKey.parse(KEY), new byte[31]))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- the saved response

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void aSuccessIsSavedWithItsStatusLocationAndExactJson() {
        SavedResponse saved = SavedResponse.of(ResponseEntity.created(URI.create("/api/x/1")).body(Map.of("id", 1)), json);

        assertThat(saved).isEqualTo(new SavedResponse(201, "/api/x/1", "{\"id\":1}"));
        ResponseEntity<byte[]> response = saved.toResponse();
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getHeaders().getLocation()).isEqualTo(URI.create("/api/x/1"));
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(new String(response.getBody())).isEqualTo("{\"id\":1}");
    }

    @Test
    void anEmptySuccessIsReplayedWithoutBodyOrContentType() {
        ResponseEntity<byte[]> response = SavedResponse.of(ResponseEntity.noContent().build(), json).toResponse();

        assertThat(response.getStatusCode().value()).isEqualTo(204);
        assertThat(response.getBody()).isNull();
        assertThat(response.getHeaders().getContentType()).isNull();
    }

    @Test
    void onlyASuccessWithoutOtherHeadersCanBeSaved() {
        assertThatThrownBy(() -> SavedResponse.of(ResponseEntity.status(409).body(Map.of()), json)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SavedResponse.of(ResponseEntity.status(302).build(), json)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SavedResponse.of(null, json)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SavedResponse.of(ResponseEntity.ok().header("Set-Cookie", "a=b").body(Map.of()), json))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SavedResponse.of(ResponseEntity.ok().header("X-XSRF-TOKEN", "t").body(Map.of()), json))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SavedResponse.of(ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(Map.of()), json))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SavedResponse.of(ResponseEntity.ok("raw text"), json)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> SavedResponse.of(ResponseEntity.ok(new byte[] {1}), json)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SavedResponse(500, null, null)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- the settings

    private static IdempotencyProperties.Cleanup cleanup() {
        return new IdempotencyProperties.Cleanup(true, Duration.ofMinutes(15), 1000);
    }

    @Test
    void theSettingsAcceptTheirRange() {
        new IdempotencyProperties(Duration.ofMinutes(1), Duration.ofMillis(1), cleanup());
        new IdempotencyProperties(Duration.ofDays(30), Duration.ofSeconds(30), cleanup());
    }

    @Test
    void settingsOutOfRangeStopTheStart() {
        assertThatThrownBy(() -> new IdempotencyProperties(Duration.ofSeconds(59), Duration.ofSeconds(3), cleanup()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties(Duration.ofDays(31), Duration.ofSeconds(3), cleanup()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties(Duration.ofHours(24), Duration.ZERO, cleanup()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties(Duration.ofHours(24), Duration.ofSeconds(31), cleanup()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties(Duration.ofHours(24), Duration.ofSeconds(-1), cleanup()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties.Cleanup(true, Duration.ofMillis(999), 1000))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties.Cleanup(true, Duration.ofMinutes(1), 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties.Cleanup(true, Duration.ofMinutes(1), 10_001))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdempotencyProperties(null, Duration.ofSeconds(3), cleanup()))
                .isInstanceOf(NullPointerException.class);
    }

    @EnableConfigurationProperties(IdempotencyProperties.class)
    static class Binding {
    }

    @Test
    void theDefaultsOfTheApplicationBindAndABadValueFailsTheContext() {
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Binding.class);
        runner.withPropertyValues("optibuy.idempotency.retention=PT24H", "optibuy.idempotency.wait-timeout=PT3S",
                        "optibuy.idempotency.cleanup.enabled=true", "optibuy.idempotency.cleanup.interval=PT15M",
                        "optibuy.idempotency.cleanup.batch-size=1000")
                .run(context -> assertThat(context.getBean(IdempotencyProperties.class).waitTimeout()).isEqualTo(Duration.ofSeconds(3)));
        runner.withPropertyValues("optibuy.idempotency.retention=PT24H", "optibuy.idempotency.wait-timeout=PT0S",
                        "optibuy.idempotency.cleanup.interval=PT15M", "optibuy.idempotency.cleanup.batch-size=1000")
                .run(context -> assertThat(context).hasFailed());
    }
}
