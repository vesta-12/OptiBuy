package kz.optibuy.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import tools.jackson.databind.JsonNode;

class ReferenceApiTests extends IntegrationTestSupport {

    private static final String MILK_ATTRIBUTES = """
            [{"key":"fat_percent","name":{"ru":"Жирность","kk":"Майлылығы"},"type":"NUMBER","unit":"%",
              "options":null,"filterable":true,"matchRelevant":true},
             {"key":"variety","name":{"ru":"Сорт","kk":"Сорт (қаз)"},"type":"ENUM","unit":null,
              "options":[{"value":"cherry","label":{"ru":"Черри","kk":"Шие"}},
                         {"value":"pink","label":{"ru":"Розовые"}}],
              "filterable":true,"matchRelevant":false}]
            """;

    private JsonNode read(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private JsonNode byId(JsonNode array, UUID id) {
        for (JsonNode element : array) {
            if (id.toString().equals(element.path("id").asString())) {
                return element;
            }
        }
        return null;
    }

    private List<String> ids(JsonNode array) {
        return array.valueStream().map(element -> element.path("id").asString()).toList();
    }

    @Test
    @DisplayName("categories: names and characteristics in the language of the request, archived ones left out")
    void categoriesInBothLanguages() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID root = insertCategory(null, "ref-root-" + tag, "Молочная продукция", "Сүт өнімдері", 900_020, "[]", false);
        UUID milk = insertCategory(root, "ref-milk-" + tag, "Молоко", "Сүт", 900_010, MILK_ATTRIBUTES, false);
        UUID archived = insertCategory(null, "ref-old-" + tag, "Старая", null, 900_005, "[]", true);
        ApiClientHolder user = new ApiClientHolder(registerAndLogin("ref-categories"));

        JsonNode ru = read(user.get("/api/reference/categories", null).andExpect(status().isOk()));
        assertThat(ids(ru)).contains(root.toString(), milk.toString()).doesNotContain(archived.toString());
        JsonNode milkRu = byId(ru, milk);
        assertThat(milkRu.path("name").asString()).isEqualTo("Молоко");
        assertThat(milkRu.path("parentId").asString()).isEqualTo(root.toString());
        assertThat(milkRu.path("slug").asString()).isEqualTo("ref-milk-" + tag);
        assertThat(milkRu.path("sortOrder").asInt()).isEqualTo(900_010);
        JsonNode fat = milkRu.path("attributeDefs").get(0);
        assertThat(fat.path("key").asString()).isEqualTo("fat_percent");
        assertThat(fat.path("name").asString()).isEqualTo("Жирность");
        assertThat(fat.path("type").asString()).isEqualTo("NUMBER");
        assertThat(fat.path("unit").asString()).isEqualTo("%");
        assertThat(fat.path("options").isNull()).isTrue();
        assertThat(fat.path("filterable").asBoolean()).isTrue();
        assertThat(fat.path("matchRelevant").asBoolean()).isTrue();
        JsonNode variety = milkRu.path("attributeDefs").get(1);
        assertThat(variety.path("name").asString()).isEqualTo("Сорт");
        assertThat(variety.path("type").asString()).isEqualTo("ENUM");
        assertThat(variety.path("unit").isNull()).isTrue();
        assertThat(variety.path("options").get(0).path("label").asString()).isEqualTo("Черри");
        assertThat(variety.path("options").get(0).path("value").asString()).isEqualTo("cherry");
        assertThat(byId(ru, root).path("parentId").isNull()).isTrue();
        assertThat(byId(ru, root).path("attributeDefs")).isEmpty();

        JsonNode kk = read(user.get("/api/reference/categories", "kk").andExpect(status().isOk()));
        JsonNode milkKk = byId(kk, milk);
        assertThat(milkKk.path("name").asString()).isEqualTo("Сүт");
        assertThat(milkKk.path("attributeDefs").get(0).path("name").asString()).isEqualTo("Майлылығы");
        assertThat(milkKk.path("attributeDefs").get(1).path("name").asString()).isEqualTo("Сорт (қаз)");
        assertThat(milkKk.path("attributeDefs").get(1).path("options").get(0).path("label").asString()).isEqualTo("Шие");
        // no translation: Russian
        assertThat(milkKk.path("attributeDefs").get(1).path("options").get(1).path("label").asString()).isEqualTo("Розовые");
    }

    @Test
    @DisplayName("categories: ordered by sort_order, then by name")
    void categoriesAreOrdered() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID second = insertCategory(null, "ref-o2-" + tag, "Яблоки", null, 910_020, "[]", false);
        UUID firstByName = insertCategory(null, "ref-o1a-" + tag, "Бананы", null, 910_010, "[]", false);
        UUID firstByNameToo = insertCategory(null, "ref-o1b-" + tag, "Яйца", null, 910_010, "[]", false);
        UUID last = insertCategory(null, "ref-o3-" + tag, "Абрикосы", null, 910_030, "[]", false);
        ApiClientHolder user = new ApiClientHolder(registerAndLogin("ref-order"));

        List<String> ids = ids(read(user.get("/api/reference/categories", null).andExpect(status().isOk())));

        assertThat(ids.stream().filter(List.of(second, firstByName, firstByNameToo, last).stream()
                .map(UUID::toString).toList()::contains).toList())
                .containsExactly(firstByName.toString(), firstByNameToo.toString(), second.toString(), last.toString());
    }

    @Test
    @DisplayName("units: every unit and package kind with a label in both languages and toBase as a decimal string")
    void unitsAndPackKinds() throws Exception {
        ApiClientHolder user = new ApiClientHolder(registerAndLogin("ref-units"));

        JsonNode ru = read(user.get("/api/reference/units", null).andExpect(status().isOk()));
        assertThat(ru.path("units")).hasSize(MeasureUnit.values().length);
        assertThat(ru.path("packKinds")).hasSize(PackKind.values().length);
        JsonNode ml = ru.path("units").get(1);
        assertThat(ml.path("code").asString()).isEqualTo("ML");
        assertThat(ml.path("label").asString()).isEqualTo("Миллилитр");
        assertThat(ml.path("shortLabel").asString()).isEqualTo("мл");
        assertThat(ml.path("dimension").asString()).isEqualTo("VOLUME");
        assertThat(ml.path("toBase").isString()).isTrue();
        assertThat(ml.path("toBase").asString()).isEqualTo("0.001");
        assertThat(ru.path("units").get(3).path("toBase").asString()).isEqualTo("0.001");
        assertThat(ru.path("units").get(0).path("toBase").asString()).isEqualTo("1");
        assertThat(ru.path("units").get(5).path("dimension").asString()).isEqualTo("COUNT");
        assertThat(ru.path("units").get(5).path("toBase").asString()).isEqualTo("1");
        assertThat(ru.path("packKinds").get(0).path("code").asString()).isEqualTo("PIECE");
        assertThat(ru.path("packKinds").get(0).path("label").asString()).isEqualTo("Штучно");

        JsonNode kk = read(user.get("/api/reference/units", "kk").andExpect(status().isOk()));
        assertThat(kk.path("units").get(4).path("label").asString()).isEqualTo("Дана");
        assertThat(kk.path("packKinds").get(2).path("label").asString()).isEqualTo("Қорап");
    }

    @Test
    @DisplayName("every unit and package kind has a label and a short label in both bundles")
    void labelsExistInBothBundles() throws IOException {
        for (String file : List.of("messages_ru.properties", "messages_kk.properties")) {
            Properties bundle = new Properties();
            try (InputStream in = new ClassPathResource(file).getInputStream()) {
                bundle.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            }
            for (MeasureUnit unit : MeasureUnit.values()) {
                assertThat(bundle).as(file + " " + unit).containsKeys("REFERENCE.unit." + unit,
                        "REFERENCE.unit." + unit + ".short");
            }
            for (PackKind kind : PackKind.values()) {
                assertThat(bundle).as(file + " " + kind).containsKey("REFERENCE.packKind." + kind);
            }
        }
    }

    @Test
    @DisplayName("delivery zones: name and description in the language, archived left out, ordered")
    void deliveryZones() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UUID later = insertDeliveryZone("Ref Б " + tag, "Ref Б kk " + tag, "Описание", "Сипаттама", 930_020, false);
        UUID earlier = insertDeliveryZone("Ref А " + tag, null, null, null, 930_010, false);
        UUID archived = insertDeliveryZone("Ref В " + tag, null, null, null, 930_005, true);
        ApiClientHolder user = new ApiClientHolder(registerAndLogin("ref-zones"));

        JsonNode ru = read(user.get("/api/reference/delivery-zones", null).andExpect(status().isOk()));
        assertThat(ids(ru)).contains(later.toString(), earlier.toString()).doesNotContain(archived.toString());
        assertThat(ids(ru).indexOf(earlier.toString())).isLessThan(ids(ru).indexOf(later.toString()));
        JsonNode laterRu = byId(ru, later);
        assertThat(laterRu.path("city").asString()).isEqualTo("ALMATY");
        assertThat(laterRu.path("name").asString()).isEqualTo("Ref Б " + tag);
        assertThat(laterRu.path("description").asString()).isEqualTo("Описание");
        assertThat(laterRu.path("sortOrder").asInt()).isEqualTo(930_020);
        assertThat(byId(ru, earlier).path("description").isNull()).isTrue();

        JsonNode kk = read(user.get("/api/reference/delivery-zones", "kk").andExpect(status().isOk()));
        assertThat(byId(kk, later).path("name").asString()).isEqualTo("Ref Б kk " + tag);
        assertThat(byId(kk, later).path("description").asString()).isEqualTo("Сипаттама");
        // no translation: Russian
        assertThat(byId(kk, earlier).path("name").asString()).isEqualTo("Ref А " + tag);
    }

    @Test
    @DisplayName("ETag: strong, per language; If-None-Match with it gives 304 without a body; Vary on both")
    void etagAndNotModified() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        insertCategory(null, "ref-etag-" + tag, "Овощи " + tag, "Көкөністер " + tag, 940_010, "[]", false);
        ApiClientHolder user = new ApiClientHolder(registerAndLogin("ref-etag"));

        for (String path : List.of("/api/reference/categories", "/api/reference/units", "/api/reference/delivery-zones")) {
            MockHttpServletResponse first = user.get(path, "ru").andExpect(status().isOk()).andReturn().getResponse();
            String etag = first.getHeader(HttpHeaders.ETAG);
            assertThat(etag).as(path).matches("\"[0-9a-f]+\"");
            assertThat(first.getHeaders(HttpHeaders.VARY)).as(path).contains("Accept-Language");

            MockHttpServletResponse again = user.get(path, "ru", etag).andExpect(status().isNotModified())
                    .andReturn().getResponse();
            assertThat(again.getContentAsString()).as(path).isEmpty();
            assertThat(again.getHeader(HttpHeaders.ETAG)).as(path).isEqualTo(etag);
            assertThat(again.getHeaders(HttpHeaders.VARY)).as(path).contains("Accept-Language");
            assertThat(again.getHeader("X-Request-Id")).as(path).isNotBlank();

            // an old tag gets the whole answer
            user.get(path, "ru", "\"stale\"").andExpect(status().isOk());
        }

        String ru = user.get("/api/reference/categories", "ru").andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        String kk = user.get("/api/reference/categories", "kk").andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(kk).isNotEqualTo(ru);
        // the tag of another language is not a match
        user.get("/api/reference/categories", "kk", ru).andExpect(status().isOk());
        // a changed dictionary changes the tag
        insertCategory(null, "ref-etag2-" + tag, "Фрукты " + tag, null, 940_020, "[]", false);
        user.get("/api/reference/categories", "ru", ru).andExpect(status().isOk());
    }

    @Test
    @DisplayName("without a session every reference endpoint answers 401, even with If-None-Match")
    void signedInUsersOnly() throws Exception {
        for (String path : List.of("/api/reference/categories", "/api/reference/units", "/api/reference/delivery-zones")) {
            newClient().get(path).andExpect(status().isUnauthorized());
            newClient().withHeader(HttpHeaders.IF_NONE_MATCH, "*").get(path).andExpect(status().isUnauthorized());
        }
    }

    /** A signed-in client that can set the language and a tag per request. */
    private record ApiClientHolder(TestUser user) {

        ResultActions get(String path, String language) throws Exception {
            return get(path, language, null);
        }

        ResultActions get(String path, String language, String ifNoneMatch) throws Exception {
            user.client().withoutHeader(HttpHeaders.ACCEPT_LANGUAGE).withoutHeader(HttpHeaders.IF_NONE_MATCH);
            if (language != null) {
                user.client().withHeader(HttpHeaders.ACCEPT_LANGUAGE, language);
            }
            if (ifNoneMatch != null) {
                user.client().withHeader(HttpHeaders.IF_NONE_MATCH, ifNoneMatch);
            }
            return user.client().get(path);
        }
    }
}
