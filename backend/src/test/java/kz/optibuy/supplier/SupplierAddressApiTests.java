package kz.optibuy.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.geo.FakeGeocoder;

/**
 * The address of a supplier in its cabinet (D-37): set, keep, replace and clear it through the profile, the limits, the point
 * (sent by the client or found by the geocoder) and the isolation between organizations. Prices and availability keep their dates (S-03).
 */
class SupplierAddressApiTests extends IntegrationTestSupport {

    @Autowired
    private FakeGeocoder geocoder;

    private TestUser owner;
    private UUID org;

    @BeforeEach
    void setUp() throws Exception {
        geocoder.reset();
        owner = registerAndLogin("address-owner");
        org = createOrganization(owner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
    }

    @Test
    void aNewProfileHasNoAddress() throws Exception {
        profile().andExpect(status().isOk()).andExpect(jsonPath("$.address").value(nullValue()));
    }

    @Test
    void theAddressIsSetKeptReplacedAndCleared() throws Exception {
        Map<String, Object> address = address("ул. Абая", "10", "5", "Вход со двора");
        address.put("location", Map.of("lat", 43.2389, "lng", 76.9107));

        patch(Map.of("address", address, "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.city").value("ALMATY"))
                .andExpect(jsonPath("$.address.street").value("ул. Абая"))
                .andExpect(jsonPath("$.address.building").value("10"))
                .andExpect(jsonPath("$.address.unit").value("5"))
                .andExpect(jsonPath("$.address.comment").value("Вход со двора"))
                .andExpect(jsonPath("$.address.location.lat").value(43.2389))
                .andExpect(jsonPath("$.address.location.lng").value(76.9107))
                .andExpect(jsonPath("$.version").value(1));
        profile().andExpect(jsonPath("$.address.street").value("ул. Абая"));

        // a field that is not sent keeps the address
        patch(Map.of("description", Map.of("ru", "Овощи"), "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.building").value("10"));

        // an object replaces it as a whole: what is not sent is gone
        patch(Map.of("address", address("пр. Райымбека", "212", null, null), "version", 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.street").value("пр. Райымбека"))
                .andExpect(jsonPath("$.address.unit").value(nullValue()))
                .andExpect(jsonPath("$.address.comment").value(nullValue()));

        // a sent null clears it
        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("address", null);
        clear.put("version", 3);
        patch(clear).andExpect(status().isOk()).andExpect(jsonPath("$.address").value(nullValue()));
        assertThat(jdbc.queryForObject("select address_street from supplier where organization_id = ?", String.class, org)).isNull();
        assertThat(jdbc.queryForObject("select address_lat from supplier where organization_id = ?", Object.class, org)).isNull();
    }

    @Test
    void blankOptionalTextsAreNullAndTheTextsAreTrimmed() throws Exception {
        patch(Map.of("address", address("  ул. Абая  ", " 10 ", "   ", ""), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.street").value("ул. Абая"))
                .andExpect(jsonPath("$.address.building").value("10"))
                .andExpect(jsonPath("$.address.unit").value(nullValue()))
                .andExpect(jsonPath("$.address.comment").value(nullValue()));
    }

    @Test
    void streetAndBuildingAreRequiredAndTheLimitsHold() throws Exception {
        refused(address(null, "10", null, null), "address.street");
        refused(address("ул. Абая", null, null, null), "address.building");
        refused(address("   ", "10", null, null), "address.street");
        refused(address("ул. Абая", " ", null, null), "address.building");
        refused(address("а".repeat(201), "10", null, null), "address.street");
        refused(address("ул. Абая", "1".repeat(51), null, null), "address.building");
        refused(address("ул. Абая", "10", "1".repeat(51), null), "address.unit");
        refused(address("ул. Абая", "10", null, "к".repeat(501)), "address.comment");
        Map<String, Object> noCity = address("ул. Абая", "10", null, null);
        noCity.remove("city");
        refused(noCity, "address.city");
        Map<String, Object> astana = address("ул. Абая", "10", null, null);
        astana.put("city", "ASTANA");
        refused(astana, "address.city");
        // the limits themselves are fine
        patch(Map.of("address", address("а".repeat(200), "1".repeat(50), "2".repeat(50), "к".repeat(500)), "version", 0))
                .andExpect(status().isOk());
        assertThat(geocoder.queries()).isNotEmpty();
    }

    @Test
    void aPointOutsideAlmatyOrHalfAPointIsRefusedOnTheLocationField() throws Exception {
        Map<String, Object> astana = address("ул. Абая", "10", null, null);
        astana.put("location", Map.of("lat", 51.1694, "lng", 71.4491));
        patch(Map.of("address", astana, "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("address.location")));

        Map<String, Object> half = address("ул. Абая", "10", null, null);
        half.put("location", Map.of("lat", 43.2));
        refusedAs(half, "address.location");
        Map<String, Object> text = address("ул. Абая", "10", null, null);
        text.put("location", Map.of("lat", "43.2", "lng", "76.9"));
        refusedAs(text, "address.location");

        profile().andExpect(jsonPath("$.address").value(nullValue())).andExpect(jsonPath("$.version").value(0));
        assertThat(geocoder.queries()).isEmpty();
    }

    @Test
    void theGeocoderFindsThePointWhenTheClientSendsNoneAndIsNotAskedWhenItDoes() throws Exception {
        geocoder.answerWith("43.238912", "76.910734");

        patch(Map.of("address", address("ул. Абая", "10", null, null), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.location.lat").value(43.238912))
                .andExpect(jsonPath("$.address.location.lng").value(76.910734));
        assertThat(geocoder.queries()).containsExactly("Алматы, ул. Абая 10");
        assertThat(geocoder.calledInsideTransaction()).as("no network call inside a database transaction").isFalse();

        // the client put a point on the map: it is taken as it is, the geocoder is not asked
        geocoder.reset();
        geocoder.answerWith("43.3", "77.0");
        Map<String, Object> placed = address("ул. Абая", "10", null, null);
        placed.put("location", Map.of("lat", 43.25, "lng", 76.95));
        patch(Map.of("address", placed, "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.location.lat").value(43.25))
                .andExpect(jsonPath("$.address.location.lng").value(76.95));
        assertThat(geocoder.queries()).isEmpty();
    }

    @Test
    void aGeocoderThatFailsOrFindsNothingOrAnswersOutsideAlmatyGivesAnAddressWithoutAPoint() throws Exception {
        geocoder.failWith(new IllegalStateException("timeout"));
        patch(Map.of("address", address("ул. Абая", "10", null, null), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.street").value("ул. Абая"))
                .andExpect(jsonPath("$.address.location").value(nullValue()));

        geocoder.reset();
        patch(Map.of("address", address("ул. Абая", "11", null, null), "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.location").value(nullValue()));

        geocoder.reset();
        geocoder.answerWith("51.1694", "71.4491");
        patch(Map.of("address", address("ул. Абая", "12", null, null), "version", 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.building").value("12"))
                .andExpect(jsonPath("$.address.location").value(nullValue()));
        assertThat(jdbc.queryForObject("select address_lat from supplier where organization_id = ?", Object.class, org)).isNull();
    }

    @Test
    void theGeocoderIsNotAskedForARefusedAddressOrAClearOrAnUnauthorizedUser() throws Exception {
        geocoder.answerWith("43.25", "76.95");
        refused(address(null, "10", null, null), "address.street");
        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("address", null);
        clear.put("version", 0);
        patch(clear).andExpect(status().isOk());

        TestUser stranger = registerAndLogin("address-stranger");
        stranger.client().patch("/api/organizations/" + org + "/supplier/profile",
                Map.of("address", address("ул. Абая", "10", null, null), "version", 1)).andExpect(status().isNotFound());
        assertThat(geocoder.queries()).isEmpty();
    }

    @Test
    void aStaleVersionStillConflictsAndNothingIsWritten() throws Exception {
        patch(Map.of("address", address("ул. Абая", "10", null, null), "version", 0)).andExpect(status().isOk());

        patch(Map.of("address", address("ул. Другая", "99", null, null), "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        profile().andExpect(jsonPath("$.address.street").value("ул. Абая"));
    }

    @Test
    void changingTheAddressDoesNotTouchPricesOrAvailabilityDates() throws Exception {
        profile().andExpect(status().isOk());
        UUID supplier = jdbc.queryForObject("select id from supplier where organization_id = ?", UUID.class, org);
        UUID category = UUID.randomUUID();
        jdbc.update("insert into category (id, slug, name_ru, attribute_defs, created_at, updated_at, version) "
                + "values (?, ?, 'К', '[]'::jsonb, now(), now(), 0)", category, "c-" + category);
        UUID offer = UUID.randomUUID();
        jdbc.update("insert into offer (id, supplier_id, category_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, price_updated_at, availability, "
                + "availability_updated_at, status, visibility, source_kind, created_at, updated_at, version) "
                + "values (?, ?, ?, 'Товар', 'BOX', 1, 1, 'L', 100, 'KZT', 'PACK', 'FROM_SOURCE', now() - interval '3 days', "
                + "'CONFIRMED', now() - interval '2 days', 'PUBLISHED', 'PUBLIC', 'SUPPLIER', now(), now(), 0)", offer, supplier, category);
        Map<String, Object> before = jdbc.queryForMap("select price_updated_at, availability_updated_at from offer where id = ?", offer);

        patch(Map.of("address", address("ул. Абая", "10", null, null), "version", 0)).andExpect(status().isOk());

        assertThat(jdbc.queryForMap("select price_updated_at, availability_updated_at from offer where id = ?", offer)).isEqualTo(before);
    }

    @Test
    void anotherSupplierCannotReadOrChangeTheAddressAndACafeSeesNoSupplierProfile() throws Exception {
        patch(Map.of("address", address("ул. Абая", "10", null, null), "version", 0)).andExpect(status().isOk());

        TestUser other = registerAndLogin("address-other");
        UUID otherOrg = createOrganization(other, "Другой поставщик " + UUID.randomUUID(), "SUPPLIER");
        String url = "/api/organizations/" + org + "/supplier/profile";
        other.client().get(url).andExpect(status().isNotFound());
        other.client().patch(url, Map.of("address", address("ул. Чужая", "1", null, null), "version", 1))
                .andExpect(status().isNotFound());
        // its own profile is its own: it has no address, and the other one is untouched
        other.client().get("/api/organizations/" + otherOrg + "/supplier/profile").andExpect(status().isOk())
                .andExpect(jsonPath("$.address").value(nullValue()));
        profile().andExpect(jsonPath("$.address.street").value("ул. Абая"));

        // a café has no supplier cabinet at all: 404 whatever the role
        TestUser cafeOwner = registerAndLogin("address-cafe");
        UUID cafe = createOrganization(cafeOwner, "Кафе", "CAFE");
        cafeOwner.client().get("/api/organizations/" + cafe + "/supplier/profile").andExpect(status().isNotFound());
        cafeOwner.client().patch("/api/organizations/" + cafe + "/supplier/profile",
                Map.of("address", address("ул. Абая", "10", null, null), "version", 0)).andExpect(status().isNotFound());
        // an organization id taken from another's profile in the path is no proof of access
        cafeOwner.client().patch(url, Map.of("address", address("ул. Чужая", "1", null, null), "version", 1))
                .andExpect(status().isNotFound());
        profile().andExpect(jsonPath("$.address.street").value("ул. Абая"));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private ResultActions profile() throws Exception {
        return owner.client().get("/api/organizations/" + org + "/supplier/profile");
    }

    private ResultActions patch(Map<String, ?> body) throws Exception {
        return owner.client().patch("/api/organizations/" + org + "/supplier/profile", body);
    }

    private void refused(Map<String, Object> address, String field) throws Exception {
        patch(Map.of("address", address, "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem(field)));
    }

    private void refusedAs(Map<String, Object> address, String field) throws Exception {
        refused(address, field);
    }

    private static Map<String, Object> address(String street, String building, String unit, String comment) {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("city", "ALMATY");
        address.put("street", street);
        address.put("building", building);
        address.put("unit", unit);
        address.put("comment", comment);
        return address;
    }
}
