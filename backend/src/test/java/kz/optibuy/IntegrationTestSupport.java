package kz.optibuy;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/** Base class of the integration tests: creates users that are really registered and logged in. */
@IntegrationTest
public abstract class IntegrationTestSupport {

    public static final String PASSWORD = "correct horse battery staple";

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JsonMapper json;

    @Autowired
    protected JdbcTemplate jdbc;

    protected ApiClient newClient() {
        return new ApiClient(mockMvc, json);
    }

    protected static String uniqueEmail(String label) {
        return label + "-" + UUID.randomUUID() + "@example.com";
    }

    /** Registers a new user and logs it in through the HTTP API, with its own cookie jar. */
    protected TestUser registerAndLogin(String label) throws Exception {
        ApiClient client = newClient();
        String email = uniqueEmail(label);
        ResultActions registered = client.post("/api/auth/register",
                Map.of("email", email, "password", PASSWORD, "displayName", "User " + label));
        registered.andExpect(status().isCreated());
        UUID id = UUID.fromString(JsonPath.read(registered.andReturn().getResponse().getContentAsString(), "$.id"));
        client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).andExpect(status().isOk());
        return new TestUser(client, id, email);
    }

    /** Creates an organization as the user and returns its id. */
    protected UUID createOrganization(TestUser owner, String name, String type) throws Exception {
        ResultActions created = owner.client().post("/api/organizations", Map.of("name", name, "type", type));
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id"));
    }

    /** Inserts a delivery zone (the dictionary has no API yet). The Russian name must be unique in the database. */
    protected UUID insertDeliveryZone(String nameRu, String nameKk, boolean archived) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into delivery_zone (id, city, name_ru, name_kk, archived, created_at, updated_at, version) "
                + "values (?, 'ALMATY', ?, ?, ?, now(), now(), 0)", id, nameRu, nameKk, archived);
        return id;
    }

    // ---- M-02 reference ----

    /** A category row (the dictionary has no write API); {@code attributeDefsJson} is the stored JSON array. */
    protected UUID insertCategory(UUID parentId, String slug, String nameRu, String nameKk, int sortOrder,
            String attributeDefsJson, boolean archived) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into category (id, parent_id, slug, name_ru, name_kk, sort_order, attribute_defs, archived, "
                + "created_at, updated_at, version) values (?, ?, ?, ?, ?, ?, ?::jsonb, ?, now(), now(), 0)",
                id, parentId, slug, nameRu, nameKk, sortOrder, attributeDefsJson, archived);
        return id;
    }

    /** A delivery zone with descriptions and an order. */
    protected UUID insertDeliveryZone(String nameRu, String nameKk, String descriptionRu, String descriptionKk,
            int sortOrder, boolean archived) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into delivery_zone (id, city, name_ru, name_kk, description_ru, description_kk, sort_order, "
                + "archived, created_at, updated_at, version) values (?, 'ALMATY', ?, ?, ?, ?, ?, ?, now(), now(), 0)",
                id, nameRu, nameKk, descriptionRu, descriptionKk, sortOrder, archived);
        return id;
    }

    /** A branch with only the required fields; returns its id. */
    protected UUID createBranch(TestUser owner, UUID organizationId, String name) throws Exception {
        ResultActions created = owner.client().post("/api/organizations/" + organizationId + "/branches",
                Map.of("name", name, "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10")));
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id"));
    }

    /** Returns the membership id of the user in the organization, read through the members API. */
    protected UUID membershipIdOf(TestUser viewer, UUID organizationId, UUID userId) throws Exception {
        ResultActions members = viewer.client().get("/api/organizations/" + organizationId + "/members?size=100");
        members.andExpect(status().isOk());
        List<String> ids = JsonPath.read(members.andReturn().getResponse().getContentAsString(),
                "$.items[?(@.userId=='" + userId + "')].membershipId");
        return UUID.fromString(ids.get(0));
    }

    protected static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    /**
     * The body with its {@code requestId} (B0-10) replaced by {@code REQUEST_ID}, after checking that it is the id of
     * the response header. For tests that compare two answers: every request has its own id, the rest must be equal.
     */
    protected static String bodyWithoutRequestId(ResultActions result) throws Exception {
        String body = body(result);
        String id = result.andReturn().getResponse().getHeader("X-Request-Id");
        org.assertj.core.api.Assertions.assertThat(id).isNotBlank();
        String field = "\"requestId\":\"" + id + "\"";
        org.assertj.core.api.Assertions.assertThat(body).contains(field);
        return body.replace(field, "\"requestId\":\"REQUEST_ID\"");
    }

    public record TestUser(ApiClient client, UUID id, String email) {
    }
}
