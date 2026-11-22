package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.springframework.beans.factory.annotation.Autowired;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import kz.optibuy.ApiClient;

/**
 * The address of a supplier on the café side (D-37): in {@code Offer.supplierAddress} everywhere an offer is returned and in
 * {@code SupplierProfileView.address}, the line in the language of the request, and no query per offer.
 */
class CatalogSupplierAddressApiTests extends CatalogApiTestSupport {

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private UUID supplier;
    private UUID product;

    @BeforeEach
    void setUp() throws Exception {
        startCafe("address-cafe");
        UUID category = insertCategory("Категория " + token(), "[]");
        supplier = insertSupplier(true);
        product = insertProduct(category, "Молоко " + token(), "L");
    }

    @Test
    void theLineIsBuiltOnTheServerInTheLanguageOfTheRequest() throws Exception {
        UUID offer = insertLitre(supplier, product, "1000.00");
        setAddress(supplier, "ул. Абая", "10", "5", "Вход со двора", "43.238900", "76.910700");
        ApiClient kazakh = owner.client().copyOfSession().withHeader("Accept-Language", "kk");

        get("/offers/" + offer).andExpect(status().isOk())
                .andExpect(jsonPath("$.supplierAddress.line").value("Алматы, ул. Абая, 10, офис 5"))
                .andExpect(jsonPath("$.supplierAddress.comment").value("Вход со двора"))
                .andExpect(jsonPath("$.supplierAddress.location.lat").value(43.2389))
                .andExpect(jsonPath("$.supplierAddress.location.lng").value(76.9107));
        kazakh.get(catalogUrl(org, "/offers/" + offer)).andExpect(jsonPath("$.supplierAddress.line").value("Алматы, ул. Абая, 10, кеңсе 5"));

        // an office that starts with a word is not prefixed again; no office, no comment, no point
        jdbc.update("update supplier set address_unit = 'оф. 7', address_comment = null, address_lat = null, address_lng = null where id = ?",
                supplier);
        get("/offers/" + offer).andExpect(jsonPath("$.supplierAddress.line").value("Алматы, ул. Абая, 10, оф. 7"))
                .andExpect(jsonPath("$.supplierAddress.comment").value(nullValue()))
                .andExpect(jsonPath("$.supplierAddress.location").value(nullValue()));
        jdbc.update("update supplier set address_unit = null where id = ?", supplier);
        get("/offers/" + offer).andExpect(jsonPath("$.supplierAddress.line").value("Алматы, ул. Абая, 10"));
    }

    @Test
    void aSupplierWithoutAnAddressHasNull() throws Exception {
        UUID offer = insertLitre(supplier, product, "1000.00");

        get("/offers/" + offer).andExpect(jsonPath("$.supplierAddress").value(nullValue()));
        get("/suppliers/" + supplier).andExpect(status().isOk()).andExpect(jsonPath("$.address").value(nullValue()));
    }

    @Test
    void everyListOfOffersCarriesTheAddressOfEachSupplier() throws Exception {
        UUID second = insertSupplier(true);
        setAddress(supplier, "ул. Абая", "10", null, null, "43.2389", "76.9107");
        setAddress(second, "пр. Райымбека", "212", "3", null, "43.269", "76.947");
        UUID first = insertLitre(supplier, product, "1000.00");
        UUID other = insertLitre(second, product, "1100.00");
        UUID none = insertLitre(insertSupplier(true), product, "1200.00");

        get("/products/" + product + "/offers").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='" + first + "')].supplierAddress.line").value("Алматы, ул. Абая, 10"))
                .andExpect(jsonPath("$.items[?(@.id=='" + other + "')].supplierAddress.line").value("Алматы, пр. Райымбека, 212, офис 3"))
                .andExpect(jsonPath("$.items[?(@.id=='" + none + "')].supplierAddress").value(contains(nullValue())));
        get("/suppliers/" + supplier + "/offers").andExpect(jsonPath("$.items[0].supplierAddress.line").value("Алматы, ул. Абая, 10"));
    }

    @Test
    void theSupplierProfileShowsTheAddressTextAndPoint() throws Exception {
        setAddress(supplier, "ул. Абая", "10", "5", "Вход со двора", "43.2389", "76.9107");
        ApiClient kazakh = owner.client().copyOfSession().withHeader("Accept-Language", "kk");

        get("/suppliers/" + supplier).andExpect(status().isOk())
                .andExpect(jsonPath("$.address.line").value("Алматы, ул. Абая, 10, офис 5"))
                .andExpect(jsonPath("$.address.comment").value("Вход со двора"))
                .andExpect(jsonPath("$.address.location.lat").value(43.2389))
                .andExpect(jsonPath("$.address.location.lng").value(76.9107));
        kazakh.get(catalogUrl(org, "/suppliers/" + supplier)).andExpect(jsonPath("$.address.line").value("Алматы, ул. Абая, 10, кеңсе 5"));
    }

    @Test
    void anUnpublishedSupplierIsStillNotFoundAndItsAddressIsNotShown() throws Exception {
        UUID hidden = insertSupplier(false);
        setAddress(hidden, "ул. Скрытая", "1", null, null, null, null);

        get("/suppliers/" + hidden).andExpect(status().isNotFound());
    }

    @Test
    void theAddressesOfAnOfferListAreReadInOneBatchNotPerOffer() throws Exception {
        UUID wide = insertProduct(insertCategory("Другая " + token(), "[]"), "Сыр " + token(), "KG");
        for (int i = 0; i < 6; i++) {
            UUID extra = insertSupplier(true);
            setAddress(extra, "ул. Абая", String.valueOf(i + 1), null, null, null, null);
            insertLitre(extra, wide, "100" + i + ".00");
        }
        setAddress(supplier, "ул. Абая", "10", null, null, null, null);
        insertLitre(supplier, product, "1000.00");
        get("/products/" + wide + "/offers?size=50").andExpect(status().isOk());

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            get("/products/" + product + "/offers?size=50").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
            long one = statistics.getPrepareStatementCount();
            statistics.clear();
            get("/products/" + wide + "/offers?size=50").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(6));
            long six = statistics.getPrepareStatementCount();

            assertThat(six).as("statements for 6 offers of 6 suppliers vs 1 offer").isEqualTo(one);
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    private void setAddress(UUID id, String street, String building, String unit, String comment, String lat, String lng) {
        jdbc.update("update supplier set address_city = 'ALMATY', address_street = ?, address_building = ?, address_unit = ?, "
                + "address_comment = ?, address_lat = cast(? as numeric), address_lng = cast(? as numeric) where id = ?",
                street, building, unit, comment, lat, lng, id);
    }
}
