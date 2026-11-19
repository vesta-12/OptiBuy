package kz.optibuy.identity;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import kz.optibuy.IntegrationTestSupport;

/** Onboarding tour state (D-31): {@code Me.tour} and {@code PUT /api/auth/me/tour}. */
class TourStateTests extends IntegrationTestSupport {

    private static final String TOUR = "/api/auth/me/tour";

    private static Map<String, Object> body(boolean active, List<String> seen) {
        return Map.of("active", active, "seen", seen);
    }

    @Test
    void newUserStartsWithAnActiveTour() throws Exception {
        TestUser user = registerAndLogin("tour-new");

        user.client().get("/api/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tour.active").value(true))
                .andExpect(jsonPath("$.tour.seen.length()").value(0));
    }

    @Test
    void userWithoutARowHasNoTour() throws Exception {
        TestUser user = registerAndLogin("tour-legacy");
        jdbc.update("delete from user_tour where user_id = ?", user.id());

        user.client().get("/api/auth/me")
                .andExpect(jsonPath("$.tour.active").value(false))
                .andExpect(jsonPath("$.tour.seen.length()").value(0));
    }

    @Test
    void putReplacesTheStateAndMeShowsIt() throws Exception {
        TestUser user = registerAndLogin("tour-put");

        user.client().send(HttpMethod.PUT, TOUR, body(true, List.of("catalog", "cart")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.seen[0]").value("catalog"))
                .andExpect(jsonPath("$.seen[1]").value("cart"))
                .andExpect(jsonPath("$.seen.length()").value(2));
        user.client().get("/api/auth/me")
                .andExpect(jsonPath("$.tour.active").value(true))
                .andExpect(jsonPath("$.tour.seen[1]").value("cart"));

        user.client().send(HttpMethod.PUT, TOUR, body(false, List.of("catalog")))
                .andExpect(status().isOk());
        user.client().get("/api/auth/me")
                .andExpect(jsonPath("$.tour.active").value(false))
                .andExpect(jsonPath("$.tour.seen.length()").value(1));
    }

    @Test
    void putCreatesTheRowOfAUserWithoutOne() throws Exception {
        TestUser user = registerAndLogin("tour-upsert");
        jdbc.update("delete from user_tour where user_id = ?", user.id());

        user.client().send(HttpMethod.PUT, TOUR, body(true, List.of("orders")))
                .andExpect(status().isOk());
        user.client().get("/api/auth/me")
                .andExpect(jsonPath("$.tour.active").value(true))
                .andExpect(jsonPath("$.tour.seen[0]").value("orders"));
    }

    @Test
    void duplicatesAreCollapsedKeepingTheFirstOrder() throws Exception {
        TestUser user = registerAndLogin("tour-dedupe");

        user.client().send(HttpMethod.PUT, TOUR, body(true, List.of("b", "a", "b", "a", "c")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seen.length()").value(3))
                .andExpect(jsonPath("$.seen[0]").value("b"))
                .andExpect(jsonPath("$.seen[1]").value("a"))
                .andExpect(jsonPath("$.seen[2]").value("c"));
    }

    @Test
    void fiftyUniqueKeysAreAllowedEvenWhenRepeated() throws Exception {
        TestUser user = registerAndLogin("tour-fifty");
        List<String> keys = IntStream.range(0, 50).mapToObj(i -> "page-" + "abcdefghij".charAt(i % 10)
                + "abcde".charAt(i / 10)).toList();
        List<String> repeated = new java.util.ArrayList<>(keys);
        repeated.addAll(keys);

        user.client().send(HttpMethod.PUT, TOUR, body(true, repeated))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seen.length()").value(50));
    }

    @Test
    void moreThanFiftyUniqueKeysAreRejected() throws Exception {
        TestUser user = registerAndLogin("tour-many");
        List<String> keys = IntStream.range(0, 51).mapToObj(i -> "k" + "abcdefghij".charAt(i % 10)
                + "abcdef".charAt(i / 10)).toList();

        user.client().send(HttpMethod.PUT, TOUR, body(true, keys))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("seen"));
    }

    @Test
    void invalidKeysAreRejected() throws Exception {
        TestUser user = registerAndLogin("tour-keys");
        List<String> bad = List.of("Upper", "1digit", "-dash", "has space", "under_score", "x".repeat(41), "");

        for (String key : bad) {
            user.client().send(HttpMethod.PUT, TOUR, body(true, List.of("ok", key)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("seen"));
        }
        user.client().send(HttpMethod.PUT, TOUR, body(true, List.of("x".repeat(40), "a-b")))
                .andExpect(status().isOk());
    }

    @Test
    void missingFieldsAreRejected() throws Exception {
        TestUser user = registerAndLogin("tour-missing");

        user.client().send(HttpMethod.PUT, TOUR, Map.of("seen", List.of()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("active"));
        user.client().send(HttpMethod.PUT, TOUR, Map.of("active", true))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("seen"));
    }

    @Test
    void anonymousCallIsUnauthorized() throws Exception {
        newClient().send(HttpMethod.PUT, TOUR, body(true, List.of()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void putWithoutCsrfIsForbidden() throws Exception {
        TestUser user = registerAndLogin("tour-csrf");

        user.client().sendWithoutCsrf(HttpMethod.PUT, TOUR, body(false, List.of()))
                .andExpect(status().isForbidden());
        user.client().get("/api/auth/me").andExpect(jsonPath("$.tour.active").value(true));
    }

    @Test
    void oneUserCannotChangeTheStateOfAnother() throws Exception {
        TestUser a = registerAndLogin("tour-a");
        TestUser b = registerAndLogin("tour-b");
        b.client().send(HttpMethod.PUT, TOUR, body(true, List.of("b-page"))).andExpect(status().isOk());

        a.client().send(HttpMethod.PUT, TOUR, body(false, List.of("a-page"))).andExpect(status().isOk());

        b.client().get("/api/auth/me")
                .andExpect(jsonPath("$.tour.active").value(true))
                .andExpect(jsonPath("$.tour.seen.length()").value(1))
                .andExpect(jsonPath("$.tour.seen[0]").value("b-page"));
        a.client().get("/api/auth/me")
                .andExpect(jsonPath("$.tour.active").value(false))
                .andExpect(jsonPath("$.tour.seen[0]").value("a-page"));
    }
}
