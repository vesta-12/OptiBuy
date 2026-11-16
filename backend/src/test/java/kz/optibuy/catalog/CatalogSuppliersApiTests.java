package kz.optibuy.catalog;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.ApiClient;

/**
 * The suppliers of a café's catalog (M-03, F-CAT-05, F-CAT-06; C-08, C-09). Suppliers and their delivery terms have no
 * write API for a café, so they are seeded by SQL. Every test names its suppliers with its own token and looks for them
 * by it, because the database is shared.
 */
class CatalogSuppliersApiTests extends CatalogApiTestSupport {

    private String token;
    private UUID category;

    @BeforeEach
    void setUp() throws Exception {
        startCafe("suppliers-owner");
        token = token();
        category = insertCategory("Категория " + token, "[]");
    }

    // ------------------------------------------------------------------------------------------------ the list

    @Test
    void theListHoldsPublishedSuppliersOnlyWithTheNumberOfOffersACafeMaySee() throws Exception {
        TestUser other = registerAndLogin("suppliers-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID shown = named("Альфа", true);
        UUID hidden = named("Бета", false);
        UUID product = insertProduct(category, "Товар " + token, "L");
        insertLitre(shown, product, "1000.00");
        insertLitre(shown, product, null);
        insertOffer(shown, product, 1, "1", "L", "900.00", "PACK", "DRAFT", null);
        insertOffer(shown, product, 1, "1", "L", "300.00", "PACK", "PUBLISHED", otherOrg);
        insertOffer(shown, product, 1, "1", "L", "400.00", "PACK", "PUBLISHED", org);
        insertLitre(hidden, product, "100.00");

        list("").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].supplier.id").value(shown.toString()))
                .andExpect(jsonPath("$.items[0].supplier.isMySupplier").value(false))
                .andExpect(jsonPath("$.items[0].offersCount").value(3))
                .andExpect(jsonPath("$.items[0].zoneCoverage").value(nullValue()))
                .andExpect(jsonPath("$.items[0].logoUrl").value(nullValue()))
                .andExpect(jsonPath("$.items[0].isDemo").value(false));
        other.client().get(catalogUrl(otherOrg, "/suppliers?q=" + token)).andExpect(jsonPath("$.items[0].offersCount").value(3));

        jdbc.update("update supplier set published_at = now() where id = ?", hidden);
        list("").andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void filtersByNameCategoryAndVerification() throws Exception {
        UUID otherCategory = insertCategory("Другая " + token, "[]");
        UUID verified = named("Ёлка", true);
        UUID plain = named("Береза", true);
        jdbc.update("update supplier set verification_status = 'VERIFIED' where id = ?", verified);
        jdbc.update("insert into supplier_category (supplier_id, category_id) values (?, ?)", verified, category);
        jdbc.update("insert into supplier_category (supplier_id, category_id) values (?, ?)", plain, otherCategory);

        // the name is compared without case and with ё as е
        get("/suppliers?q=ЕЛКА " + token).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].supplier.id").value(verified.toString()));
        list("&categoryId=" + category).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].supplier.id").value(verified.toString()))
                .andExpect(jsonPath("$.items[0].categories[0].id").value(category.toString()))
                .andExpect(jsonPath("$.items[0].categories[0].name").isNotEmpty());
        list("&verifiedOnly=true").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].supplier.verificationStatus").value("VERIFIED"));
        list("&verifiedOnly=false").andExpect(jsonPath("$.totalElements").value(2));
        list("&categoryId=" + UUID.randomUUID()).andExpect(jsonPath("$.items", hasSize(0)));
        list("&onlyMySuppliers=true").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void sortsByNameAndByUpdateDateAndRefusesOtherFields() throws Exception {
        UUID b = named("Бета", true);
        UUID a = named("Альфа", true);
        UUID c = named("Гамма", true);
        jdbc.update("update supplier set updated_at = now() - interval '3 days' where id = ?", a);
        jdbc.update("update supplier set updated_at = now() - interval '1 day' where id = ?", b);
        jdbc.update("update supplier set updated_at = now() - interval '2 days' where id = ?", c);

        // the name is the default
        list("").andExpect(jsonPath("$.items[*].supplier.id", contains(a.toString(), b.toString(), c.toString())));
        list("&sort=name,desc").andExpect(jsonPath("$.items[*].supplier.id", contains(c.toString(), b.toString(), a.toString())));
        list("&sort=updatedAt,desc").andExpect(jsonPath("$.items[*].supplier.id", contains(b.toString(), c.toString(), a.toString())));
        list("&sort=updatedAt,asc").andExpect(jsonPath("$.items[*].supplier.id", contains(a.toString(), c.toString(), b.toString())));
        list("&size=2&page=1").andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.page").value(1));

        list("&sort=rating").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
        list("&sort=id").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
    }

    @Test
    void zoneCoverageSaysYesNoAndUnknownApartAndIsNullWithoutABranch() throws Exception {
        UUID zone = insertDeliveryZone("Зона " + token(), null, false);
        UUID otherZone = insertDeliveryZone("Зона " + token(), null, false);
        UUID branch = branchInZone(zone);
        UUID serving = named("А-служит", true);
        UUID notServing = named("Б-не-служит", true);
        UUID noTerms = named("В-без-условий", true);
        insertTerms(serving, zone);
        insertTerms(notServing, otherZone);

        list("&branchId=" + branch).andExpect(jsonPath("$.items[*].supplier.id",
                contains(serving.toString(), notServing.toString(), noTerms.toString())))
                .andExpect(jsonPath("$.items[0].zoneCoverage").value("YES"))
                .andExpect(jsonPath("$.items[1].zoneCoverage").value("NO"))
                .andExpect(jsonPath("$.items[2].zoneCoverage").value("UNKNOWN"));
        list("").andExpect(jsonPath("$.items[0].zoneCoverage").value(nullValue()));
    }

    // ------------------------------------------------------------------------------------------------ the profile

    @Test
    void theProfileHasTheDeliveryTermsAndTheCoverageOfTheBranch() throws Exception {
        UUID zone = insertDeliveryZone("Алатауский район " + token, "Алатау ауданы " + token, false);
        UUID otherZone = insertDeliveryZone("Бостандыкский район " + token, null, false);
        UUID branch = branchInZone(zone);
        UUID supplier = named("Алатау Молоко", true);
        jdbc.update("""
                update supplier set legal_name = 'ТОО Алатау Молоко', bin = '123456789012', description_ru = 'Молочная продукция',
                  description_kk = 'Сүт өнімдері', verification_status = 'VERIFIED', source_kind = 'SUPPLIER',
                  contacts = '[{"kind":"WHATSAPP","value":"+77010000001","label":"Отдел продаж","preferred":true},
                               {"kind":"EMAIL","value":"sales@alatau.example","label":null,"preferred":false}]'
                where id = ?""", supplier);
        jdbc.update("insert into supplier_category (supplier_id, category_id) values (?, ?)", supplier, category);
        jdbc.update("""
                insert into delivery_terms (supplier_id, min_order_kind, min_order_amount, min_order_currency,
                  min_order_includes_delivery, notes_ru, notes_kk, source_kind, source_label, created_at, updated_at, version)
                values (?, 'AMOUNT', 15000, 'KZT', 'NO', 'Доставка по будням', 'Жұмыс күндері', 'SUPPLIER', 'Условия поставщика',
                  now(), now(), 0)""", supplier);
        jdbc.update("""
                insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind, threshold_amount, otherwise_amount, currency,
                  lead_time_days, delivery_days, cutoff_time)
                values (?, ?, ?, 'FREE_FROM', 30000, 2000, 'KZT', 1, array['MON', 'WED']::varchar(3)[], '14:00')""",
                UUID.randomUUID(), supplier, zone);
        jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind) values (?, ?, ?, 'BY_AGREEMENT')",
                UUID.randomUUID(), supplier, otherZone);

        get("/suppliers/" + supplier + "?branchId=" + branch).andExpect(status().isOk())
                .andExpect(jsonPath("$.supplier.id").value(supplier.toString()))
                .andExpect(jsonPath("$.supplier.verificationStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.supplier.managed").value(false))
                .andExpect(jsonPath("$.supplier.isMySupplier").value(false))
                .andExpect(jsonPath("$.legalName").value("ТОО Алатау Молоко"))
                .andExpect(jsonPath("$.bin").value("123456789012"))
                .andExpect(jsonPath("$.description").value("Молочная продукция"))
                .andExpect(jsonPath("$.categories[0].id").value(category.toString()))
                .andExpect(jsonPath("$.logoUrl").value(nullValue()))
                .andExpect(jsonPath("$.contacts", hasSize(2)))
                .andExpect(jsonPath("$.contacts[0].kind").value("WHATSAPP"))
                .andExpect(jsonPath("$.contacts[0].preferred").value(true))
                .andExpect(jsonPath("$.contacts[1].label").value(nullValue()))
                .andExpect(jsonPath("$.dataFacts").value(nullValue()))
                .andExpect(jsonPath("$.source.kind").value("SUPPLIER"))
                .andExpect(jsonPath("$.deliveryTerms.zones", hasSize(2)))
                .andExpect(jsonPath("$.deliveryTerms.minimumOrder.kind").value("AMOUNT"))
                .andExpect(jsonPath("$.deliveryTerms.minimumOrder.amount.amount").value("15000.00"))
                .andExpect(jsonPath("$.deliveryTerms.minimumOrder.includesDelivery").value("NO"))
                .andExpect(jsonPath("$.deliveryTerms.notes").value("Доставка по будням"))
                .andExpect(jsonPath("$.deliveryTerms.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.deliveryTerms.source.label").value("Условия поставщика"))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.coverage").value("YES"))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.zoneId").value(zone.toString()))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.zoneName").value("Алатауский район " + token))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.cost.kind").value("FREE_FROM"))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.cost.threshold.amount").value("30000.00"))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.cost.otherwise.amount").value("2000.00"))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.leadTimeDays").value(1))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.deliveryDays", contains("MON", "WED")))
                // the value is checked by the delivery module (it reads a time column through Hibernate, whose zone is not ours to pin here)
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms.cutoffTime").value(matchesPattern("\\d\\d:\\d\\d")));

        // without a branch there is no "for the branch"; the zone that is by agreement stays unknown cost, never free
        get("/suppliers/" + supplier).andExpect(jsonPath("$.deliveryTerms.forBranch").value(nullValue()))
                .andExpect(jsonPath("$.deliveryTerms.zones[?(@.zoneId=='" + otherZone + "')].cost.kind", contains("BY_AGREEMENT")));

        ApiClient kazakh = owner.client().copyOfSession().withHeader("Accept-Language", "kk");
        kazakh.get(catalogUrl(org, "/suppliers/" + supplier)).andExpect(jsonPath("$.description").value("Сүт өнімдері"))
                .andExpect(jsonPath("$.deliveryTerms.notes").value("Жұмыс күндері"))
                .andExpect(jsonPath("$.deliveryTerms.zones[?(@.zoneId=='" + zone + "')].zoneName", contains("Алатау ауданы " + token)));
    }

    @Test
    void aSupplierWithoutTermsIsUnknownEverywhereNeverFreeAndNeverNotServed() throws Exception {
        UUID zone = insertDeliveryZone("Зона " + token(), null, false);
        UUID branch = branchInZone(zone);
        UUID supplier = named("Сочные грядки", true);

        get("/suppliers/" + supplier + "?branchId=" + branch).andExpect(status().isOk())
                .andExpect(jsonPath("$.legalName").value(nullValue()))
                .andExpect(jsonPath("$.description").value(nullValue()))
                .andExpect(jsonPath("$.contacts", hasSize(0)))
                .andExpect(jsonPath("$.categories", hasSize(0)))
                .andExpect(jsonPath("$.deliveryTerms.zones", hasSize(0)))
                .andExpect(jsonPath("$.deliveryTerms.minimumOrder.kind").value("UNKNOWN"))
                .andExpect(jsonPath("$.deliveryTerms.notes").value(nullValue()))
                .andExpect(jsonPath("$.deliveryTerms.updatedAt").value(nullValue()))
                .andExpect(jsonPath("$.deliveryTerms.source.kind").value("OPERATOR"))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.coverage").value("UNKNOWN"))
                .andExpect(jsonPath("$.deliveryTerms.forBranch.terms").value(nullValue()))
                .andExpect(jsonPath("$.dataFacts").value(nullValue()));
    }

    @Test
    void anUnpublishedOrMissingSupplierIsNotFoundEverywhere() throws Exception {
        UUID hidden = named("Скрытый", false);
        UUID product = insertProduct(category, "Товар " + token, "L");
        insertLitre(hidden, product, "100.00");

        for (String tail : new String[] {"", "/offers", "/documents"}) {
            get("/suppliers/" + hidden + tail).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            get("/suppliers/" + UUID.randomUUID() + tail).andExpect(status().isNotFound());
        }
        jdbc.update("update supplier set published_at = now() where id = ?", hidden);
        for (String tail : new String[] {"", "/offers", "/documents"}) {
            get("/suppliers/" + hidden + tail).andExpect(status().isOk());
        }
    }

    // ------------------------------------------------------------------------------------------------ offers and documents

    @Test
    void theOffersOfASupplierAreTheVisibleOnesAndCanBeSearchedAndFiltered() throws Exception {
        TestUser other = registerAndLogin("suppliers-offers-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID otherCategory = insertCategory("Другая " + token, "[]");
        UUID supplier = named("Поставщик", true);
        UUID milk = insertProduct(category, "Молоко " + token, "L");
        UUID bread = insertProduct(otherCategory, "Хлеб " + token, "KG");
        UUID milkOffer = insertLitre(supplier, milk, "1000.00");
        UUID breadOffer = insertOffer(supplier, bread, 1, "1", "KG", "300.00", "PACK", "PUBLISHED", null);
        UUID mine = insertOffer(supplier, milk, 1, "1", "L", "400.00", "PACK", "PUBLISHED", org);
        insertOffer(supplier, milk, 1, "1", "L", "300.00", "PACK", "PUBLISHED", otherOrg);
        insertOffer(supplier, milk, 1, "1", "L", "300.00", "PACK", "DRAFT", null);
        // the titles start with letters in the order of the list, whatever the collation of the database
        jdbc.update("update offer set title = 'А-ёмкое ' || ?, brand = 'Ёжик' where id = ?", token, milkOffer);
        jdbc.update("update offer set title = 'Б-личное ' || ? where id = ?", token, mine);
        jdbc.update("update offer set title = 'В-хлеб ' || ? where id = ?", token, breadOffer);

        get("/suppliers/" + supplier + "/offers").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[*].id", contains(milkOffer.toString(), mine.toString(), breadOffer.toString())))
                .andExpect(jsonPath("$.items[1].visibility").value("PRIVATE"));
        // by title, brand and category; ё is е
        get("/suppliers/" + supplier + "/offers?q=А-ЕМКОЕ").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(milkOffer.toString()));
        get("/suppliers/" + supplier + "/offers?q=ежик").andExpect(jsonPath("$.items[0].id").value(milkOffer.toString()));
        get("/suppliers/" + supplier + "/offers?categoryId=" + otherCategory).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(breadOffer.toString()));
        get("/suppliers/" + supplier + "/offers?q=нет" + token).andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0));
        get("/suppliers/" + supplier + "/offers?size=2&page=1").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2));
        // the other café sees its own private offer and not mine
        other.client().get(catalogUrl(otherOrg, "/suppliers/" + supplier + "/offers")).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[*].id", not(hasItem(mine.toString()))));
    }

    @Test
    void theOffersOfASupplierHaveTheCoverageOfTheBranch() throws Exception {
        UUID zone = insertDeliveryZone("Зона " + token(), null, false);
        UUID branch = branchInZone(zone);
        UUID supplier = named("Поставщик", true);
        insertTerms(supplier, zone);
        UUID product = insertProduct(category, "Товар " + token, "L");
        insertLitre(supplier, product, "1000.00");

        get("/suppliers/" + supplier + "/offers?branchId=" + branch).andExpect(jsonPath("$.items[0].zoneCoverage").value("YES"))
                .andExpect(jsonPath("$.items[0].unitPrice.amount.amount").value("1000.00"));
        get("/suppliers/" + supplier + "/offers").andExpect(jsonPath("$.items[0].zoneCoverage").value(nullValue()));
    }

    @Test
    void theDocumentsOfAPublishedSupplierAreAnEmptyList() throws Exception {
        UUID supplier = named("Поставщик", true);

        get("/suppliers/" + supplier + "/documents").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void anotherCafeCannotReadMyCatalogPathOrUseMyBranch() throws Exception {
        TestUser other = registerAndLogin("suppliers-intruder");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID myBranch = createBranch(owner, org, "Мой филиал");
        UUID otherBranch = createBranch(other, otherOrg, "Чужой филиал");
        UUID supplier = named("Поставщик", true);

        for (String tail : new String[] {"", "/" + supplier, "/" + supplier + "/offers", "/" + supplier + "/documents"}) {
            // my orgId in the path
            other.client().get(catalogUrl(org, "/suppliers" + tail)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        for (String tail : new String[] {"", "/" + supplier, "/" + supplier + "/offers"}) {
            String joint = tail.contains("?") ? "&" : "?";
            // the other café's branch through my orgId, and my branch through the other café's orgId (IDOR)
            owner.client().get(catalogUrl(org, "/suppliers" + tail + joint + "branchId=" + otherBranch)).andExpect(status().isNotFound());
            other.client().get(catalogUrl(otherOrg, "/suppliers" + tail + joint + "branchId=" + myBranch)).andExpect(status().isNotFound());
            // the own branch works
            owner.client().get(catalogUrl(org, "/suppliers" + tail + joint + "branchId=" + myBranch)).andExpect(status().isOk());
        }
    }

    @Test
    void aSupplierOrganizationHasNoCatalog() throws Exception {
        TestUser supplierUser = registerAndLogin("suppliers-supplier");
        UUID supplierOrg = createOrganization(supplierUser, "Supplier", "SUPPLIER");
        UUID supplier = named("Поставщик", true);

        for (String tail : new String[] {"", "/" + supplier, "/" + supplier + "/offers", "/" + supplier + "/documents"}) {
            supplierUser.client().get(catalogUrl(supplierOrg, "/suppliers" + tail)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    @Test
    void anonymousIsUnauthenticatedAndAMemberMayRead() throws Exception {
        UUID supplier = named("Поставщик", true);
        for (String tail : new String[] {"", "/" + supplier, "/" + supplier + "/offers", "/" + supplier + "/documents"}) {
            newClient().get(catalogUrl(org, "/suppliers" + tail)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
        TestUser member = registerAndLogin("suppliers-member");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        for (String tail : new String[] {"", "/" + supplier, "/" + supplier + "/offers", "/" + supplier + "/documents"}) {
            member.client().get(catalogUrl(org, "/suppliers" + tail)).andExpect(status().isOk());
        }
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** A supplier whose name holds the token of this test, so that the list can be narrowed to it. */
    private UUID named(String name, boolean published) {
        return insertSupplier(name + " " + token, published);
    }

    private ResultActions list(String extra) throws Exception {
        return get("/suppliers?q=" + token + extra);
    }
}
