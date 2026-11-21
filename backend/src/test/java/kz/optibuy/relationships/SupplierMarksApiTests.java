package kz.optibuy.relationships;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import kz.optibuy.IntegrationTestSupport;

/**
 * "My suppliers" and the black list of a cafe (D-35; F-REL-01): one mark per supplier, only for a published supplier of the
 * catalog, and the marks of one cafe are invisible to and unchangeable by another.
 */
class SupplierMarksApiTests extends IntegrationTestSupport {

    @Autowired
    private SupplierMarksLookup lookup;

    private TestUser owner;
    private UUID org;
    private UUID first;
    private UUID second;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("marks-owner");
        org = createOrganization(owner, "Cafe", "CAFE");
        first = supplier(true);
        second = supplier(true);
    }

    private UUID supplier(boolean published) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) values (?, ?, "
                + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, "Поставщик " + id);
        return id;
    }

    private String url(UUID organization) {
        return "/api/organizations/" + organization + "/supplier-marks";
    }

    private org.springframework.test.web.servlet.ResultActions put(TestUser who, UUID organization, UUID supplier, Object mark)
            throws Exception {
        return who.client().send(HttpMethod.PUT, url(organization) + "/" + supplier, Map.of("mark", mark));
    }

    @Test
    void aCafeWithoutMarksHasEmptyLists() throws Exception {
        owner.client().get(url(org)).andExpect(status().isOk()).andExpect(jsonPath("$.mine", empty()))
                .andExpect(jsonPath("$.blocked", empty()));
    }

    @Test
    void aMarkIsPutReplacedAndRemovedAndTheAnswerIsAllTheMarks() throws Exception {
        put(owner, org, first, "MINE").andExpect(status().isOk()).andExpect(jsonPath("$.mine", contains(first.toString())))
                .andExpect(jsonPath("$.blocked", empty()));
        put(owner, org, second, "BLOCKED").andExpect(status().isOk()).andExpect(jsonPath("$.mine", contains(first.toString())))
                .andExpect(jsonPath("$.blocked", contains(second.toString())));

        // a supplier has one mark: the new one replaces the old one
        put(owner, org, first, "BLOCKED").andExpect(status().isOk()).andExpect(jsonPath("$.mine", empty()))
                .andExpect(jsonPath("$.blocked.length()").value(2));
        assertThat(jdbc.queryForObject("select count(*) from supplier_mark where organization_id = ?", Long.class, org)).isEqualTo(2L);

        assertThat(lookup.blocked(org)).containsExactlyInAnyOrder(first, second);
        assertThat(lookup.mine(org)).isEmpty();

        owner.client().delete(url(org) + "/" + first).andExpect(status().isOk()).andExpect(jsonPath("$.blocked", contains(second.toString())));
        // removing a mark that is not there is not an error
        owner.client().delete(url(org) + "/" + first).andExpect(status().isOk()).andExpect(jsonPath("$.blocked", contains(second.toString())));
        owner.client().get(url(org)).andExpect(jsonPath("$.blocked", contains(second.toString())));
    }

    @Test
    void onlyAPublishedSupplierOfTheCatalogCanBeMarked() throws Exception {
        put(owner, org, supplier(false), "MINE").andExpect(status().isNotFound());
        put(owner, org, UUID.randomUUID(), "MINE").andExpect(status().isNotFound());
        owner.client().delete(url(org) + "/" + UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void theMarkMustBeKnown() throws Exception {
        put(owner, org, first, "FAVORITE").andExpect(status().isBadRequest());
        owner.client().send(HttpMethod.PUT, url(org) + "/" + first, Map.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void aMemberReadsTheMarksButCannotChangeThem() throws Exception {
        put(owner, org, first, "MINE").andExpect(status().isOk());
        TestUser member = registerAndLogin("marks-member");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        member.client().get(url(org)).andExpect(status().isOk()).andExpect(jsonPath("$.mine", contains(first.toString())));
        put(member, org, second, "MINE").andExpect(status().isForbidden());
        member.client().delete(url(org) + "/" + first).andExpect(status().isForbidden());
        assertThat(lookup.mine(org)).containsExactly(first);
    }

    @Test
    void theMarksOfOneCafeAreInvisibleToAndUnchangeableByAnother() throws Exception {
        put(owner, org, first, "MINE").andExpect(status().isOk());
        put(owner, org, second, "BLOCKED").andExpect(status().isOk());
        TestUser other = registerAndLogin("marks-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");

        // the other cafe has its own, empty lists
        other.client().get(url(otherOrg)).andExpect(status().isOk()).andExpect(jsonPath("$.mine", empty()))
                .andExpect(jsonPath("$.blocked", empty()));
        // and reaches the marks of the first cafe through its path: 404, for a read and for a change
        other.client().get(url(org)).andExpect(status().isNotFound());
        put(other, org, first, "BLOCKED").andExpect(status().isNotFound());
        other.client().delete(url(org) + "/" + second).andExpect(status().isNotFound());
        assertThat(lookup.mine(org)).containsExactly(first);
        assertThat(lookup.blocked(org)).containsExactly(second);

        // its own change does not touch the first cafe
        put(other, otherOrg, first, "BLOCKED").andExpect(status().isOk());
        other.client().delete(url(otherOrg) + "/" + second).andExpect(status().isOk());
        assertThat(lookup.mine(org)).containsExactly(first);
        assertThat(lookup.blocked(org)).containsExactly(second);
        assertThat(lookup.blocked(otherOrg)).containsExactly(first);
    }

    @Test
    void aSupplierOrganizationHasNoMarks() throws Exception {
        TestUser supplierOwner = registerAndLogin("marks-supplier");
        UUID supplierOrg = createOrganization(supplierOwner, "Supplier", "SUPPLIER");

        supplierOwner.client().get(url(supplierOrg)).andExpect(status().isNotFound());
        put(supplierOwner, supplierOrg, first, "MINE").andExpect(status().isNotFound());
    }
}
