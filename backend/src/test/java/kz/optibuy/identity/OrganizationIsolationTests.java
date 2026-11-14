package kz.optibuy.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.IntegrationTestSupport;

/**
 * The most important tests of the module: a user must never see or change data of an organization
 * he is not a member of, whatever ids he puts into the URL. All calls go through the real filter
 * chain with a real session cookie and a real CSRF token.
 */
class OrganizationIsolationTests extends IntegrationTestSupport {

    private TestUser userA;
    private TestUser userB;
    private UUID orgA;
    private UUID orgB;
    private UUID membershipOfA;

    @BeforeEach
    void setUp() throws Exception {
        userA = registerAndLogin("a");
        userB = registerAndLogin("b");
        orgA = createOrganization(userA, "Cafe A", "CAFE");
        orgB = createOrganization(userB, "Supplier B", "SUPPLIER");
        membershipOfA = membershipIdOf(userA, orgA, userA.id());
    }

    @Test
    void foreignOrganizationCannotBeRead() throws Exception {
        userB.client().get("/api/organizations/" + orgA)
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void foreignOrganizationCannotBeChanged() throws Exception {
        userB.client().patch("/api/organizations/" + orgA, Map.of("name", "Hacked", "version", 0))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        userA.client().get("/api/organizations/" + orgA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Cafe A"));
    }

    @Test
    void membersOfAForeignOrganizationCannotBeListedOrAdded() throws Exception {
        userB.client().get("/api/organizations/" + orgA + "/members")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        userB.client().post("/api/organizations/" + orgA + "/members",
                        Map.of("email", userB.email(), "role", "OWNER"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        // B did not become a member of A
        userA.client().get("/api/organizations/" + orgA + "/members")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        userB.client().get("/api/organizations/" + orgA).andExpect(status().isNotFound());
    }

    @Test
    void membershipOfAnotherOrganizationCannotBeDeletedThroughMyOrganizationPath() throws Exception {
        // IDOR: B owns orgB and is allowed to manage its members, but the membership id belongs to orgA
        userB.client().delete("/api/organizations/" + orgB + "/members/" + membershipOfA)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        // and directly through the foreign organization
        userB.client().delete("/api/organizations/" + orgA + "/members/" + membershipOfA)
                .andExpect(status().isNotFound());

        // nothing was deleted
        userA.client().get("/api/organizations/" + orgA + "/members")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].membershipId").value(membershipOfA.toString()));
    }

    @Test
    void organizationListContainsOnlyMyOrganizations() throws Exception {
        userB.client().get("/api/organizations")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(orgB.toString()))
                .andExpect(jsonPath("$.items[0].myRole").value("OWNER"))
                .andExpect(jsonPath("$.items[?(@.id=='" + orgA + "')]").isEmpty());
        userA.client().get("/api/organizations")
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(orgA.toString()));
    }

    @Test
    void foreignAndMissingOrganizationsAreIndistinguishable() throws Exception {
        UUID doesNotExist = UUID.randomUUID();

        ResultActions foreign = userB.client().get("/api/organizations/" + orgA);
        ResultActions missing = userB.client().get("/api/organizations/" + doesNotExist);

        foreign.andExpect(status().isNotFound());
        missing.andExpect(status().isNotFound());
        assertThat(bodyWithoutRequestId(foreign).replace(orgA.toString(), "ID"))
                .isEqualTo(bodyWithoutRequestId(missing).replace(doesNotExist.toString(), "ID"));
    }

    @Test
    void organizationIdInTheBodyOrQueryIsNotProofOfAccess() throws Exception {
        userB.client().get("/api/organizations?organizationId=" + orgA + "&id=" + orgA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='" + orgA + "')]").isEmpty());

        userB.client().post("/api/organizations", Map.of("name", "Mine", "type", "CAFE", "id", orgA.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(not(orgA.toString())));
    }

    @Test
    void memberCanReadButNotManage() throws Exception {
        userA.client().post("/api/organizations/" + orgA + "/members",
                        Map.of("email", userB.email(), "role", "MEMBER"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("MEMBER"))
                .andExpect(jsonPath("$.userId").value(userB.id().toString()));

        // B may read the organization and its members
        userB.client().get("/api/organizations/" + orgA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orgA.toString()))
                .andExpect(jsonPath("$.myRole").value("MEMBER"));
        userB.client().get("/api/organizations/" + orgA + "/members")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        userB.client().get("/api/organizations")
                .andExpect(jsonPath("$.totalElements").value(2));

        // ... but not change it (403: B is a member, so the organization is not hidden from him)
        userB.client().patch("/api/organizations/" + orgA, Map.of("name", "Hacked", "version", 0))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        userB.client().post("/api/organizations/" + orgA + "/members",
                        Map.of("email", userA.email(), "role", "MEMBER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        userB.client().delete("/api/organizations/" + orgA + "/members/" + membershipOfA)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        userA.client().get("/api/organizations/" + orgA)
                .andExpect(jsonPath("$.name").value("Cafe A"));
        userA.client().get("/api/organizations/" + orgA + "/members")
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void removedMemberLosesAccessImmediately() throws Exception {
        userA.client().post("/api/organizations/" + orgA + "/members",
                Map.of("email", userB.email(), "role", "MEMBER")).andExpect(status().isCreated());
        UUID membershipOfB = membershipIdOf(userA, orgA, userB.id());
        userB.client().get("/api/organizations/" + orgA).andExpect(status().isOk());

        userA.client().delete("/api/organizations/" + orgA + "/members/" + membershipOfB)
                .andExpect(status().isNoContent());

        // B keeps his (still valid) session, but the permission is checked on the server for every request
        userB.client().get("/api/organizations/" + orgA).andExpect(status().isNotFound());
        userB.client().get("/api/organizations/" + orgA + "/members").andExpect(status().isNotFound());
    }

    @Test
    void ownerCanRenameHisOrganization() throws Exception {
        userA.client().patch("/api/organizations/" + orgA, Map.of("name", "  Cafe A renamed  ", "version", 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Cafe A renamed"));

        userA.client().get("/api/organizations/" + orgA)
                .andExpect(jsonPath("$.name").value("Cafe A renamed"));
    }
}
