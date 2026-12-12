package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

/**
 * D-42: {@code PlatformSettings.showDemoData() == false} hides the test suppliers, their offers and the test products from
 * cafés, on every read (the catalog, the list and the page of a supplier, the offers of a product), and a cart that holds such
 * an offer behaves as if its supplier were not published. The setting is one row of the shared database, so it is put back.
 */
class ShowDemoDataApiTests extends CartTestSupport {

    private String token;
    private UUID realSupplier;
    private UUID demoSupplier;

    @BeforeEach
    void setUp() {
        token = "zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        realSupplier = supplier("Реальный " + token);
        demoSupplier = supplier("Тестовый " + token);
        jdbc.update("update supplier set is_demo = true where id = ?", demoSupplier);
        terms(realSupplier, "FIXED", "1000", "NONE", null);
        terms(demoSupplier, "FIXED", "1000", "NONE", null);
    }

    @AfterEach
    void putTheSettingBack() {
        jdbc.update("update platform_setting set show_demo_data = true where id = 1");
        // the database is shared: no demo row stays for the test of the demo base
        jdbc.update("update product set is_demo = false where name_ru like ?", "%" + token + "%");
        jdbc.update("update supplier set is_demo = false where id = ?", demoSupplier);
    }

    private void showDemoData(boolean show) {
        jdbc.update("update platform_setting set show_demo_data = ? where id = 1", show);
    }

    private ResultActions catalog(String tail) throws Exception {
        return owner.client().get("/api/organizations/" + org + "/catalog" + tail);
    }

    /** The ids that the search finds. It forgives typos, so products of other tests with a similar token may be there too. */
    private List<String> found() throws Exception {
        return JsonPath.read(body(catalog("/products?q=" + token).andExpect(status().isOk())), "$.items[*].id");
    }

    private UUID demoProduct(String name) {
        UUID product = product(name + " " + token);
        jdbc.update("update product set is_demo = true where id = ?", product);
        return product;
    }

    @Test
    void aDemoProductIsInTheCatalogWhileTheSettingIsOnAndGoneWhenItIsOff() throws Exception {
        UUID product = demoProduct("Пирожное");
        bottle(demoSupplier, product, "500");

        assertThat(found()).contains(product.toString());
        catalog("/products/" + product).andExpect(status().isOk());

        showDemoData(false);
        assertThat(found()).doesNotContain(product.toString());
        catalog("/products/" + product).andExpect(status().isNotFound());

        showDemoData(true);
        catalog("/products/" + product).andExpect(status().isOk());
    }

    @Test
    void aDemoProductWithAnOfferOfARealPublishedSupplierStaysAndOnlyThatOfferIsShown() throws Exception {
        UUID product = demoProduct("Печенье");
        UUID real = bottle(realSupplier, product, "400");
        UUID demo = bottle(demoSupplier, product, "300");

        showDemoData(false);

        assertThat(found()).contains(product.toString());
        catalog("/products/" + product).andExpect(status().isOk());
        String offers = body(catalog("/products/" + product + "/offers").andExpect(status().isOk()));
        assertThat((List<String>) JsonPath.read(offers, "$.items[*].id")).containsExactly(real.toString());
        catalog("/offers/" + demo).andExpect(status().isNotFound());
        catalog("/offers/" + real).andExpect(status().isOk());
    }

    @Test
    void aRealProductKeepsItsRealOffersAndLosesTheOffersOfADemoSupplier() throws Exception {
        UUID product = product("Мука " + token);
        UUID real = bottle(realSupplier, product, "400");
        UUID demo = bottle(demoSupplier, product, "300");
        catalog("/products/" + product + "/offers").andExpect(jsonPath("$.items", hasSize(2)));

        showDemoData(false);

        catalog("/products/" + product + "/offers").andExpect(jsonPath("$.items", hasSize(1)));
        catalog("/products/" + product).andExpect(status().isOk());
        catalog("/offers/" + demo).andExpect(status().isNotFound());
        catalog("/offers/" + real).andExpect(status().isOk());
    }

    @Test
    void aDemoSupplierIsNeitherInTheListNorOnItsPageWhileTheSettingIsOff() throws Exception {
        bottle(demoSupplier, product("Соль " + token), "100");
        bottle(realSupplier, product("Соль2 " + token), "100");

        String all = body(catalog("/suppliers?q=" + token).andExpect(status().isOk()));
        assertThat((List<String>) JsonPath.read(all, "$.items[*].supplier.id")).contains(demoSupplier.toString(), realSupplier.toString());
        catalog("/suppliers/" + demoSupplier).andExpect(status().isOk());

        showDemoData(false);

        String filtered = body(catalog("/suppliers?q=" + token).andExpect(status().isOk()));
        assertThat((List<String>) JsonPath.read(filtered, "$.items[*].supplier.id")).contains(realSupplier.toString())
                .doesNotContain(demoSupplier.toString());
        catalog("/suppliers/" + demoSupplier).andExpect(status().isNotFound());
        catalog("/suppliers/" + realSupplier).andExpect(status().isOk());
        catalog("/suppliers/" + demoSupplier + "/offers").andExpect(status().isNotFound());
    }

    @Test
    void aCartWithADemoOfferDoesNotCrashAndTheLineBehavesLikeThatOfAnUnpublishedSupplier() throws Exception {
        UUID product = product("Сахар " + token);
        UUID demo = bottle(demoSupplier, product, "300");
        UUID real = bottle(realSupplier, product, "400");
        put(demo, "2").andExpect(status().isOk());
        put(real, "1").andExpect(status().isOk());

        showDemoData(false);

        getCart().andExpect(status().isOk()).andExpect(jsonPath("$.lines", hasSize(2)));
        preview().andExpect(status().isOk());
        // an offer that the café may not see cannot be put into the cart, like one of a supplier that is not published
        put(demo, "3").andExpect(status().isNotFound());
        put(real, "2").andExpect(status().isOk());

        showDemoData(true);
        put(demo, "3").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from cart_line where offer_id = ?", Long.class, demo)).isEqualTo(1);
    }
}
