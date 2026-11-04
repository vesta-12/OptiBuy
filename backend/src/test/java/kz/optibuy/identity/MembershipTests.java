package kz.optibuy.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;

import kz.optibuy.IntegrationTestSupport;

class MembershipTests extends IntegrationTestSupport {

    @Test
    void creatorBecomesOwnerAndIsTheOnlyMember() throws Exception {
        TestUser owner = registerAndLogin("owner");

        UUID orgId = createOrganization(owner, "  Roastery  ", "SUPPLIER");

        owner.client().get("/api/organizations/" + orgId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Roastery"))
                .andExpect(jsonPath("$.type").value("SUPPLIER"))
                .andExpect(jsonPath("$.myRole").value("OWNER"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());
        owner.client().get("/api/organizations/" + orgId + "/members")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].userId").value(owner.id().toString()))
                .andExpect(jsonPath("$.items[0].email").value(owner.email()))
                .andExpect(jsonPath("$.items[0].displayName").value("User owner"))
                .andExpect(jsonPath("$.items[0].role").value("OWNER"))
                .andExpect(jsonPath("$.items[0].membershipId").isNotEmpty())
                .andExpect(jsonPath("$.items[0].joinedAt").isNotEmpty())
                .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist());
    }

    @Test
    void organizationCreationReturnsLocation() throws Exception {
        TestUser owner = registerAndLogin("loc");

        owner.client().post("/api/organizations", Map.of("name", "Place", "type", "CAFE"))
                .andExpect(status().isCreated())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Location", org.hamcrest.Matchers.startsWith("/api/organizations/")));
    }

    @Test
    void ownerAddsAndRemovesAMember() throws Exception {
        TestUser owner = registerAndLogin("o");
        TestUser other = registerAndLogin("m");
        UUID orgId = createOrganization(owner, "Team", "CAFE");

        owner.client().post("/api/organizations/" + orgId + "/members",
                        Map.of("email", "  " + other.email().toUpperCase() + " ", "role", "MEMBER"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(other.email()))
                .andExpect(jsonPath("$.role").value("MEMBER"));
        owner.client().get("/api/organizations/" + orgId + "/members")
                .andExpect(jsonPath("$.totalElements").value(2));

        UUID membershipId = membershipIdOf(owner, orgId, other.id());
        owner.client().delete("/api/organizations/" + orgId + "/members/" + membershipId)
                .andExpect(status().isNoContent());

        owner.client().get("/api/organizations/" + orgId + "/members")
                .andExpect(jsonPath("$.totalElements").value(1));
        owner.client().delete("/api/organizations/" + orgId + "/members/" + membershipId)
                .andExpect(status().isNotFound());
    }

    @Test
    void sameUserCannotBeAddedTwice() throws Exception {
        TestUser owner = registerAndLogin("dup-o");
        TestUser other = registerAndLogin("dup-m");
        UUID orgId = createOrganization(owner, "Dup", "CAFE");
        owner.client().post("/api/organizations/" + orgId + "/members",
                Map.of("email", other.email(), "role", "MEMBER")).andExpect(status().isCreated());

        owner.client().post("/api/organizations/" + orgId + "/members",
                        Map.of("email", other.email(), "role", "OWNER"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_MEMBER"));
        owner.client().post("/api/organizations/" + orgId + "/members",
                        Map.of("email", owner.email(), "role", "MEMBER"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_MEMBER"));
    }

    @Test
    void unknownUserCannotBeAdded() throws Exception {
        TestUser owner = registerAndLogin("unk");
        UUID orgId = createOrganization(owner, "Unknown", "CAFE");

        owner.client().post("/api/organizations/" + orgId + "/members",
                        Map.of("email", uniqueEmail("nobody"), "role", "MEMBER"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void lastOwnerCannotBeRemoved() throws Exception {
        TestUser owner = registerAndLogin("last");
        UUID orgId = createOrganization(owner, "Last", "CAFE");
        UUID ownMembership = membershipIdOf(owner, orgId, owner.id());

        owner.client().delete("/api/organizations/" + orgId + "/members/" + ownMembership)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_OWNER"));

        owner.client().get("/api/organizations/" + orgId + "/members")
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void ownerCanLeaveWhenAnotherOwnerExistsButThenIsTheLastOne() throws Exception {
        TestUser first = registerAndLogin("first");
        TestUser second = registerAndLogin("second");
        UUID orgId = createOrganization(first, "Two owners", "CAFE");
        first.client().post("/api/organizations/" + orgId + "/members",
                Map.of("email", second.email(), "role", "OWNER")).andExpect(status().isCreated());
        UUID firstMembership = membershipIdOf(first, orgId, first.id());
        UUID secondMembership = membershipIdOf(first, orgId, second.id());

        first.client().delete("/api/organizations/" + orgId + "/members/" + firstMembership)
                .andExpect(status().isNoContent());

        second.client().delete("/api/organizations/" + orgId + "/members/" + secondMembership)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_OWNER"));
        first.client().get("/api/organizations/" + orgId).andExpect(status().isNotFound());
        second.client().get("/api/organizations/" + orgId).andExpect(status().isOk());
    }

    @Test
    void removingMemberWhoIsNotTheLastOwnerDoesNotNeedAnotherOwner() throws Exception {
        TestUser owner = registerAndLogin("keep");
        TestUser member = registerAndLogin("keepm");
        UUID orgId = createOrganization(owner, "Keep", "CAFE");
        owner.client().post("/api/organizations/" + orgId + "/members",
                Map.of("email", member.email(), "role", "MEMBER")).andExpect(status().isCreated());

        owner.client().delete("/api/organizations/" + orgId + "/members/" + membershipIdOf(owner, orgId, member.id()))
                .andExpect(status().isNoContent());
    }

    @Test
    void twoOwnersRemovingEachOtherAtTheSameTimeCannotLeaveTheOrganizationWithoutOwner() throws Exception {
        TestUser first = registerAndLogin("race1");
        TestUser second = registerAndLogin("race2");
        UUID orgId = createOrganization(first, "Race", "CAFE");
        first.client().post("/api/organizations/" + orgId + "/members",
                Map.of("email", second.email(), "role", "OWNER")).andExpect(status().isCreated());
        UUID firstMembership = membershipIdOf(first, orgId, first.id());
        UUID secondMembership = membershipIdOf(first, orgId, second.id());

        List<Integer> statuses = runConcurrently(
                () -> first.client().delete("/api/organizations/" + orgId + "/members/" + secondMembership)
                        .andReturn().getResponse().getStatus(),
                () -> second.client().delete("/api/organizations/" + orgId + "/members/" + firstMembership)
                        .andReturn().getResponse().getStatus());

        // Exactly one wins. The loser gets 409 if it passed the access check before the winner committed,
        // and 404 if it arrived after that: by then it is no longer a member.
        assertThat(statuses).containsOnlyOnce(204).hasSize(2);
        assertThat(statuses).anyMatch(status -> status == 409 || status == 404);
        // whoever won is still an owner
        UUID survivor = statuses.getFirst() == 204 ? first.id() : second.id();
        TestUser survivorUser = survivor.equals(first.id()) ? first : second;
        survivorUser.client().get("/api/organizations/" + orgId + "/members")
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].role").value("OWNER"));
    }

    @Test
    void anOwnerWhoWasRemovedCanNoLongerRemoveAnyone() throws Exception {
        TestUser first = registerAndLogin("gone1");
        TestUser second = registerAndLogin("gone2");
        UUID orgId = createOrganization(first, "Gone", "CAFE");
        first.client().post("/api/organizations/" + orgId + "/members",
                Map.of("email", second.email(), "role", "OWNER")).andExpect(status().isCreated());
        UUID firstMembership = membershipIdOf(first, orgId, first.id());
        UUID secondMembership = membershipIdOf(first, orgId, second.id());

        first.client().delete("/api/organizations/" + orgId + "/members/" + secondMembership)
                .andExpect(status().isNoContent());

        second.client().delete("/api/organizations/" + orgId + "/members/" + firstMembership)
                .andExpect(status().isNotFound());
    }

    @Test
    void parallelRegistrationsOfTheSameEmailProduceExactlyOneAccount() throws Exception {
        String email = uniqueEmail("race-reg");
        List<Callable<Integer>> attempts = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            attempts.add(() -> newClient().post("/api/auth/register",
                            Map.of("email", email, "password", PASSWORD, "displayName", "Race"))
                    .andReturn().getResponse().getStatus());
        }

        List<Integer> statuses = runConcurrently(attempts.toArray(Callable[]::new));

        assertThat(statuses.stream().filter(code -> code == 201)).hasSize(1);
        assertThat(statuses.stream().filter(code -> code == 409)).hasSize(5);
    }

    @Test
    void memberListCanBeSortedAndPaged() throws Exception {
        TestUser owner = registerAndLogin("page-o");
        UUID orgId = createOrganization(owner, "Paged", "CAFE");
        List<TestUser> others = List.of(registerAndLogin("page-1"), registerAndLogin("page-2"), registerAndLogin("page-3"));
        for (TestUser other : others) {
            owner.client().post("/api/organizations/" + orgId + "/members",
                    Map.of("email", other.email(), "role", "MEMBER")).andExpect(status().isCreated());
        }

        owner.client().get("/api/organizations/" + orgId + "/members?size=3&page=0&sort=email,asc")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(3))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2));
        owner.client().get("/api/organizations/" + orgId + "/members?size=3&page=1&sort=email,asc")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(1));
        owner.client().get("/api/organizations/" + orgId + "/members?sort=role,asc&sort=joinedAt,desc")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].role").value("MEMBER"));
        owner.client().get("/api/organizations/" + orgId + "/members?sort=user.passwordHash")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));
    }

    @SafeVarargs
    private static List<Integer> runConcurrently(Callable<Integer>... tasks) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks.length);
        try {
            CountDownLatch ready = new CountDownLatch(tasks.length);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return task.call();
                }));
            }
            ready.await();
            start.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }
}
