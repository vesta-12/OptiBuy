package kz.optibuy.sourcing;

import static kz.optibuy.sourcing.FakeSupplierSource.email;
import static kz.optibuy.sourcing.FakeSupplierSource.entry;
import static kz.optibuy.sourcing.FakeSupplierSource.phone;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.sourcing.service.source.RawCandidate;
import tools.jackson.databind.JsonNode;

/** Common ground of the tests of D-36: a cafe, a request made through the API, suppliers that nobody else has. */
public abstract class SourcingTestSupport extends IntegrationTestSupport {

    @Autowired
    protected FakeSupplierSource fake;

    @AfterEach
    void resetFake() {
        fake.reset();
    }

    /** A café of its own with an owner who is logged in. */
    protected record Cafe(TestUser owner, UUID org) {

        public String url() {
            return "/api/organizations/" + org + "/sourcing-requests";
        }
    }

    protected Cafe cafe(String label) throws Exception {
        TestUser owner = registerAndLogin(label);
        return new Cafe(owner, createOrganization(owner, "Cafe " + label + " " + UUID.randomUUID(), "CAFE"));
    }

    protected static String uniqueToken() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** One supplier with a mobile phone no other test has, and an e-mail; named after the token and found by any phrase that holds it. */
    protected static List<RawCandidate> uniqueSupplier(String token, String phone) {
        return List.of(entry("Сливки Опт " + token, List.of("Молочная продукция"), phone(phone),
                email("sales-" + token + "@example.kz")));
    }

    protected void fakeFinds(String token, List<RawCandidate> found) {
        fake.respondWith(phrase -> phrase.contains(token) ? found : List.of());
    }

    protected static String uniqueMobile() {
        return "+7701" + "%07d".formatted(ThreadLocalRandom.current().nextInt(10_000_000));
    }

    protected ResultActions create(Cafe cafe, Map<String, Object> body) throws Exception {
        return cafe.owner().client().post(cafe.url(), body);
    }

    /** Makes a request and returns its JSON. */
    protected JsonNode created(Cafe cafe, String query) throws Exception {
        ResultActions result = create(cafe, Map.of("query", query));
        org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated().match(result.andReturn());
        return json.readTree(body(result));
    }

    protected ResultActions mark(Cafe cafe, String requestId, String candidateId, String channel) throws Exception {
        return cafe.owner().client().post(cafe.url() + "/" + requestId + "/candidates/" + candidateId + "/contacts", Map.of("channel", channel));
    }

    protected Long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }
}
