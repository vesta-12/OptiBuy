package kz.optibuy.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import kz.optibuy.IntegrationTestSupport;

/**
 * D-40: events and ratings of the product under a pseudonym. What the tables hold is looked at directly: the point of the design is
 * that they cannot be tied to a person without the secret of the server.
 */
@ExtendWith(OutputCaptureExtension.class)
class ProductAnalyticsApiTests extends IntegrationTestSupport {

    private static final String SECRET = "test-only-analytics-subject-secret-0123456789abcdef";
    private static final String BATCH = "/api/analytics/batch";
    private static final String RATING = "/api/analytics/rating";

    private static Map<String, Object> event() {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("name", "PAGE_VIEW");
        event.put("at", "2026-11-22T10:15:45Z");
        event.put("page", "/catalog/[product-id]");
        event.put("role", "CAFE");
        event.put("durationMs", 4200);
        return event;
    }

    private static Map<String, Object> with(String field, Object value) {
        Map<String, Object> event = event();
        if (value == null) {
            event.remove(field);
        } else {
            event.put(field, value);
        }
        return event;
    }

    private static Map<String, Object> batch(Object... events) {
        return Map.of("events", List.of(events));
    }

    private static byte[] keyOf(UUID userId) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(userId.toString().getBytes(StandardCharsets.UTF_8));
    }

    private UUID subjectOf(UUID userId) throws Exception {
        List<UUID> found = jdbc.queryForList("select subject_id from analytics_subject_key where key = ?", UUID.class, (Object) keyOf(userId));
        return found.isEmpty() ? null : found.getFirst();
    }

    private int events(UUID subject) {
        return jdbc.queryForObject("select count(*) from analytics_event where subject_id = ?", Integer.class, subject);
    }

    // ------------------------------------------------------------------------------------------------ the pseudonym

    @Test
    void theSameUserKeepsOnePseudonymAndTwoUsersHaveTwo() throws Exception {
        TestUser anna = registerAndLogin("an-anna");
        TestUser boris = registerAndLogin("an-boris");
        assertThat(subjectOf(anna.id())).isNull();

        anna.client().post(BATCH, batch(event())).andExpect(status().isAccepted());
        UUID first = subjectOf(anna.id());
        anna.client().post(BATCH, batch(event(), event())).andExpect(status().isAccepted());
        // on another device: a new session, the same user
        ApiClientHolder other = new ApiClientHolder(anna);
        other.login().post(BATCH, batch(event())).andExpect(status().isAccepted());
        boris.client().post(BATCH, batch(event())).andExpect(status().isAccepted());

        assertThat(first).isNotNull().isEqualTo(subjectOf(anna.id()));
        assertThat(subjectOf(boris.id())).isNotNull().isNotEqualTo(first);
        assertThat(events(first)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from analytics_subject_key where subject_id = ?", Integer.class, first)).isEqualTo(1);
    }

    @Test
    void theTablesHoldNoUserNoOrganizationNoAddressAndNoDevice() throws Exception {
        TestUser anna = registerAndLogin("an-private");
        UUID organization = createOrganization(anna, "Кафе Анны", "CAFE");
        anna.client().post(BATCH, batch(event())).andExpect(status().isAccepted());
        anna.client().post(RATING, Map.of("rating", "BAD", "comment", "Долго", "context", "CHECKOUT")).andExpect(status().isNoContent());

        Map<String, List<String>> columns = Map.of(
                "analytics_subject", List.of("id", "created_at"),
                "analytics_subject_key", List.of("key", "subject_id"),
                "analytics_event", List.of("id", "subject_id", "name", "at", "page", "role", "step", "key", "duration_ms", "value"),
                "app_rating", List.of("id", "subject_id", "rating", "comment", "context", "created_at"));
        columns.forEach((table, expected) -> assertThat(jdbc.queryForList(
                "select column_name from information_schema.columns where table_name = ?", String.class, table))
                .as(table).containsExactlyInAnyOrderElementsOf(expected));

        UUID subject = subjectOf(anna.id());
        for (String table : columns.keySet()) {
            List<String> rows = jdbc.queryForList("select t::text from " + table + " t", String.class);
            for (String row : rows) {
                assertThat(row).as(table).doesNotContain(anna.id().toString()).doesNotContain(organization.toString())
                        .doesNotContain(anna.email());
            }
        }
        assertThat(subject).isNotNull();
        // the key is the HMAC of the user id; it is not the id
        assertThat(jdbc.queryForObject("select encode(key, 'hex') from analytics_subject_key where subject_id = ?", String.class, subject))
                .hasSize(64).doesNotContain(anna.id().toString().replace("-", ""));
    }

    @Test
    void theTimeOfAnEventAndOfARatingIsKeptToTheMinute() throws Exception {
        TestUser anna = registerAndLogin("an-minute");
        anna.client().post(BATCH, batch(event())).andExpect(status().isAccepted());
        anna.client().post(RATING, Map.of("rating", "OK", "context", "CHECKOUT")).andExpect(status().isNoContent());
        UUID subject = subjectOf(anna.id());

        Timestamp at = jdbc.queryForObject("select at from analytics_event where subject_id = ?", Timestamp.class, subject);
        assertThat(at.toInstant()).isEqualTo(Instant.parse("2026-11-22T10:15:00Z"));
        Timestamp created = jdbc.queryForObject("select created_at from app_rating where subject_id = ?", Timestamp.class, subject);
        assertThat(created.toInstant()).isEqualTo(created.toInstant().truncatedTo(java.time.temporal.ChronoUnit.MINUTES));
        Timestamp made = jdbc.queryForObject("select created_at from analytics_subject where id = ?", Timestamp.class, subject);
        assertThat(made.toInstant()).isEqualTo(made.toInstant().truncatedTo(java.time.temporal.ChronoUnit.DAYS));
    }

    @Test
    void everyRoleMayWrite() throws Exception {
        TestUser supplier = registerAndLogin("an-any-role");
        createOrganization(supplier, "Поставщик", "SUPPLIER");

        supplier.client().post(BATCH, batch(with("role", "SUPPLIER"))).andExpect(status().isAccepted());
        newClient().post(BATCH, batch(event())).andExpect(status().isUnauthorized());
        newClient().post(RATING, Map.of("rating", "OK", "context", "CHECKOUT")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------------------------------------ the schema, event by event

    @Test
    void aWrongEventDropsItselfAndTheRestIsKept() throws Exception {
        TestUser anna = registerAndLogin("an-schema");
        List<Object> events = new ArrayList<>();
        events.add(event());                                                          // 1 good
        events.add(with("name", "LOGIN"));                                            // unknown name
        events.add(with("page", "/catalog/Anna@mail.kz"));                            // alphabet of the page
        events.add(with("page", "/" + "a".repeat(100)));                              // 101 characters
        events.add(with("page", "/catalog/42"));                                      // a real id, not a template
        events.add(with("page", "/purchases/" + UUID.randomUUID() + "/requests"));    // a real UUID in the path
        events.add(with("role", "ADMIN"));                                            // unknown role
        events.add(with("durationMs", 3_600_001));                                    // out of range
        events.add(with("durationMs", -1));
        events.add(with("durationMs", 1.5));
        events.add(with("value", 1_000_001));
        events.add(with("at", "yesterday"));                                          // not an instant
        events.add(with("at", null));                                                 // missing
        events.add(with("comment", "free text"));                                     // a field that is not in the schema
        events.add(with("userId", anna.id().toString()));                             // the very thing that must never get in
        events.add(with("name", "FUNNEL_STEP"));                                      // a funnel step without the step
        events.add(with("step", "LOGIN"));                                            // unknown step
        events.add(with("name", "ACTION"));                                           // an action without the key
        events.add(with("key", "lower_case"));                                        // alphabet of the key
        events.add(with("key", "A".repeat(41)));
        events.add("a string");                                                       // not an object
        Map<String, Object> good = with("name", "FUNNEL_STEP");
        good.put("step", "ADD_TO_CART");
        good.put("value", 3);
        events.add(good);                                                             // 2 good
        Map<String, Object> action = with("name", "ACTION");
        action.put("key", "PLAN_RECALCULATE");
        events.add(action);                                                           // 3 good
        Map<String, Object> timing = with("name", "TIMING");
        timing.put("key", "API_409");
        timing.put("durationMs", 3_600_000);
        timing.put("value", 1_000_000);
        events.add(timing);                                                           // 4 good, at the edges

        anna.client().post(BATCH, Map.of("events", events)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(4)).andExpect(jsonPath("$.rejected").value(events.size() - 4));

        UUID subject = subjectOf(anna.id());
        assertThat(events(subject)).isEqualTo(4);
        assertThat(jdbc.queryForList("select name from analytics_event where subject_id = ? order by id", String.class, subject))
                .containsExactly("PAGE_VIEW", "FUNNEL_STEP", "ACTION", "TIMING");
    }

    @Test
    void aWholeBatchIsRefusedOnlyWhenItIsNotAnArrayIsEmptyOrTooLong() throws Exception {
        TestUser anna = registerAndLogin("an-whole");
        String path = BATCH;

        anna.client().postRaw(path, "{\"events\":\"x\"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        anna.client().postRaw(path, "{\"events\":{}}").andExpect(status().isBadRequest());
        anna.client().postRaw(path, "{\"events\":[]}").andExpect(status().isBadRequest());
        anna.client().postRaw(path, "{}").andExpect(status().isBadRequest());
        anna.client().postRaw(path, "[]").andExpect(status().isBadRequest());
        List<Object> many = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            many.add(event());
        }
        anna.client().post(path, Map.of("events", many)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(subjectOf(anna.id())).isNull();

        many.removeLast();
        anna.client().post(path, Map.of("events", many)).andExpect(status().isAccepted()).andExpect(jsonPath("$.accepted").value(500));
        // a batch of nothing but wrong events is accepted as such
        anna.client().post(path, batch(with("name", "X"))).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(0)).andExpect(jsonPath("$.rejected").value(1));
    }

    // ------------------------------------------------------------------------------------------------ the rating

    @Test
    void aRatingIsStoredWithItsTrimmedCommentUnderThePseudonym() throws Exception {
        TestUser anna = registerAndLogin("an-rating");

        anna.client().post(RATING, Map.of("rating", "BAD", "comment", "  Долго искал кнопку \n", "context", "CHECKOUT")).andExpect(status().isNoContent());
        anna.client().post(RATING, Map.of("rating", "GOOD", "context", "CHECKOUT")).andExpect(status().isNoContent());
        anna.client().post(RATING, Map.of("rating", "OK", "comment", "   ", "context", "CHECKOUT")).andExpect(status().isNoContent());

        UUID subject = subjectOf(anna.id());
        assertThat(jdbc.queryForList("select rating || ':' || coalesce(comment, '-') from app_rating where subject_id = ? order by rating", String.class, subject))
                .containsExactlyInAnyOrder("BAD:Долго искал кнопку", "GOOD:-", "OK:-");
    }

    @Test
    void aWrongRatingIsRefused() throws Exception {
        TestUser anna = registerAndLogin("an-rating-bad");

        anna.client().post(RATING, Map.of("rating", "BAD", "comment", "я".repeat(1001), "context", "CHECKOUT")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.errors[0].field").value("comment"));
        anna.client().post(RATING, Map.of("rating", "BAD", "comment", "я".repeat(1000), "context", "CHECKOUT")).andExpect(status().isNoContent());
        anna.client().post(RATING, Map.of("rating", "AWFUL", "context", "CHECKOUT")).andExpect(status().isBadRequest());
        anna.client().post(RATING, Map.of("rating", "BAD", "context", "HOME")).andExpect(status().isBadRequest());
        anna.client().post(RATING, Map.of("context", "CHECKOUT")).andExpect(status().isBadRequest());
        anna.client().post(RATING, Map.of("rating", "BAD")).andExpect(status().isBadRequest());
        // a field that is not in the schema is not stored anywhere: there is no column for it
        anna.client().post(RATING, Map.of("rating", "BAD", "context", "CHECKOUT", "userId", "x")).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select count(*) from app_rating where subject_id = ?", Integer.class, subjectOf(anna.id()))).isEqualTo(2);
    }

    // ------------------------------------------------------------------------------------------------ the limits

    @Test
    void thirtyBatchesAnHourAreAllowedAndTheNextIsRefusedForThePseudonymOnly() throws Exception {
        TestUser anna = registerAndLogin("an-limit-batch");
        TestUser boris = registerAndLogin("an-limit-other");
        for (int i = 0; i < 30; i++) {
            anna.client().post(BATCH, batch(event())).andExpect(status().isAccepted());
        }

        anna.client().post(BATCH, batch(event())).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        boris.client().post(BATCH, batch(event())).andExpect(status().isAccepted());
        // ratings have a limit of their own
        anna.client().post(RATING, Map.of("rating", "GOOD", "context", "CHECKOUT")).andExpect(status().isNoContent());
        assertThat(events(subjectOf(anna.id()))).isEqualTo(30);
    }

    @Test
    void twentyRatingsAnHourAreAllowedAndTheNextIsRefused() throws Exception {
        TestUser anna = registerAndLogin("an-limit-rating");
        for (int i = 0; i < 20; i++) {
            anna.client().post(RATING, Map.of("rating", "GOOD", "context", "CHECKOUT")).andExpect(status().isNoContent());
        }

        anna.client().post(RATING, Map.of("rating", "GOOD", "context", "CHECKOUT")).andExpect(status().isTooManyRequests());
        anna.client().post(BATCH, batch(event())).andExpect(status().isAccepted());
        assertThat(jdbc.queryForObject("select count(*) from app_rating where subject_id = ?", Integer.class, subjectOf(anna.id()))).isEqualTo(20);
    }

    @Test
    void theLimitIsKeptByAHashOfThePseudonymNotByTheUser() throws Exception {
        TestUser anna = registerAndLogin("an-limit-store");
        anna.client().post(BATCH, batch(event())).andExpect(status().isAccepted());

        // rate_limit_counter holds an HMAC of the subject: neither the user id nor the pseudonym itself is in it
        List<String> rows = jdbc.queryForList("select c::text from rate_limit_counter c where policy = 'analytics-batch-subject'", String.class);
        assertThat(rows).isNotEmpty();
        UUID subject = subjectOf(anna.id());
        rows.forEach(row -> assertThat(row).doesNotContain(anna.id().toString()).doesNotContain(subject.toString()));
    }

    // ------------------------------------------------------------------------------------------------ the log

    @Test
    void theRequestLogOfTheseRoutesNamesNoUserAndTheLogOfOtherRoutesStillDoes(CapturedOutput output) throws Exception {
        TestUser anna = registerAndLogin("an-log");

        String batchId = anna.client().post(BATCH, batch(event())).andExpect(status().isAccepted()).andReturn().getResponse().getHeader("X-Request-Id");
        String ratingId = anna.client().post(RATING, Map.of("rating", "OK", "context", "CHECKOUT")).andExpect(status().isNoContent())
                .andReturn().getResponse().getHeader("X-Request-Id");
        // a refused one is a line too
        String refusedId = anna.client().postRaw(BATCH, "{\"events\":[]}").andExpect(status().isBadRequest()).andReturn().getResponse().getHeader("X-Request-Id");
        String otherId = anna.client().get("/api/auth/me").andExpect(status().isOk()).andReturn().getResponse().getHeader("X-Request-Id");

        for (String id : List.of(batchId, ratingId, refusedId)) {
            String line = requestLine(output, id);
            assertThat(line).contains("/api/analytics/").doesNotContain(anna.id().toString())
                    .doesNotContain("\"user\"");
        }
        assertThat(requestLine(output, otherId)).contains(anna.id().toString());
        // and nothing else logged during these requests has the user: the id is in no line that carries one of the request ids
        for (String line : output.getAll().split("\n")) {
            if (line.contains(batchId) || line.contains(ratingId) || line.contains(refusedId)) {
                assertThat(line).doesNotContain(anna.id().toString());
            }
        }
    }

    private static String requestLine(CapturedOutput output, String requestId) {
        return output.getAll().lines().filter(line -> line.contains("kz.optibuy.request") && line.contains(requestId)).findFirst()
                .orElseThrow(() -> new AssertionError("no request log line for " + requestId));
    }

    /** The same user on another device: a session of its own. */
    private final class ApiClientHolder {

        private final TestUser user;

        ApiClientHolder(TestUser user) {
            this.user = user;
        }

        kz.optibuy.ApiClient login() throws Exception {
            kz.optibuy.ApiClient client = newClient();
            client.post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD)).andExpect(status().isOk());
            return client;
        }
    }
}
