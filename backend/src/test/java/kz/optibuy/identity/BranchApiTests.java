package kz.optibuy.identity;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;

/** Branches of a cafe (M-01, G-12): the flows, the rules and the isolation between organizations. */
class BranchApiTests extends IntegrationTestSupport {

    private TestUser owner;
    private UUID org;
    private String base;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("branch-owner");
        org = createOrganization(owner, "Cafe", "CAFE");
        base = "/api/organizations/" + org + "/branches";
    }

    private static Map<String, Object> body(String name) {
        return Map.of("name", name, "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"));
    }

    private String idOf(ResultActions result) throws Exception {
        return JsonPath.read(body(result), "$.id");
    }

    private String create(TestUser user, String name) throws Exception {
        return idOf(user.client().post(base, body(name)).andExpect(status().isCreated()));
    }

    @Test
    void createListPatchArchiveRestoreHappyPath() throws Exception {
        UUID zone = insertDeliveryZone("Центр " + UUID.randomUUID(), "Орталық", false);
        ResultActions created = owner.client().post(base, Map.of("name", "Кафе на Абая",
                "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10", "unit", "офис 2",
                        "location", Map.of("lat", 43.2389, "lng", 76.9455)),
                "deliveryZoneId", zone, "contactName", "Айгерим", "contactPhone", "+77010000001"));
        created.andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.isDefault").value(true))
                .andExpect(jsonPath("$.archived").value(false))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.address.location.lat").value(43.2389))
                .andExpect(jsonPath("$.deliveryZoneId").value(zone.toString()));
        String id = idOf(created);

        owner.client().get(base + "?archived=false").andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        owner.client().patch(base + "/" + id, Map.of("contactName", "Алия", "version", 0))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contactName").value("Алия"))
                .andExpect(jsonPath("$.contactPhone").value("+77010000001"))
                .andExpect(jsonPath("$.deliveryZoneId").value(zone.toString()))
                .andExpect(jsonPath("$.version").value(1));

        // an explicit null clears, a missing field does not touch
        owner.client().patch(base + "/" + id, "{\"contactPhone\":null,\"deliveryZoneId\":null,\"version\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contactPhone").doesNotExist())
                .andExpect(jsonPath("$.deliveryZoneId").doesNotExist())
                .andExpect(jsonPath("$.deliveryZoneName").doesNotExist())
                .andExpect(jsonPath("$.contactName").value("Алия"));

        owner.client().post(base + "/" + id + "/archive", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(true))
                .andExpect(jsonPath("$.isDefault").value(false));
        owner.client().get(base).andExpect(jsonPath("$", hasSize(0)));
        owner.client().get(base + "?archived=true").andExpect(jsonPath("$", hasSize(1)));

        owner.client().post(base + "/" + id + "/restore", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(false))
                .andExpect(jsonPath("$.isDefault").value(true));
    }

    @Test
    void firstBranchIsDefaultAndDefaultMoves() throws Exception {
        String first = create(owner, "Первый");
        String second = create(owner, "Второй");
        owner.client().get(base).andExpect(jsonPath("$[0].id").value(first))
                .andExpect(jsonPath("$[0].isDefault").value(true))
                .andExpect(jsonPath("$[1].isDefault").value(false));

        owner.client().patch(base + "/" + second, Map.of("isDefault", true, "version", 0))
                .andExpect(status().isOk()).andExpect(jsonPath("$.isDefault").value(true));
        owner.client().get(base).andExpect(jsonPath("$[0].id").value(second))
                .andExpect(jsonPath("$[1].id").value(first))
                .andExpect(jsonPath("$[1].isDefault").value(false));

        // create with isDefault moves the flag too
        owner.client().post(base, Map.of("name", "Третий", "isDefault", true,
                "address", Map.of("city", "ALMATY", "street", "s", "building", "1")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.isDefault").value(true));
        owner.client().get(base + "?archived=false").andExpect(jsonPath("$[?(@.isDefault==true)]", hasSize(1)));
    }

    @Test
    void clearingTheDefaultFlagIsRefused() throws Exception {
        String first = create(owner, "Первый");
        owner.client().patch(base + "/" + first, Map.of("isDefault", false, "version", 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("isDefault"));
    }

    @Test
    void archivingTheDefaultWithOthersIsRefusedButTheLastOneIsAllowed() throws Exception {
        String first = create(owner, "Первый");
        String second = create(owner, "Второй");
        owner.client().post(base + "/" + first + "/archive", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_IS_DEFAULT"));

        owner.client().post(base + "/" + second + "/archive", null).andExpect(status().isOk());
        owner.client().post(base + "/" + first + "/archive", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.isDefault").value(false));

        // no default now: the restored one gets the flag, a new one does not need it then
        owner.client().post(base + "/" + second + "/restore", null)
                .andExpect(jsonPath("$.isDefault").value(true));
        owner.client().post(base + "/" + first + "/restore", null)
                .andExpect(jsonPath("$.isDefault").value(false));
    }

    @Test
    void archivedBranchCannotBePatched() throws Exception {
        create(owner, "Первый");
        String second = create(owner, "Второй");
        owner.client().post(base + "/" + second + "/archive", null).andExpect(status().isOk());
        owner.client().patch(base + "/" + second, Map.of("name", "Новое", "version", 1))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
    }

    @Test
    void staleVersionIsAConflict() throws Exception {
        String id = create(owner, "Первый");
        owner.client().patch(base + "/" + id, Map.of("name", "Один", "version", 0)).andExpect(status().isOk());
        owner.client().patch(base + "/" + id, Map.of("name", "Два", "version", 0))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        owner.client().patch(base + "/" + id, Map.of("name", "Два")).andExpect(status().isBadRequest());
    }

    @Test
    void unknownOrArchivedZoneIsAFieldError() throws Exception {
        UUID archived = insertDeliveryZone("Архив " + UUID.randomUUID(), null, true);
        for (UUID zone : new UUID[] {UUID.randomUUID(), archived}) {
            owner.client().post(base, Map.of("name", "A", "deliveryZoneId", zone,
                    "address", Map.of("city", "ALMATY", "street", "s", "building", "1")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("deliveryZoneId"));
        }
        String id = create(owner, "Первый");
        owner.client().patch(base + "/" + id, Map.of("deliveryZoneId", archived, "version", 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("deliveryZoneId"));
    }

    @Test
    void validationLimitsAndLocation() throws Exception {
        owner.client().post(base, Map.of("name", "x".repeat(201),
                "address", Map.of("city", "ALMATY", "street", "s", "building", "1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("name"));
        owner.client().post(base, Map.of("name", "A", "address", Map.of("city", "ALMATY", "street", "s", "building", "1",
                "location", Map.of("lat", 91, "lng", 10))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("address.location"));
        owner.client().post(base, Map.of("name", "A", "address", Map.of("city", "ALMATY", "street", "s", "building", "1",
                "location", Map.of("lat", 40))))
                .andExpect(status().isBadRequest());
        owner.client().post(base, Map.of("name", "A", "address", Map.of("city", "ASTANA", "street", "s", "building", "1")))
                .andExpect(status().isBadRequest());
        owner.client().patch(base + "/" + create(owner, "B"), Map.of("contactName", "y".repeat(201), "version", 0))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("contactName"));
    }

    @Test
    void zoneNameFollowsTheLanguage() throws Exception {
        UUID zone = insertDeliveryZone("Центр " + UUID.randomUUID(), "Орталық", false);
        UUID noKazakh = insertDeliveryZone("Север " + UUID.randomUUID(), null, false);
        String id = idOf(owner.client().post(base, Map.of("name", "A", "deliveryZoneId", zone,
                "address", Map.of("city", "ALMATY", "street", "s", "building", "1"))));

        owner.client().withHeader("Accept-Language", "kk").get(base).andExpect(jsonPath("$[0].deliveryZoneName").value("Орталық"));
        owner.client().withHeader("Accept-Language", "ru").get(base)
                .andExpect(jsonPath("$[0].deliveryZoneName").value(startsWith("Центр")));
        owner.client().patch(base + "/" + id, Map.of("deliveryZoneId", noKazakh, "version", 0));
        owner.client().withHeader("Accept-Language", "kk").get(base)
                .andExpect(jsonPath("$[0].deliveryZoneName").value(startsWith("Север")));
    }

    // ------------------------------------------------------------------------------------ isolation

    @Test
    void anotherCafeCannotReachMyBranches() throws Exception {
        String mine = create(owner, "Мой");
        TestUser other = registerAndLogin("branch-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        String otherBase = "/api/organizations/" + otherOrg + "/branches";

        other.client().get(base).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        other.client().post(base, body("x")).andExpect(status().isNotFound());
        other.client().patch(base + "/" + mine, Map.of("name", "Hacked", "version", 0)).andExpect(status().isNotFound());
        other.client().post(base + "/" + mine + "/archive", null).andExpect(status().isNotFound());
        // my branch id through my own organization
        other.client().patch(otherBase + "/" + mine, Map.of("name", "Hacked", "version", 0)).andExpect(status().isNotFound());
        other.client().post(otherBase + "/" + mine + "/archive", null).andExpect(status().isNotFound());
        other.client().post(otherBase + "/" + mine + "/restore", null).andExpect(status().isNotFound());
        other.client().get(otherBase).andExpect(jsonPath("$", hasSize(0)));

        owner.client().get(base).andExpect(jsonPath("$[0].name").value("Мой")).andExpect(jsonPath("$[0].archived").value(false));
    }

    @Test
    void supplierHasNoBranches() throws Exception {
        TestUser supplier = registerAndLogin("branch-supplier");
        UUID supplierOrg = createOrganization(supplier, "Supplier", "SUPPLIER");
        supplier.client().get("/api/organizations/" + supplierOrg + "/branches")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        supplier.client().post("/api/organizations/" + supplierOrg + "/branches", body("x")).andExpect(status().isNotFound());
    }

    @Test
    void memberCanReadButNotChange() throws Exception {
        String id = create(owner, "Первый");
        TestUser member = registerAndLogin("branch-member");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        member.client().get(base).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        member.client().post(base, body("x")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        member.client().patch(base + "/" + id, Map.of("name", "x", "version", 0)).andExpect(status().isForbidden());
        member.client().post(base + "/" + id + "/archive", null).andExpect(status().isForbidden());
        member.client().post(base + "/" + id + "/restore", null).andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedIsRefused() throws Exception {
        newClient().get(base).andExpect(status().isUnauthorized());
        newClient().post(base, body("x")).andExpect(status().isUnauthorized());
    }
}
