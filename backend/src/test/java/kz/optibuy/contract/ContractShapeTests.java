package kz.optibuy.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.contract.ContractDivergences.Divergence;
import kz.optibuy.contract.ContractFixtures.Fixture;
import tools.jackson.databind.JsonNode;

/**
 * Compares the shape of the real responses of every implemented endpoint with the contract fixtures
 * (docs/api/fixtures; FUNCTIONAL_SPEC section 5). Known divergences are in {@link ContractDivergences}.
 */
class ContractShapeTests extends IntegrationTestSupport {

    private static final int BODY_LIMIT = 1024 * 1024;

    @FunctionalInterface
    interface Request {
        ResultActions perform(ContractShapeTests t) throws Exception;
    }

    record Scenario(String fixture, Request request) {
        @Override
        public String toString() {
            return fixture;
        }
    }

    static Stream<Scenario> scenarios() {
        return Stream.of(
                new Scenario("identity/auth-csrf", t -> t.newClient().get("/api/auth/csrf")),
                new Scenario("identity/auth-me", t -> {
                    TestUser user = t.registerAndLogin("shape-me");
                    t.createOrganization(user, "Cafe", "CAFE"); // so the memberships[] elements are compared too
                    return user.client().get("/api/auth/me");
                }),
                new Scenario("identity/auth-login", t -> {
                    TestUser user = t.registerAndLogin("shape-login");
                    t.createOrganization(user, "Cafe", "CAFE"); // so the memberships[] elements are compared too
                    return t.newClient().post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD));
                }),
                new Scenario("identity/auth-login-invalid-credentials", t -> t.newClient().post("/api/auth/login",
                        Map.of("email", uniqueEmail("nobody"), "password", PASSWORD))),
                new Scenario("identity/organizations-list", t -> {
                    TestUser user = t.registerAndLogin("shape-orgs");
                    t.createOrganization(user, "Cafe One", "CAFE");
                    t.createOrganization(user, "Cafe Two", "CAFE");
                    return user.client().get("/api/organizations");
                }),
                new Scenario("identity/organization", t -> {
                    TestUser user = t.registerAndLogin("shape-org");
                    UUID org = t.createOrganization(user, "Cafe", "CAFE");
                    return user.client().get("/api/organizations/" + org);
                }),
                new Scenario("identity/organization-create", t -> t.registerAndLogin("shape-create").client()
                        .post("/api/organizations", Map.of("name", "Cafe", "type", "CAFE"))),
                new Scenario("identity/organization-update", t -> {
                    TestUser user = t.registerAndLogin("shape-update");
                    UUID org = t.createOrganization(user, "Cafe", "CAFE");
                    return user.client().patch("/api/organizations/" + org, Map.of("name", "Renamed", "version", 0));
                }),
                new Scenario("identity/organization-not-found", t -> t.registerAndLogin("shape-404").client()
                        .get("/api/organizations/" + UUID.randomUUID())),
                new Scenario("identity/organization-access-denied", t -> {
                    TestUser owner = t.registerAndLogin("shape-403-owner");
                    TestUser member = t.registerAndLogin("shape-403-member");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    owner.client().post("/api/organizations/" + org + "/members",
                            Map.of("email", member.email(), "role", "MEMBER"));
                    return member.client().patch("/api/organizations/" + org, Map.of("name", "Hacked", "version", 0));
                }),
                new Scenario("identity/members-list", t -> {
                    TestUser owner = t.registerAndLogin("shape-members-owner");
                    TestUser other = t.registerAndLogin("shape-members-other");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    owner.client().post("/api/organizations/" + org + "/members",
                            Map.of("email", other.email(), "role", "MEMBER"));
                    return owner.client().get("/api/organizations/" + org + "/members");
                }),
                new Scenario("identity/member-add", t -> {
                    TestUser owner = t.registerAndLogin("shape-add-owner");
                    TestUser other = t.registerAndLogin("shape-add-other");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().post("/api/organizations/" + org + "/members",
                            Map.of("email", other.email(), "role", "MEMBER"));
                }),
                new Scenario("common/unauthenticated", t -> t.newClient().get("/api/auth/me")),
                new Scenario("common/validation-failed", t -> t.registerAndLogin("shape-validation").client()
                        .post("/api/organizations", Map.of("name", "", "type", "CAFE"))),
                new Scenario("common/malformed-request", t -> {
                    TestUser user = t.registerAndLogin("shape-malformed");
                    UUID org = t.createOrganization(user, "Cafe", "CAFE");
                    return user.client().send(HttpMethod.PATCH, "/api/organizations/" + org, "{not json");
                }),
                new Scenario("common/not-found", t -> t.registerAndLogin("shape-common-404").client()
                        .get("/api/organizations/" + UUID.randomUUID())),
                new Scenario("common/payload-too-large", t -> {
                    char[] padding = new char[BODY_LIMIT];
                    Arrays.fill(padding, 'a');
                    return t.newClient().postRaw("/api/organizations", "{\"name\":\"" + new String(padding) + "\"}");
                }),
                new Scenario("common/unsupported-media-type", t -> t.newClient().postWithContentType("/api/auth/login",
                        MediaType.TEXT_PLAIN, "email=x")),
                new Scenario("common/invalid-sort", t -> t.registerAndLogin("shape-sort").client()
                        .get("/api/organizations?sort=doesNotExist")),
                // logout is handled by the Spring Security filter chain, not a controller
                new Scenario("common/csrf-invalid", t -> t.registerAndLogin("shape-csrf").client()
                        .postWithoutCsrf("/api/auth/logout", null)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    @DisplayName("the real response has the shape of the contract fixture")
    void realResponseMatchesTheFixtureShape(Scenario scenario) throws Exception {
        Fixture fixture = ContractFixtures.load(scenario.fixture());

        ResultActions result = scenario.request().perform(this);
        int status = result.andReturn().getResponse().getStatus();
        String text = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(status).as("HTTP status of %s (%s); body: %s", fixture.name(), fixture.endpoint(), text)
                .isEqualTo(fixture.status());
        JsonNode actual = json.readTree(text);
        if (fixture.problemCode() != null) {
            assertThat(actual.path("code").asString()).as("problem code of %s", fixture.name())
                    .isEqualTo(fixture.problemCode());
        }

        List<String> differences = JsonShape.differences(actual, fixture.body());
        Divergence known = ContractDivergences.KNOWN.get(fixture.name());
        if (known == null) {
            assertThat(differences).as("%s (%s) diverges from the contract; fix the code, or register the divergence "
                    + "with its closing task in ContractDivergences", fixture.name(), fixture.endpoint()).isEmpty();
        } else {
            System.out.println("[contract] known divergence " + fixture.name() + " (" + known.task() + ", "
                    + known.reason() + "): " + differences);
            assertThat(differences).as("%s now matches the contract: remove it from ContractDivergences",
                    fixture.name()).isNotEmpty();
        }
    }
}
