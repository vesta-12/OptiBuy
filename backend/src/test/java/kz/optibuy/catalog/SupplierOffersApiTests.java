package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;

/**
 * The offers in the supplier cabinet (M-03; F-SUP-04, F-SUP-05; S-02, S-03). Categories, products and the verification of
 * a supplier have no API yet, so they are seeded by SQL; the database is shared by all tests, so every test makes its
 * own organizations and categories.
 */
class SupplierOffersApiTests extends IntegrationTestSupport {

    private TestUser owner;
    private UUID org;
    private UUID category;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("offers-owner");
        org = createOrganization(owner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
        category = insertCategory(null, "c-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
    }

    // ------------------------------------------------------------------------------------------------ create

    @Test
    void createWithAKnownPriceIsADraftWithDates() throws Exception {
        create(offer("Молоко 3,2 %", category, "9600.00", "PACK", "CONFIRMED")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.title").value("Молоко 3,2 %"))
                .andExpect(jsonPath("$.categoryId").value(category.toString()))
                .andExpect(jsonPath("$.productId").value(nullValue()))
                .andExpect(jsonPath("$.match").value(nullValue()))
                .andExpect(jsonPath("$.matchReview").value("AUTO"))
                .andExpect(jsonPath("$.price.amount.amount").value("9600.00"))
                .andExpect(jsonPath("$.price.amount.currency").value("KZT"))
                .andExpect(jsonPath("$.price.per").value("PACK"))
                .andExpect(jsonPath("$.unitPrice.amount.amount").value("800.00"))
                .andExpect(jsonPath("$.unitPrice.per").value("L"))
                .andExpect(jsonPath("$.priceStatus").value("CONFIRMED_BY_SUPPLIER"))
                .andExpect(jsonPath("$.priceUpdatedAt").isNotEmpty())
                .andExpect(jsonPath("$.availability").value("CONFIRMED"))
                .andExpect(jsonPath("$.availabilityUpdatedAt").isNotEmpty())
                .andExpect(jsonPath("$.pack.label").value("Ящик 12 × 1 л"))
                .andExpect(jsonPath("$.source.kind").value("SUPPLIER"))
                .andExpect(jsonPath("$.isDemo").value(false))
                .andExpect(jsonPath("$.missingDocuments", hasSize(0)))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void createWithAnUnknownPriceHasNoPriceAndNoDates() throws Exception {
        String id = id(create(offer("Помидоры", category, null, "PACK", "UNKNOWN")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.price.amount").value(nullValue()))
                .andExpect(jsonPath("$.price.per").value("PACK"))
                .andExpect(jsonPath("$.unitPrice").value(nullValue()))
                .andExpect(jsonPath("$.priceStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.priceUpdatedAt").value(nullValue()))
                .andExpect(jsonPath("$.availabilityUpdatedAt").value(nullValue())));

        Map<String, Object> row = jdbc.queryForMap("select price_amount, price_currency, price_status, visibility, source_kind, "
                + "status from offer where id = ?::uuid", id);
        assertThat(row.get("price_amount")).isNull();
        assertThat(row.get("price_currency")).isNull();
        assertThat(row.get("price_status")).isEqualTo("UNKNOWN");
        assertThat(row.get("visibility")).isEqualTo("PUBLIC");
        assertThat(row.get("source_kind")).isEqualTo("SUPPLIER");
    }

    @Test
    void thePriceIsStoredAsSent() throws Exception {
        // a price per box stays a price per box, and a price per litre stays a price per litre
        String box = id(create(offer("Ящик", category, "9600.00", "PACK", "UNKNOWN")).andExpect(status().isCreated()));
        String litre = id(create(offer("Литр", category, "800.00", "L", "UNKNOWN")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.price.per").value("L"))
                .andExpect(jsonPath("$.price.amount.amount").value("800.00"))
                .andExpect(jsonPath("$.unitPrice.amount.amount").value("800.00"))
                .andExpect(jsonPath("$.unitPrice.per").value("L")));

        assertThat(jdbc.queryForObject("select price_per || ':' || price_amount from offer where id = ?::uuid", String.class, box))
                .isEqualTo("PACK:9600.0000");
        assertThat(jdbc.queryForObject("select price_per || ':' || price_amount from offer where id = ?::uuid", String.class, litre))
                .isEqualTo("L:800.0000");
    }

    @Test
    void createRejectsWhatCannotBeStored() throws Exception {
        create(offer("Ноль", category, "0.00", "PACK", "UNKNOWN")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("price.amount"));
        // a price per kilogram for a pack of litres does not convert
        create(offer("Кг", category, "100.00", "KG", "UNKNOWN")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("price.per"));
        create(offer("   ", category, "100.00", "PACK", "UNKNOWN")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        Map<String, Object> noInner = offer("Пусто", category, "100.00", "PACK", "UNKNOWN");
        noInner.put("pack", Map.of("kind", "CRATE", "innerCount", 0, "content", Map.of("value", "1", "unit", "L")));
        create(noInner).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("pack.innerCount"));
        Map<String, Object> noContent = offer("Пусто", category, "100.00", "PACK", "UNKNOWN");
        noContent.put("pack", Map.of("kind", "CRATE", "innerCount", 1, "content", Map.of("value", "0", "unit", "L")));
        create(noContent).andExpect(status().isBadRequest());
        Map<String, Object> badAvailability = offer("Плохо", category, "100.00", "PACK", "SOMETIMES");
        create(badAvailability).andExpect(status().isBadRequest());

        UUID archived = insertCategory(null, "c-" + UUID.randomUUID(), "Архив " + UUID.randomUUID(), null, 0, "[]", true);
        create(offer("В архивной", archived, "100.00", "PACK", "UNKNOWN")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        create(offer("Нет категории", UUID.randomUUID(), "100.00", "PACK", "UNKNOWN")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        Map<String, Object> noSuchProduct = offer("Нет товара", category, "100.00", "PACK", "UNKNOWN");
        noSuchProduct.put("productId", UUID.randomUUID());
        create(noSuchProduct).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("productId"));
        Map<String, Object> twice = offer("Дубль", category, "100.00", "PACK", "UNKNOWN");
        twice.put("attributes", List.of(Map.of("key", "fat", "value", "3.2"), Map.of("key", "fat", "value", "2.5")));
        create(twice).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("attributes[1].key"));
        assertThat(count("title in ('Ноль', 'Кг', 'Пусто', 'Плохо', 'Дубль', 'В архивной')")).isZero();
    }

    @Test
    void anUnreviewedProductOfAnotherSupplierCannotBeBoundButOwnAndVerifiedCan() throws Exception {
        UUID otherSupplier = insertSupplier();
        UUID foreign = insertProduct("UNREVIEWED", otherSupplier, false);
        Map<String, Object> toForeign = offer("Чужой товар", category, "100.00", "PACK", "UNKNOWN");
        toForeign.put("productId", foreign);
        create(toForeign).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRODUCT_NOT_REVIEWED"));
        assertThat(count("title = 'Чужой товар'")).isZero();

        // a product that this supplier created itself, not yet checked
        owner.client().get(url("")).andExpect(status().isOk());
        UUID mine = jdbc.queryForObject("select id from supplier where organization_id = ?", UUID.class, org);
        UUID own = insertProduct("UNREVIEWED", mine, false);
        Map<String, Object> toOwn = offer("Свой товар", category, "100.00", "PACK", "UNKNOWN");
        toOwn.put("productId", own);
        create(toOwn).andExpect(status().isCreated())
                .andExpect(jsonPath("$.productId").value(own.toString()))
                .andExpect(jsonPath("$.match.status").value("EXACT"))
                .andExpect(jsonPath("$.match.differences", hasSize(0)))
                .andExpect(jsonPath("$.matchReview").value("AUTO"));

        Map<String, Object> toVerified = offer("Проверенный товар", category, "100.00", "PACK", "UNKNOWN");
        toVerified.put("productId", insertProduct("VERIFIED", null, false));
        create(toVerified).andExpect(status().isCreated()).andExpect(jsonPath("$.match.status").value("EXACT"));

        Map<String, Object> toArchived = offer("Архивный товар", category, "100.00", "PACK", "UNKNOWN");
        toArchived.put("productId", insertProduct("VERIFIED", null, true));
        create(toArchived).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("productId"));
    }

    @Test
    void patchRefusesAnUnreviewedProductOfAnotherSupplierToo() throws Exception {
        String offerId = id(create(offer("Молоко", category, "100.00", "PACK", "UNKNOWN")));
        UUID foreign = insertProduct("UNREVIEWED", insertSupplier(), false);

        patch(offerId, Map.of("productId", foreign, "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_REVIEWED"));
        assertThat(jdbc.queryForObject("select product_id from offer where id = ?::uuid", UUID.class, offerId)).isNull();
    }

    // ------------------------------------------------------------------------------------------------ patch

    @Test
    void thePriceAndTheAvailabilityHaveTheirOwnDates() throws Exception {
        String offerId = id(create(offer("Молоко", category, "9600.00", "PACK", "CONFIRMED")));
        jdbc.update("update offer set price_updated_at = '2020-01-01T00:00:00Z', availability_updated_at = '2020-01-01T00:00:00Z' "
                + "where id = ?::uuid", offerId);

        // words do not move a date
        patch(offerId, Map.of("title", "Молоко 3,2 %", "brand", "Алма", "sku", "ML-1",
                "attributes", List.of(Map.of("key", "fat", "value", "3.2")), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Молоко 3,2 %"))
                .andExpect(jsonPath("$.brand").value("Алма"))
                // D-32: the article is made once at creation; a "sku" in the request is ignored
                .andExpect(jsonPath("$.sku").value("MOLOKO-1L-X12"))
                .andExpect(jsonPath("$.attributes[0].key").value("fat"))
                .andExpect(jsonPath("$.priceUpdatedAt").value("2020-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.availabilityUpdatedAt").value("2020-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.version").value(1));

        // a price moves its own date only
        patch(offerId, Map.of("price", price("9900.00", "PACK"), "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.price.amount.amount").value("9900.00"))
                .andExpect(jsonPath("$.unitPrice.amount.amount").value("825.00"))
                .andExpect(jsonPath("$.priceStatus").value("CONFIRMED_BY_SUPPLIER"))
                .andExpect(jsonPath("$.availabilityUpdatedAt").value("2020-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.version").value(2));
        assertThat(priceUpdatedAt(offerId)).isNotEqualTo("2020-01-01");
        assertThat(availabilityUpdatedAt(offerId)).isEqualTo("2020-01-01");

        // the same price again is no change
        jdbc.update("update offer set price_updated_at = '2020-01-01T00:00:00Z' where id = ?::uuid", offerId);
        patch(offerId, Map.of("price", price("9900.00", "PACK"), "version", 2)).andExpect(status().isOk());
        assertThat(priceUpdatedAt(offerId)).isEqualTo("2020-01-01");

        // a pack moves the date of the price
        patch(offerId, Map.of("pack", Map.of("kind", "CRATE", "innerCount", 6, "content", Map.of("value", "1", "unit", "L")),
                "version", 2)).andExpect(status().isOk()).andExpect(jsonPath("$.pack.innerCount").value(6))
                .andExpect(jsonPath("$.pack.label").value("Ящик 6 × 1 л"));
        assertThat(priceUpdatedAt(offerId)).isNotEqualTo("2020-01-01");

        // an availability moves its own date only
        jdbc.update("update offer set price_updated_at = '2020-01-01T00:00:00Z' where id = ?::uuid", offerId);
        patch(offerId, Map.of("availability", "ABSENT", "version", 3)).andExpect(status().isOk())
                .andExpect(jsonPath("$.availability").value("ABSENT"));
        assertThat(availabilityUpdatedAt(offerId)).isNotEqualTo("2020-01-01");
        assertThat(priceUpdatedAt(offerId)).isEqualTo("2020-01-01");
    }

    @Test
    void aPriceThatBecomesUnknownLosesItsDateAndAFieldCanBeCleared() throws Exception {
        UUID product = insertProduct("VERIFIED", null, false);
        Map<String, Object> input = offer("Молоко", category, "9600.00", "PACK", "CONFIRMED");
        input.put("sku", "ML-1");
        input.put("productId", product);
        String offerId = id(create(input));

        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("price", price(null, "PACK"));
        clear.put("sku", null);
        clear.put("productId", null);
        clear.put("version", 0);
        patch(offerId, clear).andExpect(status().isOk())
                .andExpect(jsonPath("$.price.amount").value(nullValue()))
                .andExpect(jsonPath("$.priceStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.priceUpdatedAt").value(nullValue()))
                .andExpect(jsonPath("$.unitPrice").value(nullValue()))
                .andExpect(jsonPath("$.sku").value("MOLOKO-1L-X12"))
                .andExpect(jsonPath("$.productId").value(nullValue()))
                .andExpect(jsonPath("$.match").value(nullValue()));
    }

    @Test
    void aStaleVersionIsAConflictAndNothingChanges() throws Exception {
        String offerId = id(create(offer("Молоко", category, "100.00", "PACK", "UNKNOWN")));

        patch(offerId, Map.of("title", "Новое", "version", 5)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        patch(offerId, Map.of("title", "Новое", "version", 0)).andExpect(status().isOk());
        patch(offerId, Map.of("title", "Ещё новее", "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        assertThat(jdbc.queryForObject("select title from offer where id = ?::uuid", String.class, offerId)).isEqualTo("Новое");
    }

    @Test
    void anArchivedOfferCannotBeChangedAndAPublishedOneStaysPublished() throws Exception {
        verify();
        String published = id(create(offer("Молоко", category, "100.00", "PACK", "UNKNOWN")));
        post("publish", Map.of("offerIds", List.of(published))).andExpect(status().isOk())
                .andExpect(jsonPath("$.published[0]").value(published));
        patch(published, Map.of("title", "Молоко новое", "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        String archived = id(create(offer("Архив", category, "100.00", "PACK", "UNKNOWN")));
        post("archive", Map.of("offerIds", List.of(archived))).andExpect(status().isOk());
        patch(archived, Map.of("title", "Нельзя", "version", 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        assertThat(jdbc.queryForObject("select title from offer where id = ?::uuid", String.class, archived)).isEqualTo("Архив");
    }

    @Test
    void patchRejectsWhatCannotBeStored() throws Exception {
        String offerId = id(create(offer("Молоко", category, "9600.00", "PACK", "UNKNOWN")));

        patch(offerId, Map.of("title", "  ", "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
        patch(offerId, Map.of("price", price("100.00", "KG"), "version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("price.per"));
        // the price that stays per litre must still fit a new pack
        patch(offerId, Map.of("price", price("100.00", "L"), "version", 0)).andExpect(status().isOk());
        patch(offerId, Map.of("pack", Map.of("kind", "BAG", "innerCount", 1, "content", Map.of("value", "5", "unit", "KG")),
                "version", 1)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("price.per"));
        Map<String, Object> badId = new LinkedHashMap<>();
        badId.put("categoryId", "not-an-id");
        badId.put("version", 1);
        patch(offerId, badId).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        patch(offerId, Map.of("title", "Без версии")).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------------------------------------ publish

    @Test
    void anUnverifiedSupplierPublishesNothingAndAVerifiedOneDoes() throws Exception {
        String offerId = id(create(offer("Молоко", category, "9600.00", "PACK", "CONFIRMED")));

        post("publish", Map.of("offerIds", List.of(offerId))).andExpect(status().isOk())
                .andExpect(jsonPath("$.published", hasSize(0)))
                .andExpect(jsonPath("$.rejected[0].offerId").value(offerId))
                .andExpect(jsonPath("$.rejected[0].code").value("NOT_VERIFIED"));
        assertThat(statusOf(offerId)).isEqualTo("DRAFT");

        verify();
        post("publish", Map.of("offerIds", List.of(offerId))).andExpect(status().isOk())
                .andExpect(jsonPath("$.published", contains(offerId)))
                .andExpect(jsonPath("$.rejected", hasSize(0)));
        assertThat(statusOf(offerId)).isEqualTo("PUBLISHED");
        // again: it stays published and is still in the answer
        post("publish", Map.of("offerIds", List.of(offerId))).andExpect(jsonPath("$.published", contains(offerId)));
    }

    @Test
    void publishSaysWhyAnOfferCannotBePublishedAndAnUnknownPriceDoesNotBlock() throws Exception {
        verify();
        String ok = id(create(offer("Молоко", category, "9600.00", "PACK", "CONFIRMED")));
        String unknownPrice = id(create(offer("Помидоры", category, null, "PACK", "UNKNOWN")));
        String noCategory = id(create(offer("Без категории", null, "100.00", "PACK", "UNKNOWN")));
        String badBasis = id(create(offer("Не та единица", category, "100.00", "PACK", "UNKNOWN")));
        // data that came another way: a price per kilogram for a pack of litres
        jdbc.update("update offer set price_per = 'KG' where id = ?::uuid", badBasis);
        String archived = id(create(offer("Архив", category, "100.00", "PACK", "UNKNOWN")));
        post("archive", Map.of("offerIds", List.of(archived))).andExpect(status().isOk());

        String body = body(post("publish", Map.of("offerIds", List.of(ok, unknownPrice, noCategory, badBasis, archived))));
        assertThat(JsonPath.<List<String>>read(body, "$.published")).containsExactly(ok, unknownPrice);
        assertThat(JsonPath.<List<String>>read(body, "$.rejected[*].offerId")).containsExactly(noCategory, badBasis, archived);
        assertThat(JsonPath.<List<String>>read(body, "$.rejected[*].code"))
                .containsExactly("CATEGORY_REQUIRED", "PRICE_BASIS_MISSING", "ARCHIVED");
        assertThat(statusOf(unknownPrice)).isEqualTo("PUBLISHED");
        assertThat(statusOf(noCategory)).isEqualTo("DRAFT");
        assertThat(statusOf(badBasis)).isEqualTo("DRAFT");
        assertThat(statusOf(archived)).isEqualTo("ARCHIVED");
    }

    @Test
    void anEmptyOrOversizedListOfIdsIsRefused() throws Exception {
        post("publish", Map.of("offerIds", List.of())).andExpect(status().isBadRequest());
        post("archive", Map.of("offerIds", java.util.stream.IntStream.range(0, 501).mapToObj(i -> UUID.randomUUID()).toList()))
                .andExpect(status().isBadRequest());
        post("confirm-actuality", Map.of("offerIds", List.of())).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------------------------------------ archive, confirm

    @Test
    void archiveIsIdempotent() throws Exception {
        String first = id(create(offer("Один", category, "100.00", "PACK", "UNKNOWN")));
        String second = id(create(offer("Два", category, "100.00", "PACK", "UNKNOWN")));
        UUID missing = UUID.randomUUID();

        post("archive", Map.of("offerIds", List.of(first, second, missing))).andExpect(status().isOk())
                .andExpect(jsonPath("$.archived", contains(first, second)));
        long version = jdbc.queryForObject("select version from offer where id = ?::uuid", Long.class, first);
        post("archive", Map.of("offerIds", List.of(first))).andExpect(status().isOk())
                .andExpect(jsonPath("$.archived", contains(first)));
        assertThat(jdbc.queryForObject("select version from offer where id = ?::uuid", Long.class, first)).isEqualTo(version);
        assertThat(statusOf(first)).isEqualTo("ARCHIVED");
    }

    @Test
    void confirmActualityMovesTheDatesAndNotTheValues() throws Exception {
        String offerId = id(create(offer("Молоко", category, "9600.00", "PACK", "CONFIRMED")));
        jdbc.update("update offer set price_updated_at = '2020-01-01T00:00:00Z', availability_updated_at = '2020-01-01T00:00:00Z', "
                + "price_status = 'NEEDS_UPDATE' where id = ?::uuid", offerId);
        Map<String, Object> before = jdbc.queryForMap("select title, sku, brand, price_amount, price_per, pack_inner_count, "
                + "availability, price_valid_until, status from offer where id = ?::uuid", offerId);

        post("confirm-actuality", Map.of("offerIds", List.of(offerId))).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed", contains(offerId)));

        assertThat(priceUpdatedAt(offerId)).isNotEqualTo("2020-01-01");
        assertThat(availabilityUpdatedAt(offerId)).isNotEqualTo("2020-01-01");
        assertThat(jdbc.queryForObject("select price_status from offer where id = ?::uuid", String.class, offerId))
                .isEqualTo("CONFIRMED_BY_SUPPLIER");
        Map<String, Object> after = jdbc.queryForMap("select title, sku, brand, price_amount, price_per, pack_inner_count, "
                + "availability, price_valid_until, status from offer where id = ?::uuid", offerId);
        assertThat(after).isEqualTo(before);
    }

    @Test
    void aPriceTermIsACalendarDateAndNeverShiftsWithTheTimeZone() throws Exception {
        java.util.TimeZone before = java.util.TimeZone.getDefault();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Almaty"));
        try {
            String offerId = id(create(offer("Молоко", category, "9600.00", "PACK", "CONFIRMED")));
            jdbc.update("update offer set price_valid_until = date '2031-03-15' where id = ?::uuid", offerId);
            get(offerId).andExpect(jsonPath("$.priceValidUntil").value("2031-03-15"));

            post("confirm-actuality", Map.of("offerIds", List.of(offerId), "priceValidUntil", "2031-03-16"))
                    .andExpect(status().isOk());
            assertThat(jdbc.queryForObject("select price_valid_until::text from offer where id = ?::uuid", String.class, offerId))
                    .isEqualTo("2031-03-16");
        } finally {
            java.util.TimeZone.setDefault(before);
        }
    }

    @Test
    void confirmActualityCanSetTheAvailabilityAndTheTermAndSkipsArchivedAndUnknown() throws Exception {
        String offerId = id(create(offer("Молоко", category, "9600.00", "PACK", "UNKNOWN")));
        String unknown = id(create(offer("Помидоры", category, null, "PACK", "UNKNOWN")));
        String archived = id(create(offer("Архив", category, "100.00", "PACK", "UNKNOWN")));
        post("archive", Map.of("offerIds", List.of(archived))).andExpect(status().isOk());
        String term = LocalDate.now().plusDays(30).toString();

        post("confirm-actuality", Map.of("offerIds", List.of(offerId, unknown, archived), "availability", "CONFIRMED",
                "priceValidUntil", term)).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed", contains(offerId, unknown)));

        get(offerId).andExpect(jsonPath("$.availability").value("CONFIRMED"))
                .andExpect(jsonPath("$.availabilityUpdatedAt").isNotEmpty())
                .andExpect(jsonPath("$.priceValidUntil").value(term));
        // an unknown price has no date to confirm
        get(unknown).andExpect(jsonPath("$.priceUpdatedAt").value(nullValue()))
                .andExpect(jsonPath("$.priceStatus").value("UNKNOWN"));
    }

    // ------------------------------------------------------------------------------------------------ list

    @Test
    void theListFiltersAndSorts() throws Exception {
        UUID other = insertCategory(null, "c-" + UUID.randomUUID(), "Другая " + UUID.randomUUID(), null, 0, "[]", false);
        String token = UUID.randomUUID().toString().substring(0, 8);
        String milk = id(create(offer("Молоко " + token, category, "9600.00", "PACK", "CONFIRMED")));
        String tomato = id(create(offer("Помидоры " + token, other, null, "PACK", "UNKNOWN")));
        String flour = id(create(offer("Мука " + token, category, "16500.00", "PACK", "CONFIRMED")));
        jdbc.update("update offer set price_valid_until = '2020-01-01', price_updated_at = '2020-01-01T00:00:00Z' where id = ?::uuid", flour);
        jdbc.update("update offer set product_id = ?, match_status = 'EXACT' where id = ?::uuid", insertProduct("VERIFIED", null, false), milk);
        post("archive", Map.of("offerIds", List.of(tomato))).andExpect(status().isOk());
        String q = "?q=" + token;

        list(q + "&sort=title,asc").andExpect(jsonPath("$.items[*].id", contains(milk, flour, tomato)))
                .andExpect(jsonPath("$.totalElements").value(3));
        list(q + "&sort=title,desc").andExpect(jsonPath("$.items[*].id", contains(tomato, flour, milk)));
        list(q + "&sort=status,asc").andExpect(jsonPath("$.items[0].id").value(tomato));
        list(q + "&sort=priceUpdatedAt,asc").andExpect(jsonPath("$.items[0].id").value(flour));
        list("?q=moloko-" + token.toUpperCase()).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(milk));
        list(q + "&status=ARCHIVED").andExpect(jsonPath("$.items[*].id", contains(tomato)));
        list(q + "&status=DRAFT&sort=title").andExpect(jsonPath("$.items[*].id", contains(milk, flour)));
        list(q + "&categoryId=" + other).andExpect(jsonPath("$.items[*].id", contains(tomato)));
        list(q + "&needsUpdate=true").andExpect(jsonPath("$.items[*].id", contains(flour)))
                .andExpect(jsonPath("$.items[0].priceStatus").value("NEEDS_UPDATE"));
        list(q + "&unmatched=true&sort=title").andExpect(jsonPath("$.items[*].id", contains(flour, tomato)));
        list(q + "&size=2&page=1&sort=title").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totalPages").value(2));
        // a wildcard is a letter, not a pattern
        list("?q=%25").andExpect(jsonPath("$.items", hasSize(0)));
        list("?sort=price").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
        list("?status=BOGUS").andExpect(status().isBadRequest());
    }

    @Test
    void aListOfNothingIsEmptyAndNeedsUpdateAlsoSeesTheMark() throws Exception {
        list("").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.totalElements").value(0));
        String marked = id(create(offer("Помечено", category, "100.00", "PACK", "UNKNOWN")));
        jdbc.update("update offer set price_status = 'NEEDS_UPDATE' where id = ?::uuid", marked);
        list("?needsUpdate=true").andExpect(jsonPath("$.items[*].id", contains(marked)))
                .andExpect(jsonPath("$.items[0].priceStatus").value("NEEDS_UPDATE"));
    }

    @Test
    void theTextOfPackAndAttributesFollowsTheLanguage() throws Exception {
        UUID withDefs = insertCategory(null, "c-" + UUID.randomUUID(), "С характеристиками " + UUID.randomUUID(), null, 0,
                "[{\"key\":\"fat_percent\",\"name\":{\"ru\":\"Жирность\",\"kk\":\"Майлылығы\"},\"type\":\"NUMBER\",\"unit\":\"%\","
                        + "\"options\":null,\"filterable\":true,\"matchRelevant\":true}]", false);
        Map<String, Object> input = offer("Молоко", withDefs, "9600.00", "PACK", "CONFIRMED");
        input.put("attributes", List.of(Map.of("key", "fat_percent", "value", "3.2")));
        String offerId = id(create(input).andExpect(jsonPath("$.attributes[0].name").value("Жирность"))
                .andExpect(jsonPath("$.attributes[0].display").value("3,2 %")));

        owner.client().withHeader("Accept-Language", "kk").get(url("/" + offerId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.attributes[0].name").value("Майлылығы"))
                .andExpect(jsonPath("$.pack.label").value("Жәшік 12 × 1 л"));
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void anotherSupplierSeesNothingAndChangesNothing() throws Exception {
        String mine = id(create(offer("Мой", category, "100.00", "PACK", "CONFIRMED")));
        TestUser rival = registerAndLogin("offers-rival");
        UUID rivalOrg = createOrganization(rival, "Конкурент " + UUID.randomUUID(), "SUPPLIER");
        jdbc.update("update supplier set verification_status = 'VERIFIED', published_at = now() where organization_id = ?",
                profileOf(rival, rivalOrg));

        // through my organization: not a member, so not found
        String mineUrl = url("");
        for (ResultActions answer : List.of(rival.client().get(mineUrl), rival.client().get(mineUrl + "/" + mine),
                rival.client().post(mineUrl, offer("Чужой", category, "100.00", "PACK", "UNKNOWN")),
                rival.client().patch(mineUrl + "/" + mine, Map.of("title", "Взлом", "version", 0)),
                rival.client().post(mineUrl + "/publish", Map.of("offerIds", List.of(mine))),
                rival.client().post(mineUrl + "/archive", Map.of("offerIds", List.of(mine))),
                rival.client().post(mineUrl + "/confirm-actuality", Map.of("offerIds", List.of(mine))))) {
            answer.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }

        // through its own organization: my offer is not found, as a missing one
        String rivalUrl = "/api/organizations/" + rivalOrg + "/supplier/offers";
        String missing = body(rival.client().get(rivalUrl + "/" + UUID.randomUUID()));
        String foreign = body(rival.client().get(rivalUrl + "/" + mine));
        assertThat(foreign.replaceAll("\"(instance|requestId)\":\"[^\"]*\"", "")).isEqualTo(
                missing.replaceAll("\"(instance|requestId)\":\"[^\"]*\"", ""));
        rival.client().patch(rivalUrl + "/" + mine, Map.of("title", "Взлом", "version", 0)).andExpect(status().isNotFound());
        rival.client().get(rivalUrl).andExpect(jsonPath("$.items", hasSize(0)));
        rival.client().post(rivalUrl + "/publish", Map.of("offerIds", List.of(mine))).andExpect(status().isOk())
                .andExpect(jsonPath("$.published", hasSize(0)))
                .andExpect(jsonPath("$.rejected[0].offerId").value(mine))
                .andExpect(jsonPath("$.rejected[0].code").value("NOT_FOUND"));
        rival.client().post(rivalUrl + "/archive", Map.of("offerIds", List.of(mine))).andExpect(status().isOk())
                .andExpect(jsonPath("$.archived", hasSize(0)));
        rival.client().post(rivalUrl + "/confirm-actuality", Map.of("offerIds", List.of(mine))).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed", hasSize(0)));

        Map<String, Object> row = jdbc.queryForMap("select title, status, version from offer where id = ?::uuid", mine);
        assertThat(row.get("title")).isEqualTo("Мой");
        assertThat(row.get("status")).isEqualTo("DRAFT");
        assertThat(row.get("version")).isEqualTo(0L);
    }

    @Test
    void aCafeAndAStrangerGetNotFoundAndNoSessionGetsUnauthorized() throws Exception {
        TestUser cafeOwner = registerAndLogin("offers-cafe");
        UUID cafe = createOrganization(cafeOwner, "Кафе", "CAFE");
        // the cabinet of a supplier exists only for a supplier, whatever the role in the organization
        cafeOwner.client().get("/api/organizations/" + cafe + "/supplier/offers").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        cafeOwner.client().post("/api/organizations/" + cafe + "/supplier/offers",
                offer("Кафе", category, "100.00", "PACK", "UNKNOWN")).andExpect(status().isNotFound());
        assertThat(count("title = 'Кафе'")).isZero();

        newClient().get(url("")).andExpect(status().isUnauthorized());
        newClient().get(url("/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    }

    @Test
    void anAnalystReadsAndCannotChange() throws Exception {
        String offerId = id(create(offer("Молоко", category, "100.00", "PACK", "UNKNOWN")));
        TestUser analyst = registerAndLogin("offers-analyst");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        analyst.client().get(url("")).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)));
        analyst.client().get(url("/" + offerId)).andExpect(status().isOk());
        analyst.client().post(url(""), offer("Новое", category, "100.00", "PACK", "UNKNOWN")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        analyst.client().patch(url("/" + offerId), Map.of("title", "Правка", "version", 0)).andExpect(status().isForbidden());
        analyst.client().post(url("/publish"), Map.of("offerIds", List.of(offerId))).andExpect(status().isForbidden());
        analyst.client().post(url("/archive"), Map.of("offerIds", List.of(offerId))).andExpect(status().isForbidden());
        analyst.client().post(url("/confirm-actuality"), Map.of("offerIds", List.of(offerId))).andExpect(status().isForbidden());
        assertThat(count("title in ('Новое', 'Правка')")).isZero();
        assertThat(statusOf(offerId)).isEqualTo("DRAFT");
    }

    @Test
    void aPrivatePriceListOfACafeIsNotInTheCabinet() throws Exception {
        owner.client().get(url("")).andExpect(status().isOk());
        UUID mine = jdbc.queryForObject("select id from supplier where organization_id = ?", UUID.class, org);
        UUID cafe = createOrganization(registerAndLogin("offers-private-cafe"), "Кафе", "CAFE");
        UUID privateOffer = UUID.randomUUID();
        jdbc.update("insert into offer (id, supplier_id, title, pack_kind, pack_inner_count, pack_content_value, pack_content_unit, "
                + "price_per, status, visibility, private_for_organization_id, source_kind, created_at, updated_at, version) "
                + "values (?, ?, 'Личный прайс', 'BOX', 1, 1, 'L', 'PACK', 'PUBLISHED', 'PRIVATE', ?, 'CAFE_PRIVATE', now(), now(), 0)",
                privateOffer, mine, cafe);

        list("?q=" + "Личный").andExpect(jsonPath("$.items", hasSize(0)));
        get(privateOffer.toString()).andExpect(status().isNotFound());
        post("archive", Map.of("offerIds", List.of(privateOffer))).andExpect(jsonPath("$.archived", hasSize(0)));
        assertThat(statusOf(privateOffer.toString())).isEqualTo("PUBLISHED");
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private String url(String suffix) {
        return "/api/organizations/" + org + "/supplier/offers" + suffix;
    }

    private ResultActions create(Map<String, Object> body) throws Exception {
        return owner.client().post(url(""), body);
    }

    private ResultActions patch(String offerId, Map<String, Object> body) throws Exception {
        return owner.client().patch(url("/" + offerId), body);
    }

    private ResultActions post(String action, Map<String, Object> body) throws Exception {
        return owner.client().post(url("/" + action), body);
    }

    private ResultActions get(String offerId) throws Exception {
        return owner.client().get(url("/" + offerId));
    }

    // ------------------------------------------------------------------------------------------------ D-33 sale unit

    /** A bag of 25 kg priced per kg (or as given), optionally sold by weight. */
    private static Map<String, Object> bag(String per, Boolean byWeight, String step, String min) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", "Картофель мытый");
        body.put("pack", Map.of("kind", "BAG", "innerCount", 1, "content", Map.of("value", "25", "unit", "KG")));
        body.put("price", price("190.00", per));
        body.put("availability", "CONFIRMED");
        if (byWeight != null) {
            body.put("soldByWeight", byWeight);
        }
        if (step != null) {
            body.put("weightStep", step);
        }
        if (min != null) {
            body.put("weightMin", min);
        }
        return body;
    }

    @Test
    void anOfferIsSoldByPackByDefaultAndSaysWhatOnePackCosts() throws Exception {
        create(offer("Молоко 3,2 %", category, "9600.00", "PACK", "CONFIRMED")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.soldByWeight").value(false))
                .andExpect(jsonPath("$.weightStep").value(nullValue()))
                .andExpect(jsonPath("$.weightMin").value(nullValue()))
                .andExpect(jsonPath("$.saleUnit.kind").value("PACK"))
                .andExpect(jsonPath("$.saleUnit.label").value("12 × 1 л"))
                .andExpect(jsonPath("$.saleUnitPrice.amount").value("9600.00"));
        // a price per litre: one pack of 12 litres costs twelve times as much
        create(offer("Молоко 2,5 %", category, "800.00", "L", "CONFIRMED")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.saleUnit.kind").value("PACK"))
                .andExpect(jsonPath("$.saleUnitPrice.amount").value("9600.00"));
        create(offer("Молоко по запросу", category, null, "PACK", "UNKNOWN")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.saleUnitPrice").value(nullValue()));
    }

    @Test
    void anOfferSoldByWeightTakesTheDefaultStepAndMinimumFromTheContract() throws Exception {
        create(bag("KG", true, null, null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.soldByWeight").value(true))
                .andExpect(jsonPath("$.weightStep").value("0.1"))
                .andExpect(jsonPath("$.weightMin").value("0.1"))
                .andExpect(jsonPath("$.saleUnit.kind").value("WEIGHT"))
                .andExpect(jsonPath("$.saleUnit.unit").value("KG"))
                .andExpect(jsonPath("$.saleUnit.step").value("0.1"))
                .andExpect(jsonPath("$.saleUnit.min").value("0.1"))
                .andExpect(jsonPath("$.saleUnit.label").value("кг"))
                .andExpect(jsonPath("$.saleUnitPrice.amount").value("190.00"));
        create(bag("KG", true, "0.5", "2")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.weightStep").value("0.5")).andExpect(jsonPath("$.weightMin").value("2"))
                .andExpect(jsonPath("$.saleUnit.min").value("2"));
    }

    @Test
    void weightFieldsAreCheckedOnTheField() throws Exception {
        create(bag("PACK", true, null, null)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.errors[0].field").value("soldByWeight"));
        create(bag("KG", true, "0", null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("weightStep"));
        create(bag("KG", true, "0.0001", null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("weightStep"));
        create(bag("KG", true, "abc", null)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("weightStep"));
        create(bag("KG", true, "0.5", "0.2")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("weightMin"));
        assertThat(count("o.title = 'Картофель мытый'")).isZero();
    }

    @Test
    void weightCanBeSwitchedOnAndOffAndItsFieldsAreForgottenWhenOff() throws Exception {
        String id = id(create(bag("KG", null, null, null)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.saleUnit.kind").value("PACK")));

        patch(id, Map.of("soldByWeight", true, "weightStep", "0.5", "weightMin", "1", "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.saleUnit.kind").value("WEIGHT")).andExpect(jsonPath("$.saleUnit.step").value("0.5"))
                .andExpect(jsonPath("$.version").value(1));
        patch(id, Map.of("price", price("200.00", "PACK"), "version", 1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("soldByWeight"));
        patch(id, Map.of("soldByWeight", false, "version", 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.saleUnit.kind").value("PACK")).andExpect(jsonPath("$.weightStep").value(nullValue()))
                .andExpect(jsonPath("$.soldByWeight").value(false));
    }

    private ResultActions list(String query) throws Exception {
        return owner.client().get(url("") + query);
    }

    private static String id(ResultActions created) throws Exception {
        return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private static Map<String, Object> price(String amount, String per) {
        Map<String, Object> price = new LinkedHashMap<>();
        price.put("amount", amount == null ? null : Map.of("amount", amount, "currency", "KZT"));
        price.put("per", per);
        return price;
    }

    /** A crate of 12 × 1 L with the price as given; {@code category} and {@code amount} may be {@code null}. */
    private static Map<String, Object> offer(String title, UUID category, String amount, String per, String availability) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        if (category != null) {
            body.put("categoryId", category);
        }
        body.put("pack", Map.of("kind", "CRATE", "innerCount", 12, "content", Map.of("value", "1", "unit", "L")));
        body.put("price", price(amount, per));
        body.put("availability", availability);
        return body;
    }

    /** What the operator does by hand: the supplier is verified and its profile published. */
    private void verify() throws Exception {
        owner.client().get("/api/organizations/" + org + "/supplier/profile").andExpect(status().isOk());
        jdbc.update("update supplier set verification_status = 'VERIFIED', published_at = now() where organization_id = ?", org);
    }

    private UUID profileOf(TestUser user, UUID organization) throws Exception {
        user.client().get("/api/organizations/" + organization + "/supplier/profile").andExpect(status().isOk());
        return organization;
    }

    private UUID insertSupplier() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, source_kind, created_at, updated_at, version) "
                + "values (?, 'Другой поставщик', 'OPERATOR', now(), now(), 0)", id);
        return id;
    }

    private UUID insertProduct(String reviewStatus, UUID createdBySupplier, boolean archived) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, review_status, created_by_supplier_id, archived, "
                + "created_at, updated_at, version) values (?, ?, ?, 'L', ?, ?, ?, now(), now(), 0)",
                id, category, "Товар " + id, reviewStatus, createdBySupplier, archived);
        return id;
    }

    private int count(String condition) {
        return jdbc.queryForObject("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.organization_id = ? and "
                + condition, Integer.class, org);
    }

    private String statusOf(String offerId) {
        return jdbc.queryForObject("select status from offer where id = ?::uuid", String.class, offerId);
    }

    /** The day of the date, so that a test can tell the date it set from "now". */
    private String priceUpdatedAt(String offerId) {
        return jdbc.queryForObject("select to_char(price_updated_at at time zone 'UTC', 'YYYY-MM-DD') from offer where id = ?::uuid",
                String.class, offerId);
    }

    private String availabilityUpdatedAt(String offerId) {
        return jdbc.queryForObject("select to_char(availability_updated_at at time zone 'UTC', 'YYYY-MM-DD') from offer where id = ?::uuid",
                String.class, offerId);
    }
}
