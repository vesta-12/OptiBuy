package kz.optibuy.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.IntegrationTestSupport;

/**
 * The supplier cabinet: the profile and the delivery terms (M-03; F-SUP-01, F-SUP-07; S-03, D-09). Categories and
 * delivery zones have no write API, so they are seeded by SQL; the database is shared by all tests, so every test makes
 * its own organizations, categories and zones.
 */
class SupplierCabinetApiTests extends IntegrationTestSupport {

    private TestUser owner;
    private UUID org;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("supplier-owner");
        org = createOrganization(owner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
    }

    // ------------------------------------------------------------------------------------------------ profile

    @Test
    void theFirstReadMakesTheProfileAndALaterOneReadsTheSameRow() throws Exception {
        assertThat(supplierRows(org)).isZero();

        profile().andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(org.toString()))
                .andExpect(jsonPath("$.description").value(nullValue()))
                .andExpect(jsonPath("$.categoryIds", hasSize(0)))
                .andExpect(jsonPath("$.contacts", hasSize(0)))
                .andExpect(jsonPath("$.logo").value(nullValue()))
                .andExpect(jsonPath("$.publishedAt").value(nullValue()))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.version").value(0));
        profile().andExpect(status().isOk()).andExpect(jsonPath("$.version").value(0));

        assertThat(supplierRows(org)).isEqualTo(1);
        Map<String, Object> row = jdbc.queryForMap("select s.name, s.source_kind, s.verification_status, s.published_at, o.name as org_name "
                + "from supplier s join organization o on o.id = s.organization_id where s.organization_id = ?", org);
        assertThat(row.get("name")).isEqualTo(row.get("org_name"));
        assertThat(row.get("source_kind")).isEqualTo("SUPPLIER");
        assertThat(row.get("verification_status")).isEqualTo("UNVERIFIED");
        assertThat(row.get("published_at")).isNull();
    }

    @Test
    void patchChangesTheDescriptionCategoriesAndContacts() throws Exception {
        UUID dairy = category(false);
        UUID veg = category(false);

        ResultActions patched = patchProfile(Map.of(
                "description", Map.of("ru", "Овощи и молоко", "kk", "Көкөніс пен сүт"),
                "categoryIds", List.of(dairy, veg),
                "contacts", List.of(
                        contact("PHONE", "+77010000001", "Отдел продаж", true),
                        contact("WHATSAPP", "+77010000002", null, false),
                        contact("EMAIL", "sales@example.com", null, false),
                        contact("WEBSITE", "https://example.com", null, false),
                        contact("TELEGRAM", "@supplier_kz", null, false)),
                "version", 0));
        patched.andExpect(status().isOk())
                .andExpect(jsonPath("$.description.ru").value("Овощи и молоко"))
                .andExpect(jsonPath("$.description.kk").value("Көкөніс пен сүт"))
                .andExpect(jsonPath("$.categoryIds", hasSize(2)))
                .andExpect(jsonPath("$.contacts", hasSize(5)))
                .andExpect(jsonPath("$.contacts[0].kind").value("PHONE"))
                .andExpect(jsonPath("$.contacts[0].label").value("Отдел продаж"))
                .andExpect(jsonPath("$.contacts[0].preferred").value(true))
                .andExpect(jsonPath("$.contacts[1].label").value(nullValue()))
                .andExpect(jsonPath("$.version").value(1));

        profile().andExpect(jsonPath("$.description.ru").value("Овощи и молоко"))
                .andExpect(jsonPath("$.categoryIds", hasSize(2)))
                .andExpect(jsonPath("$.version").value(1));
        assertThat(jdbc.queryForObject("select count(*) from supplier_category sc join supplier s on s.id = sc.supplier_id "
                + "where s.organization_id = ?", Integer.class, org)).isEqualTo(2);

        // a field that is not sent stays; a category list that is sent replaces the old one
        patchProfile(Map.of("categoryIds", List.of(veg), "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryIds", contains(veg.toString())))
                .andExpect(jsonPath("$.description.ru").value("Овощи и молоко"))
                .andExpect(jsonPath("$.contacts", hasSize(5)))
                .andExpect(jsonPath("$.version").value(2));
        // an empty list clears, a sent null clears the description
        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("description", null);
        clear.put("categoryIds", List.of());
        clear.put("contacts", List.of());
        clear.put("version", 2);
        patchProfile(clear).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value(nullValue()))
                .andExpect(jsonPath("$.categoryIds", hasSize(0)))
                .andExpect(jsonPath("$.contacts", hasSize(0)))
                .andExpect(jsonPath("$.version").value(3));
    }

    @Test
    void editingTheProfileDoesNotTouchVerificationOrPublication() throws Exception {
        profile().andExpect(status().isOk());
        jdbc.update("update supplier set verification_status = 'VERIFIED', published_at = now() where organization_id = ?", org);
        Map<String, Object> before = jdbc.queryForMap("select verification_status, published_at, name, bin from supplier where organization_id = ?", org);

        patchProfile(Map.of("description", Map.of("ru", "Новое описание"), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.publishedAt").isNotEmpty());

        assertThat(jdbc.queryForMap("select verification_status, published_at, name, bin from supplier where organization_id = ?", org))
                .isEqualTo(before);
    }

    @Test
    void aStaleVersionIsAConflictAndALostUpdateIsNotPossible() throws Exception {
        patchProfile(Map.of("description", Map.of("ru", "Первое"), "version", 0)).andExpect(status().isOk());

        patchProfile(Map.of("description", Map.of("ru", "Второе"), "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        profile().andExpect(jsonPath("$.description.ru").value("Первое")).andExpect(jsonPath("$.version").value(1));

        patchProfile(Map.of("description", Map.of("ru", "Из будущего"), "version", 100)).andExpect(status().isConflict());
        patchProfile(Map.of("description", Map.of("ru", "Без версии"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void anUnknownOrArchivedCategoryIsRefused() throws Exception {
        UUID archived = category(true);

        patchProfile(Map.of("categoryIds", List.of(UUID.randomUUID()), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("categoryIds"));
        patchProfile(Map.of("categoryIds", List.of(archived), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryIds"));
        // one good category does not excuse a bad one
        patchProfile(Map.of("categoryIds", List.of(category(false), archived), "version", 0)).andExpect(status().isBadRequest());
        profile().andExpect(jsonPath("$.categoryIds", hasSize(0))).andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void aLogoCannotBeSetYet() throws Exception {
        patchProfile(Map.of("logoFileId", UUID.randomUUID(), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("logoFileId"));
        // "no logo" is fine
        Map<String, Object> none = new LinkedHashMap<>();
        none.put("logoFileId", null);
        none.put("version", 0);
        patchProfile(none).andExpect(status().isOk()).andExpect(jsonPath("$.logo").value(nullValue()));
    }

    @Test
    void contactsAreChecked() throws Exception {
        assertContactRefused(contact("FAX", "+77010000001", null, false), "contacts[0].kind");
        assertContactRefused(contact("PHONE", "87010000001", null, false), "contacts[0].value");
        assertContactRefused(contact("WHATSAPP", "+7 701 000 00 01", null, false), "contacts[0].value");
        assertContactRefused(contact("EMAIL", "not-an-email", null, false), "contacts[0].value");
        assertContactRefused(contact("WEBSITE", "javascript:alert(1)", null, false), "contacts[0].value");
        assertContactRefused(contact("WEBSITE", "https://bank.kz@evil.example", null, false), "contacts[0].value");
        assertContactRefused(contact("TELEGRAM", "supplier", null, false), "contacts[0].value");
        assertContactRefused(contact("PHONE", "  ", null, false), "contacts[0].value");
        assertContactRefused(contact("PHONE", "+77010000001", "x".repeat(101), false), "contacts[0].label");

        // at most one preferred
        patchProfile(Map.of("contacts", List.of(contact("PHONE", "+77010000001", null, true),
                contact("EMAIL", "a@example.com", null, true)), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("contacts[1].preferred"));
        // at most 20
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            many.add(contact("EMAIL", "a" + i + "@example.com", null, false));
        }
        patchProfile(Map.of("contacts", many, "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("contacts"));
        patchProfile(Map.of("contacts", many.subList(0, 20), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.contacts", hasSize(20)));
    }

    @Test
    void theDescriptionIsChecked() throws Exception {
        patchProfile(Map.of("description", Map.of("kk", "Тек қазақша"), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("description.ru"));
        patchProfile(Map.of("description", Map.of("ru", "  "), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("description.ru"));
        patchProfile(Map.of("description", Map.of("ru", "я".repeat(4001)), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("description.ru"));
        patchProfile(Map.of("description", "just text", "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("description"));
    }

    // ------------------------------------------------------------------------------------------------ delivery terms

    @Test
    void termsThatWereNeverSavedAreUnknownAndNotFree() throws Exception {
        terms().andExpect(status().isOk())
                .andExpect(jsonPath("$.zones", hasSize(0)))
                .andExpect(jsonPath("$.minimumOrder.kind").value("UNKNOWN"))
                .andExpect(jsonPath("$.minimumOrder.amount").doesNotExist())
                .andExpect(jsonPath("$.notes").value(nullValue()))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()))
                .andExpect(jsonPath("$.version").value(0));
        assertThat(jdbc.queryForObject("select count(*) from delivery_terms dt join supplier s on s.id = dt.supplier_id "
                + "where s.organization_id = ?", Integer.class, org)).isZero();
    }

    @Test
    void termsAreSavedReplacedAndReadBack() throws Exception {
        UUID almaly = zone("Алмалинский", "Алмалы");
        UUID bostandyk = zone("Бостандыкский", null);
        UUID auezov = zone("Ауэзовский", null);
        UUID medeu = zone("Медеуский", null);

        putTerms(Map.of(
                "zones", List.of(
                        zone(almaly, Map.of("kind", "FREE_FROM", "threshold", money("50000.00"), "otherwise", money("2000.00")),
                                1, List.of("WED", "MON", "FRI"), "14:00"),
                        zone(bostandyk, Map.of("kind", "FIXED", "cost", money("3000")), 2, List.of("TUE", "FRI"), null),
                        zone(auezov, Map.of("kind", "BY_AGREEMENT"), null, null, null),
                        zone(medeu, Map.of("kind", "FREE"), 0, null, "09:30")),
                "minimumOrder", Map.of("kind", "AMOUNT", "amount", money("30000.00"), "includesDelivery", "NO"),
                "notes", Map.of("ru", "Доставка в день заказа", "kk", "Тапсырыс күні жеткізу"),
                "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.notes.ru").value("Доставка в день заказа"))
                .andExpect(jsonPath("$.minimumOrder.kind").value("AMOUNT"))
                .andExpect(jsonPath("$.minimumOrder.amount.amount").value("30000.00"))
                .andExpect(jsonPath("$.minimumOrder.amount.currency").value("KZT"))
                .andExpect(jsonPath("$.minimumOrder.includesDelivery").value("NO"));

        ResultActions read = terms().andExpect(status().isOk()).andExpect(jsonPath("$.zones", hasSize(4)))
                .andExpect(jsonPath("$.version").value(1));
        // each zone by its id (the order is by id)
        String body = body(read);
        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(body, "$.zones[?(@.zoneId=='" + almaly + "')].zoneName"))
                .containsExactly(nameRu(almaly));
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(body, "$.zones[?(@.zoneId=='" + almaly + "')].cost.kind"))
                .containsExactly("FREE_FROM");
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(body, "$.zones[?(@.zoneId=='" + almaly + "')].cost.threshold.amount"))
                .containsExactly("50000.00");
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(body, "$.zones[?(@.zoneId=='" + almaly + "')].cost.otherwise.amount"))
                .containsExactly("2000.00");
        assertThat(com.jayway.jsonpath.JsonPath.<List<List<String>>>read(body, "$.zones[?(@.zoneId=='" + almaly + "')].deliveryDays"))
                .containsExactly(List.of("MON", "WED", "FRI"));
        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(body, "$.zones[?(@.zoneId=='" + almaly + "')].cutoffTime"))
                .containsExactly("14:00");
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(body, "$.zones[?(@.zoneId=='" + bostandyk + "')].cost.cost.amount"))
                .containsExactly("3000.00");
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(body, "$.zones[?(@.zoneId=='" + auezov + "')].cost.kind"))
                .containsExactly("BY_AGREEMENT");
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(body, "$.zones[?(@.zoneId=='" + medeu + "')].cost.kind"))
                .containsExactly("FREE");
        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(body, "$.zones[?(@.zoneId=='" + medeu + "')].cutoffTime"))
                .containsExactly("09:30");

        // the name of a zone follows the language of the request, Russian when there is no translation
        String kazakh = body(newClientOf(owner).withHeader("Accept-Language", "kk")
                .get("/api/organizations/" + org + "/supplier/delivery-terms"));
        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(kazakh, "$.zones[?(@.zoneId=='" + almaly + "')].zoneName"))
                .containsExactly(nameKk(almaly));
        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(kazakh, "$.zones[?(@.zoneId=='" + bostandyk + "')].zoneName"))
                .containsExactly(nameRu(bostandyk));

        // a second PUT replaces everything: a zone that is not sent is not served
        putTerms(Map.of("zones", List.of(zone(medeu, Map.of("kind", "UNKNOWN"), null, null, null)),
                "minimumOrder", Map.of("kind", "NONE"), "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.zones", hasSize(1)))
                .andExpect(jsonPath("$.zones[0].zoneId").value(medeu.toString()))
                .andExpect(jsonPath("$.zones[0].cost.kind").value("UNKNOWN"))
                .andExpect(jsonPath("$.zones[0].cost.cost").doesNotExist())
                .andExpect(jsonPath("$.zones[0].leadTimeDays").value(nullValue()))
                .andExpect(jsonPath("$.zones[0].deliveryDays").value(nullValue()))
                .andExpect(jsonPath("$.zones[0].cutoffTime").value(nullValue()))
                .andExpect(jsonPath("$.minimumOrder.kind").value("NONE"))
                .andExpect(jsonPath("$.minimumOrder.amount").doesNotExist())
                .andExpect(jsonPath("$.notes").value(nullValue()))
                .andExpect(jsonPath("$.version").value(2));
        assertThat(zoneRows(org)).isEqualTo(1);

        // an empty list of zones is allowed: nothing is served
        putTerms(Map.of("zones", List.of(), "minimumOrder", Map.of("kind", "UNKNOWN"), "version", 2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.zones", hasSize(0)))
                .andExpect(jsonPath("$.minimumOrder.kind").value("UNKNOWN"))
                .andExpect(jsonPath("$.version").value(3));
    }

    @Test
    void freeDeliveryIsNeverADefault() throws Exception {
        UUID noCost = zone("Без правила", null);
        UUID emptyRule = zone("Пустое правило", null);
        UUID nullRule = zone("Нулевое правило", null);
        Map<String, Object> withNullCost = new LinkedHashMap<>();
        withNullCost.put("zoneId", nullRule);
        withNullCost.put("cost", null);

        putTerms(Map.of("zones", List.of(Map.of("zoneId", noCost), Map.of("zoneId", emptyRule, "cost", Map.of()), withNullCost),
                "minimumOrder", Map.of("kind", "UNKNOWN"), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.zones", hasSize(3)));

        assertThat(jdbc.queryForList("select distinct cost_kind from delivery_zone_terms dz join supplier s on s.id = dz.supplier_id "
                + "where s.organization_id = ?", String.class, org)).containsExactly("UNKNOWN");
        assertThat(jdbc.queryForList("select cost_amount from delivery_zone_terms dz join supplier s on s.id = dz.supplier_id "
                + "where s.organization_id = ? and cost_amount is not null", org)).isEmpty();
        // the minimum order that was not said is unknown too, not "none"
        terms().andExpect(jsonPath("$.minimumOrder.kind").value("UNKNOWN"));
    }

    @Test
    void theTermsAreChecked() throws Exception {
        UUID ok = zone("Нормальная", null);
        UUID other = zone("Другая", null);
        UUID archived = zone("Архивная", null);
        jdbc.update("update delivery_zone set archived = true where id = ?", archived);
        Map<String, Object> none = Map.of("kind", "NONE");

        // the zone: exists, is selectable, is not repeated
        assertTermsRefused(List.of(Map.of("zoneId", UUID.randomUUID())), none, "zones[0].zoneId");
        assertTermsRefused(List.of(Map.of("zoneId", archived)), none, "zones[0].zoneId");
        assertTermsRefused(List.of(Map.of("zoneId", ok), Map.of("zoneId", ok)), none, "zones[1].zoneId");
        assertTermsRefused(List.of(Map.of("leadTimeDays", 1)), none, "zones[0].zoneId");

        // FIXED needs a cost that is not negative; the other amounts do not belong to it
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "FIXED"), null, null, null)), none, "zones[0].cost.cost");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "UNKNOWN"), null, null, null),
                zone(other, Map.of("kind", "FIXED"), null, null, null)), none, "zones[1].cost.cost");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "FIXED", "cost", money("-1")), null, null, null)), none, "zones[0].cost.cost");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "FIXED", "cost", money("100"), "threshold", money("1")), null, null, null)),
                none, "zones[0].cost.threshold");
        // FREE_FROM needs a threshold above zero; "otherwise" is optional but not negative
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "FREE_FROM"), null, null, null)), none, "zones[0].cost.threshold");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "FREE_FROM", "threshold", money("0")), null, null, null)), none,
                "zones[0].cost.threshold");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "FREE_FROM", "threshold", money("100"), "otherwise", money("-5")),
                null, null, null)), none, "zones[0].cost.otherwise");
        // the other kinds carry no amounts
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "FREE", "cost", money("0")), null, null, null)), none, "zones[0].cost.cost");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "BY_AGREEMENT", "otherwise", money("1")), null, null, null)), none,
                "zones[0].cost.otherwise");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "CHEAP"), null, null, null)), none, "zones[0].cost.kind");

        // money is tenge only and has at most two fraction digits
        assertTermsRefusedAnywhere(List.of(zone(ok, Map.of("kind", "FIXED", "cost", Map.of("amount", "100.00", "currency", "USD")),
                null, null, null)), none);
        assertTermsRefusedAnywhere(List.of(zone(ok, Map.of("kind", "FIXED", "cost", money("100.005")), null, null, null)), none);
        // a JSON number is not an amount: the wrong type is a malformed request, not a wrong value
        putTerms(Map.of("zones", List.of(zone(ok, Map.of("kind", "FIXED", "cost", Map.of("amount", 100, "currency", "KZT")),
                null, null, null)), "minimumOrder", none, "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));

        // lead time 0..365, weekdays, cut-off time
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "UNKNOWN"), -1, null, null)), none, "zones[0].leadTimeDays");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "UNKNOWN"), 366, null, null)), none, "zones[0].leadTimeDays");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "UNKNOWN"), null, List.of("MON", "FUNDAY"), null)), none, "zones[0].deliveryDays[1]");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "UNKNOWN"), null, List.of("mon"), null)), none, "zones[0].deliveryDays[0]");
        assertTermsRefused(List.of(zone(ok, Map.of("kind", "UNKNOWN"), null, List.of(), null)), none, "zones[0].deliveryDays");
        for (String time : List.of("25:00", "9:05", "14:60", "14", "14:00:00", "")) {
            assertTermsRefused(List.of(zone(ok, Map.of("kind", "UNKNOWN"), null, null, time)), none, "zones[0].cutoffTime");
        }

        // the minimum order
        assertTermsRefused(List.of(), Map.of("kind", "AMOUNT"), "minimumOrder.amount");
        assertTermsRefused(List.of(), Map.of("kind", "AMOUNT", "amount", money("0")), "minimumOrder.amount");
        assertTermsRefused(List.of(), Map.of("kind", "NONE", "amount", money("100")), "minimumOrder.amount");
        assertTermsRefused(List.of(), Map.of("kind", "SOME"), "minimumOrder.kind");
        assertTermsRefused(List.of(), Map.of(), "minimumOrder.kind");

        // notes
        putTerms(Map.of("zones", List.of(), "minimumOrder", none, "notes", Map.of("ru", "я".repeat(2001)), "version", 0))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("notes.ru"));
        putTerms(Map.of("zones", List.of(), "minimumOrder", none, "notes", Map.of("ru", " "), "version", 0))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("notes.ru"));

        // the body
        putTerms(Map.of("minimumOrder", none, "version", 0)).andExpect(status().isBadRequest());
        putTerms(Map.of("zones", List.of(), "version", 0)).andExpect(status().isBadRequest());
        putTerms(Map.of("zones", List.of(), "minimumOrder", none)).andExpect(status().isBadRequest());

        // nothing of all this was saved
        terms().andExpect(jsonPath("$.zones", hasSize(0))).andExpect(jsonPath("$.version").value(0));
        assertThat(zoneRows(org)).isZero();
    }

    @Test
    void theBoundariesAreAccepted() throws Exception {
        UUID a = zone("Граница А", null);
        UUID b = zone("Граница Б", null);

        putTerms(Map.of("zones", List.of(
                zone(a, Map.of("kind", "FIXED", "cost", money("0")), 0, List.of("SUN"), "00:00"),
                zone(b, Map.of("kind", "FREE_FROM", "threshold", money("0.01")), 365, List.of("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"), "23:59")),
                "minimumOrder", Map.of("kind", "AMOUNT", "amount", money("0.01")),
                "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.zones", hasSize(2)))
                .andExpect(jsonPath("$.minimumOrder.includesDelivery").value("UNKNOWN"));
        // FREE_FROM without "otherwise": the cost below the threshold is unknown, and says so by being null
        String body = body(terms());
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(body, "$.zones[?(@.zoneId=='" + b + "')].cost.otherwise"))
                .containsExactly((Object) null);
    }

    @Test
    void aStaleVersionOfTheTermsIsAConflict() throws Exception {
        UUID z = zone("Для версии", null);
        List<Map<String, Object>> zones = List.of(zone(z, Map.of("kind", "UNKNOWN"), null, null, null));
        Map<String, Object> none = Map.of("kind", "NONE");

        putTerms(Map.of("zones", zones, "minimumOrder", none, "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));
        // a second client that still holds the version of the empty terms must not overwrite
        putTerms(Map.of("zones", List.of(), "minimumOrder", none, "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        putTerms(Map.of("zones", List.of(), "minimumOrder", none, "version", 100)).andExpect(status().isConflict());
        terms().andExpect(jsonPath("$.zones", hasSize(1))).andExpect(jsonPath("$.version").value(1));
        putTerms(Map.of("zones", List.of(), "minimumOrder", none, "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2));
    }

    @Test
    void editingTheTermsDoesNotTouchTheProfile() throws Exception {
        profile().andExpect(jsonPath("$.version").value(0));
        putTerms(Map.of("zones", List.of(), "minimumOrder", Map.of("kind", "NONE"), "version", 0)).andExpect(status().isOk());
        profile().andExpect(jsonPath("$.version").value(0));
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void anotherSuppliersOwnerGetsNotFoundOnEveryRoute() throws Exception {
        TestUser stranger = registerAndLogin("supplier-stranger");
        UUID strangerOrg = createOrganization(stranger, "Чужой поставщик " + UUID.randomUUID(), "SUPPLIER");
        UUID z = zone("Чужая зона", null);

        for (String path : List.of("profile", "delivery-terms")) {
            stranger.client().get("/api/organizations/" + org + "/supplier/" + path).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        stranger.client().patch("/api/organizations/" + org + "/supplier/profile",
                Map.of("description", Map.of("ru", "Взлом"), "version", 0)).andExpect(status().isNotFound());
        stranger.client().send(HttpMethod.PUT, "/api/organizations/" + org + "/supplier/delivery-terms",
                Map.of("zones", List.of(Map.of("zoneId", z)), "minimumOrder", Map.of("kind", "NONE"), "version", 0))
                .andExpect(status().isNotFound());
        // a missing organization answers the same as a foreign one
        stranger.client().get("/api/organizations/" + UUID.randomUUID() + "/supplier/profile").andExpect(status().isNotFound());

        // nothing was made or changed in the victim's cabinet
        assertThat(supplierRows(org)).isZero();
        profile().andExpect(jsonPath("$.description").value(nullValue())).andExpect(jsonPath("$.version").value(0));

        // and the stranger's own cabinet is theirs alone
        stranger.client().get("/api/organizations/" + strangerOrg + "/supplier/profile").andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(strangerOrg.toString()));
        owner.client().get("/api/organizations/" + strangerOrg + "/supplier/profile").andExpect(status().isNotFound());
    }

    @Test
    void aCafeHasNoSupplierCabinet() throws Exception {
        TestUser cafeOwner = registerAndLogin("cafe-owner");
        UUID cafe = createOrganization(cafeOwner, "Кафе " + UUID.randomUUID(), "CAFE");
        UUID z = zone("Зона кафе", null);

        cafeOwner.client().get("/api/organizations/" + cafe + "/supplier/profile").andExpect(status().isNotFound());
        cafeOwner.client().get("/api/organizations/" + cafe + "/supplier/delivery-terms").andExpect(status().isNotFound());
        cafeOwner.client().patch("/api/organizations/" + cafe + "/supplier/profile",
                Map.of("description", Map.of("ru", "Кафе-поставщик"), "version", 0)).andExpect(status().isNotFound());
        cafeOwner.client().send(HttpMethod.PUT, "/api/organizations/" + cafe + "/supplier/delivery-terms",
                Map.of("zones", List.of(Map.of("zoneId", z)), "minimumOrder", Map.of("kind", "NONE"), "version", 0))
                .andExpect(status().isNotFound());
        // a member of the café too, whatever the role: the answer must not say "forbidden" about a cabinet that is not there
        TestUser member = registerAndLogin("cafe-member");
        cafeOwner.client().post("/api/organizations/" + cafe + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        member.client().patch("/api/organizations/" + cafe + "/supplier/profile",
                Map.of("description", Map.of("ru", "x"), "version", 0)).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("select count(*) from supplier where organization_id = ?", Integer.class, cafe)).isZero();
    }

    @Test
    void aMemberReadsButDoesNotChange() throws Exception {
        TestUser analyst = registerAndLogin("supplier-analyst");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        UUID z = zone("Зона аналитика", null);

        analyst.client().get("/api/organizations/" + org + "/supplier/profile").andExpect(status().isOk());
        analyst.client().get("/api/organizations/" + org + "/supplier/delivery-terms").andExpect(status().isOk());
        analyst.client().patch("/api/organizations/" + org + "/supplier/profile",
                Map.of("description", Map.of("ru", "Правка аналитика"), "version", 0)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        analyst.client().send(HttpMethod.PUT, "/api/organizations/" + org + "/supplier/delivery-terms",
                Map.of("zones", List.of(Map.of("zoneId", z)), "minimumOrder", Map.of("kind", "NONE"), "version", 0))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));

        profile().andExpect(jsonPath("$.description").value(nullValue())).andExpect(jsonPath("$.version").value(0));
        terms().andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void withoutASessionEveryRouteIsUnauthorized() throws Exception {
        String base = "/api/organizations/" + org + "/supplier/";

        newClient().get(base + "profile").andExpect(status().isUnauthorized());
        newClient().get(base + "delivery-terms").andExpect(status().isUnauthorized());
        newClient().patch(base + "profile", Map.of("version", 0)).andExpect(status().isUnauthorized());
        newClient().send(HttpMethod.PUT, base + "delivery-terms",
                Map.of("zones", List.of(), "minimumOrder", Map.of("kind", "NONE"), "version", 0)).andExpect(status().isUnauthorized());
        assertThat(supplierRows(org)).isZero();
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private ResultActions profile() throws Exception {
        return owner.client().get("/api/organizations/" + org + "/supplier/profile");
    }

    private ResultActions patchProfile(Map<String, ?> body) throws Exception {
        return owner.client().patch("/api/organizations/" + org + "/supplier/profile", body);
    }

    private ResultActions terms() throws Exception {
        return owner.client().get("/api/organizations/" + org + "/supplier/delivery-terms");
    }

    private ResultActions putTerms(Map<String, ?> body) throws Exception {
        return owner.client().send(HttpMethod.PUT, "/api/organizations/" + org + "/supplier/delivery-terms", body);
    }

    private static kz.optibuy.ApiClient newClientOf(TestUser user) {
        return user.client();
    }

    private void assertContactRefused(Map<String, Object> contact, String field) throws Exception {
        patchProfile(Map.of("contacts", List.of(contact), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    private void assertTermsRefused(List<?> zones, Map<String, Object> minimumOrder, String field) throws Exception {
        putTerms(Map.of("zones", zones, "minimumOrder", minimumOrder, "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    private void assertTermsRefusedAnywhere(List<?> zones, Map<String, Object> minimumOrder) throws Exception {
        putTerms(Map.of("zones", zones, "minimumOrder", minimumOrder, "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private static Map<String, Object> contact(String kind, String value, String label, boolean preferred) {
        Map<String, Object> contact = new LinkedHashMap<>();
        contact.put("kind", kind);
        contact.put("value", value);
        contact.put("label", label);
        contact.put("preferred", preferred);
        return contact;
    }

    private static Map<String, Object> money(String amount) {
        return Map.of("amount", amount, "currency", "KZT");
    }

    private static Map<String, Object> zone(UUID zoneId, Map<String, Object> cost, Integer leadTimeDays, List<String> deliveryDays,
            String cutoffTime) {
        Map<String, Object> zone = new LinkedHashMap<>();
        zone.put("zoneId", zoneId);
        zone.put("cost", cost);
        zone.put("leadTimeDays", leadTimeDays);
        zone.put("deliveryDays", deliveryDays);
        zone.put("cutoffTime", cutoffTime);
        return zone;
    }

    private UUID zone(String nameRu, String nameKk) {
        return insertDeliveryZone(nameRu + " " + UUID.randomUUID(), nameKk == null ? null : nameKk + " " + UUID.randomUUID(), false);
    }

    private String nameRu(UUID zoneId) {
        return jdbc.queryForObject("select name_ru from delivery_zone where id = ?", String.class, zoneId);
    }

    private String nameKk(UUID zoneId) {
        return jdbc.queryForObject("select name_kk from delivery_zone where id = ?", String.class, zoneId);
    }

    private UUID category(boolean archived) {
        return insertCategory(null, "cat-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", archived);
    }

    private int supplierRows(UUID organizationId) {
        return jdbc.queryForObject("select count(*) from supplier where organization_id = ?", Integer.class, organizationId);
    }

    private int zoneRows(UUID organizationId) {
        return jdbc.queryForObject("select count(*) from delivery_zone_terms dz join supplier s on s.id = dz.supplier_id "
                + "where s.organization_id = ?", Integer.class, organizationId);
    }
}
