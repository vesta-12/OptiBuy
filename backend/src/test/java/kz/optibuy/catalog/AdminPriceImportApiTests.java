package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;

/**
 * The price list import of an operator (M-04; F-OPS-05, S-02): upload, review, edit, publish, cancel. Categories, products,
 * suppliers and the service role have no API, so they are seeded by SQL; the database is shared by all tests, so every
 * test makes its own category and its own supplier and writes names nobody else uses.
 */
class AdminPriceImportApiTests extends IntegrationTestSupport {

    private TestUser operator;
    private UUID supplier;
    private UUID category;
    private String categoryName;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        operator = registerAndLogin("import-operator");
        grantOperator(operator.id());
        supplier = insertSupplier(null, true);
        token = "zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        categoryName = "Категория " + token;
        category = insertCategory(null, "c-" + UUID.randomUUID(), categoryName, null, 0, "[]", false);
    }

    // ------------------------------------------------------------------------------------------------ upload

    @Test
    void aCsvIsReadAndEveryRowIsJudged() throws Exception {
        UUID product = insertProduct("Йогурт " + token + " 125 г");
        String text = header() + "A-1;Йогурт " + token + " 125 г;" + categoryName + ";12х125 г;9600;упаковка\n"
                + "A-2;Бетатрон " + tok() + ";" + categoryName + ";ящик 6 кг;;упаковка\n"
                + "A-3;Гамма " + tok() + ";" + categoryName + ";мешок 25 кг;договорная;упаковка\n"
                + "A-1;Йогурт " + token + " 125 г;" + categoryName + ";12х125 г;9600;упаковка\n"
                + "A-4;Дельта " + tok() + ";" + categoryName + ";короб;14000;упаковка\n";

        ResultActions uploaded = upload("price.csv", text).andExpect(status().isCreated());

        uploaded.andExpect(jsonPath("$.status").value("READY_FOR_REVIEW"))
                .andExpect(jsonPath("$.target").value("SUPPLIER_PUBLIC"))
                .andExpect(jsonPath("$.file.name").value("price.csv"))
                .andExpect(jsonPath("$.file.contentType").value("text/csv"))
                .andExpect(jsonPath("$.headerRow").value(1))
                .andExpect(jsonPath("$.columns", hasSize(6)))
                .andExpect(jsonPath("$.mapping.title").value(1))
                .andExpect(jsonPath("$.mapping.price").value(4))
                .andExpect(jsonPath("$.mapping.pricePer").value(5))
                .andExpect(jsonPath("$.stats.total").value(5))
                .andExpect(jsonPath("$.stats.valid").value(1))
                .andExpect(jsonPath("$.stats.errors").value(3))
                .andExpect(jsonPath("$.stats.excluded").value(1))
                .andExpect(jsonPath("$.stats.published").value(0))
                .andExpect(jsonPath("$.failure").value(nullValue()));
        String importId = id(uploaded);

        String rows = body(operator.client().get(imports() + "/" + importId + "/rows?size=50"));
        assertThat(JsonPath.<String>read(rows, "$.items[0].status")).isEqualTo("VALID");
        assertThat(JsonPath.<String>read(rows, "$.items[0].match.status")).isEqualTo("EXACT");
        assertThat(JsonPath.<String>read(rows, "$.items[0].match.productId")).isEqualTo(product.toString());
        assertThat(JsonPath.<String>read(rows, "$.items[0].action")).isEqualTo("CREATE");
        assertThat(JsonPath.<String>read(rows, "$.items[0].parsed.pack.kind")).isEqualTo("CRATE");
        assertThat(JsonPath.<String>read(rows, "$.items[0].parsed.price.amount.amount")).isEqualTo("9600.00");
        assertThat(JsonPath.<String>read(rows, "$.items[0].parsed.price.per")).isEqualTo("PACK");
        // a missing price is "no price", never 0, and an error until a person accepts it
        assertThat(JsonPath.<String>read(rows, "$.items[1].status")).isEqualTo("ERROR");
        assertThat(JsonPath.<String>read(rows, "$.items[1].issues[0].code")).isEqualTo("PRICE_MISSING");
        assertThat(JsonPath.<Object>read(rows, "$.items[1].parsed.price.amount")).isNull();
        assertThat(JsonPath.<String>read(rows, "$.items[1].issues[0].message")).contains("цена по запросу");
        assertThat(JsonPath.<String>read(rows, "$.items[2].issues[0].code")).isEqualTo("PRICE_NOT_NUMBER");
        assertThat(JsonPath.<Object>read(rows, "$.items[2].parsed.price")).isNull();
        assertThat(JsonPath.<String>read(rows, "$.items[2].issues[0].message")).contains("договорная");
        assertThat(JsonPath.<String>read(rows, "$.items[3].status")).isEqualTo("EXCLUDED");
        assertThat(JsonPath.<String>read(rows, "$.items[3].issues[0].code")).isEqualTo("DUPLICATE_ROW");
        assertThat(JsonPath.<String>read(rows, "$.items[4].issues[0].code")).isEqualTo("PACK_UNPARSED");
        assertThat(JsonPath.<String>read(rows, "$.items[4].action")).isEqualTo("SKIP");

        operator.client().get(imports() + "/" + importId + "/rows?status=ERROR&status=EXCLUDED&size=50")
                .andExpect(jsonPath("$.totalElements").value(4));
        operator.client().get(imports() + "/" + importId + "/rows?issue=PRICE_MISSING")
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].rowNumber").value(3));
        operator.client().get(imports() + "/" + importId + "/rows?status=NOPE").andExpect(status().isBadRequest());
        operator.client().get(imports() + "/" + importId + "/rows?issue=NOPE").andExpect(status().isBadRequest());
        operator.client().get(imports()).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(importId));
    }

    @Test
    void anXlsxIsReadToo() throws Exception {
        byte[] workbook;
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Прайс");
            var head = sheet.createRow(0);
            String[] header = {"Наименование", "Категория", "Фасовка", "Цена", "За"};
            for (int c = 0; c < header.length; c++) {
                head.createCell(c).setCellValue(header[c]);
            }
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("Омега " + tok());
            row.createCell(1).setCellValue(categoryName);
            row.createCell(2).setCellValue("ящик 6 кг");
            row.createCell(3).setCellValue(1250.5);
            row.createCell(4).setCellValue("кг");
            book.createSheet("Архив").createRow(0).createCell(0).setCellValue("old");
            book.write(out);
            workbook = out.toByteArray();
        }

        ResultActions uploaded = operator.client().send(HttpMethod.POST, imports(),
                new ApiClient.FilePart("file", "price.xlsx", "application/octet-stream", workbook)).andExpect(status().isCreated());

        uploaded.andExpect(jsonPath("$.status").value("READY_FOR_REVIEW"))
                .andExpect(jsonPath("$.sheets[0]").value("Прайс"))
                .andExpect(jsonPath("$.sheets[1]").value("Архив"))
                .andExpect(jsonPath("$.sheet").value("Прайс"))
                .andExpect(jsonPath("$.stats.valid").value(1));
        operator.client().get(imports() + "/" + id(uploaded) + "/rows")
                .andExpect(jsonPath("$.items[0].parsed.price.amount.amount").value("1250.50"))
                .andExpect(jsonPath("$.items[0].parsed.price.per").value("KG"))
                .andExpect(jsonPath("$.items[0].parsed.pack.content.value").value("6"));
    }

    @Test
    void aFileThatIsNotAPriceListIsRefusedOrFailsWithACode() throws Exception {
        upload("price.pdf", "%PDF-1.7 not a price list").andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
        operator.client().send(HttpMethod.POST, imports(), new ApiClient.FilePart("file", "price.xlsx", "text/plain",
                "this is text, not a zip".getBytes(StandardCharsets.UTF_8))).andExpect(status().isUnsupportedMediaType());
        operator.client().send(HttpMethod.POST, imports(), new ApiClient.FilePart("file", "big.csv", "text/csv",
                new byte[5 * 1024 * 1024 + 1])).andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));
        operator.client().send(HttpMethod.POST, imports(), new ApiClient.FilePart("file", "empty.csv", "text/csv", new byte[0]))
                .andExpect(status().isBadRequest());

        byte[] broken = {'P', 'K', 3, 4, 9, 9, 9, 9, 9, 9, 9};
        operator.client().send(HttpMethod.POST, imports(), new ApiClient.FilePart("file", "broken.xlsx", "application/zip", broken))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failure.code").value("UNREADABLE_FILE"));
        upload("blank.csv", "\n\n  \n").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failure.code").value("EMPTY_FILE"));
    }

    @Test
    void withoutAConfidentMappingThePersonChoosesTheColumns() throws Exception {
        String title = "Тета " + tok();
        String text = "Колонка А;Колонка Б;Колонка В;Колонка Г\n" + title + ";" + categoryName + ";1 кг;1500\n";
        ResultActions uploaded = upload("odd.csv", text).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("NEEDS_MAPPING")).andExpect(jsonPath("$.mapping").value(nullValue()))
                .andExpect(jsonPath("$.columns[0].header").value("Колонка А"))
                .andExpect(jsonPath("$.columns[0].samples[0]").value(title))
                .andExpect(jsonPath("$.stats.total").value(0));
        String importId = id(uploaded);
        operator.client().get(imports() + "/" + importId + "/rows").andExpect(jsonPath("$.totalElements").value(0));

        // a stale version, and a column that the file does not have
        long version = importVersion(importId);
        put(importId, Map.of("headerRow", 1, "version", version + 5, "mapping", Map.of("title", 0, "price", 3)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        put(importId, Map.of("headerRow", 1, "version", version, "mapping", Map.of("title", 0, "price", 9)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        put(importId, Map.of("headerRow", 1, "version", version, "mapping", Map.of("title", 0, "price", 3, "pricePer", Map.of("fixed", "BOX"))))
                .andExpect(status().isBadRequest());
        put(importId, Map.of("headerRow", 1, "version", version, "mapping", Map.of("price", 3))).andExpect(status().isBadRequest());

        put(importId, Map.of("headerRow", 1, "version", version, "mapping", Map.of("title", 0, "category", 1, "packText", 2, "price", 3,
                "pricePer", Map.of("fixed", "PACK")))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY_FOR_REVIEW"))
                .andExpect(jsonPath("$.mapping.pricePer.fixed").value("PACK"))
                .andExpect(jsonPath("$.stats.total").value(1)).andExpect(jsonPath("$.stats.valid").value(1));
        operator.client().get(imports() + "/" + importId + "/rows")
                .andExpect(jsonPath("$.items[0].parsed.price.amount.amount").value("1500.00"));
    }

    // ------------------------------------------------------------------------------------------------ editing and publishing

    @Test
    void reviewedRowsArePublishedAsOffersThatACafeSees() throws Exception {
        UUID product = insertProduct("Йогурт " + token + " 125 г");
        String text = header() + "A-1;Йогурт " + token + " 125 г;" + categoryName + ";12х125 г;9600;упаковка\n"
                + "A-2;Бетатрон " + tok() + ";" + categoryName + ";ящик 6 кг;;упаковка\n"
                + "A-3;Гамма " + tok() + ";" + categoryName + ";мешок 25 кг;договорная;упаковка\n"
                + "A-4;Дельта " + tok() + ";" + categoryName + ";короб;14000;упаковка\n"
                + "A-5;Эпсилон " + tok() + ";" + categoryName + ";мешок 25 кг;3500;упаковка\n";
        String importId = id(upload("price.csv", text));
        String rows = body(operator.client().get(imports() + "/" + importId + "/rows?size=50"));
        UUID missingPrice = rowId(rows, 3);
        UUID notNumber = rowId(rows, 4);
        UUID unparsedPack = rowId(rows, 5);
        UUID onion = rowId(rows, 6);

        // a price that is not there is accepted as «по запросу»: a warning that is published with an unknown price
        patch(importId, missingPrice, Map.of("acknowledged", true, "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WARNING")).andExpect(jsonPath("$.acknowledged").value(true))
                .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.parsed.price.amount").value(nullValue()));
        // a price that is typed in
        patch(importId, notNumber, Map.of("parsed", Map.of("price", Map.of("amount", Map.of("amount", "7500.00", "currency", "KZT"),
                "per", "PACK")), "version", 0)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.issues", hasSize(0)));
        // a stale version of a row
        patch(importId, notNumber, Map.of("acknowledged", true, "version", 0)).andExpect(status().isConflict());
        // the pack that was not understood is given by hand; a basis that does not fit it stays an error
        patch(importId, unparsedPack, Map.of("parsed", Map.of("pack", Map.of("kind", "BOX", "innerCount", 1,
                "content", Map.of("value", "10", "unit", "L"))), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALID"));
        // a row that is taken out is not published
        patch(importId, onion, Map.of("action", "SKIP", "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXCLUDED")).andExpect(jsonPath("$.action").value("SKIP"));
        operator.client().get(imports() + "/" + importId).andExpect(jsonPath("$.stats.valid").value(3))
                .andExpect(jsonPath("$.stats.warnings").value(1)).andExpect(jsonPath("$.stats.excluded").value(1));

        long version = importVersion(importId);
        String key = UUID.randomUUID().toString();
        ResultActions published = publish(importId, version, key).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED")).andExpect(jsonPath("$.stats.published").value(4))
                .andExpect(jsonPath("$.publishedAt").exists());
        String first = body(published);

        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ? and status = 'PUBLISHED'", Integer.class,
                supplier)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ? and price_import_id = ?::uuid", Integer.class,
                supplier, importId)).isEqualTo(4);
        Map<String, Object> exact = jdbc.queryForMap("select * from offer where supplier_id = ? and title like 'Йогурт%'", supplier);
        assertThat(exact.get("product_id")).isEqualTo(product);
        assertThat(exact.get("source_kind")).isEqualTo("OPERATOR");
        assertThat(exact.get("is_demo")).isEqualTo(false);
        assertThat(exact.get("match_status")).isEqualTo("EXACT");
        assertThat((BigDecimal) exact.get("price_amount")).isEqualByComparingTo("9600");
        assertThat(exact.get("price_per")).isEqualTo("PACK");
        // «по запросу»: no price, no date, and the status says so
        Map<String, Object> onRequest = jdbc.queryForMap("select * from offer where supplier_id = ? and title like 'Бетатрон%'", supplier);
        assertThat(onRequest.get("price_amount")).isNull();
        assertThat(onRequest.get("price_status")).isEqualTo("UNKNOWN");
        assertThat(onRequest.get("price_updated_at")).isNull();
        // the one that was taken out is nowhere
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ? and title like 'Эпсилон%'", Integer.class, supplier))
                .isZero();

        // the café sees the offers of this published supplier, and the product with an offer
        TestUser cafe = registerAndLogin("import-cafe");
        UUID cafeOrg = createOrganization(cafe, "Cafe", "CAFE");
        cafe.client().get("/api/organizations/" + cafeOrg + "/catalog/products?categoryId=" + category + "&onlyWithOffers=true")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(product.toString()));
        cafe.client().get("/api/organizations/" + cafeOrg + "/catalog/suppliers/" + supplier + "/offers?size=50")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4));

        // the same key and body: the same answer, and nothing is written twice
        String replay = body(publish(importId, version, key).andExpect(status().isOk()));
        assertThat(replay).isEqualTo(first);
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ?", Integer.class, supplier)).isEqualTo(4);
        // another key on an import that is published: the import is closed
        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isConflict());
        // and it cannot be changed or cancelled any more
        patch(importId, missingPrice, Map.of("acknowledged", false, "version", 1)).andExpect(status().isConflict());
        operator.client().delete(imports() + "/" + importId).andExpect(status().isConflict());
    }

    @Test
    void publishNeedsAKeyAndSomethingToPublish() throws Exception {
        String importId = id(upload("price.csv", header() + "A-2;Бетатрон " + tok() + ";" + categoryName + ";ящик 6 кг;;упаковка\n"));
        long version = importVersion(importId);

        operator.client().post(imports() + "/" + importId + "/publish", Map.of("version", version))
                .andExpect(status().isBadRequest());
        publish(importId, version, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOTHING_TO_PUBLISH"));
        publish(importId, version + 7, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ?", Integer.class, supplier)).isZero();
    }

    @Test
    void aPriceWhoseBasisIsNotSaidIsAnErrorThatOnlyAnExplicitBasisEnds() throws Exception {
        // no «За» column: the file does not say whether 9600 is for the box or for a litre (Q-01)
        String text = "Артикул;Наименование;Категория;Фасовка;Цена\n"
                + "A-1;Квазар " + tok() + ";" + categoryName + ";12х1 л;9600\n"
                + "A-2;Пульсар " + tok() + ";" + categoryName + ";12х1 л;9100\n";
        String importId = id(upload("price.csv", text));
        String rows = body(operator.client().get(imports() + "/" + importId + "/rows?size=50"));
        UUID first = rowId(rows, 2);
        UUID second = rowId(rows, 3);
        List<String> all = List.of(first.toString(), second.toString());

        operator.client().get(imports() + "/" + importId).andExpect(jsonPath("$.stats.errors").value(2))
                .andExpect(jsonPath("$.stats.warnings").value(0));
        // an acknowledgement changes nothing: there is no warning to accept
        bulk(importId, all, "ACKNOWLEDGE").andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(0));
        patch(importId, first, Map.of("acknowledged", true, "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ERROR")).andExpect(jsonPath("$.issues[0].code").value("PRICE_BASIS_AMBIGUOUS"));
        // nothing is publishable
        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ?", Integer.class, supplier)).isZero();

        // the person says what the price is for: per litre
        patch(importId, first, Map.of("parsed", Map.of("price", Map.of("amount", Map.of("amount", "800.00", "currency", "KZT"),
                "per", "L")), "version", 1)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("VALID"))
                .andExpect(jsonPath("$.issues", hasSize(0))).andExpect(jsonPath("$.parsed.price.per").value("L"));
        operator.client().get(imports() + "/" + importId + "/rows?size=50")
                .andExpect(jsonPath("$.items[?(@.id=='" + second + "')].status").value(org.hamcrest.Matchers.hasItem("ERROR")));

        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isOk())
                .andExpect(jsonPath("$.stats.published").value(1));
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ?", Integer.class, supplier)).isEqualTo(1);
        Map<String, Object> offer = jdbc.queryForMap("select * from offer where supplier_id = ?", supplier);
        assertThat(offer.get("price_per")).isEqualTo("L");
        assertThat((BigDecimal) offer.get("price_amount")).isEqualByComparingTo("800");
    }

    @Test
    void bulkOperationsChangeOnlyWhatTheyCan() throws Exception {
        String text = header() + "A-1;Квазар " + tok() + ";" + categoryName + ";12х1 л;9600;упаковка\n"
                + "A-2;Бетатрон " + tok() + ";" + categoryName + ";ящик 6 кг;;упаковка\n"
                + "A-3;Гамма " + tok() + ";" + categoryName + ";мешок 25 кг;договорная;упаковка\n";
        String importId = id(upload("price.csv", text));
        String rows = body(operator.client().get(imports() + "/" + importId + "/rows"));
        List<String> all = List.of(rowId(rows, 2).toString(), rowId(rows, 3).toString(), rowId(rows, 4).toString());

        // only the missing price can be accepted; the price that is not a number stays an error
        bulk(importId, all, "ACKNOWLEDGE").andExpect(status().isOk()).andExpect(jsonPath("$.updated").value(1));
        operator.client().get(imports() + "/" + importId).andExpect(jsonPath("$.stats.valid").value(1))
                .andExpect(jsonPath("$.stats.warnings").value(1)).andExpect(jsonPath("$.stats.errors").value(1));
        bulk(importId, all, "EXCLUDE").andExpect(jsonPath("$.updated").value(3));
        operator.client().get(imports() + "/" + importId).andExpect(jsonPath("$.stats.excluded").value(3));
        bulk(importId, all, "INCLUDE").andExpect(jsonPath("$.updated").value(3));
        bulk(importId, List.of(UUID.randomUUID().toString()), "EXCLUDE").andExpect(jsonPath("$.updated").value(0));
        bulk(importId, all, "DELETE").andExpect(status().isBadRequest());
        bulk(importId, List.of(), "EXCLUDE").andExpect(status().isBadRequest());
    }

    @Test
    void anExistingOfferOfTheSameArticleIsUpdatedAndDatesMoveOnlyWithValues() throws Exception {
        UUID product = insertProduct("Сок " + token);
        UUID offer = UUID.randomUUID();
        Timestamp longAgo = Timestamp.valueOf("2026-01-01 10:00:00");
        jdbc.update("insert into offer (id, supplier_id, product_id, category_id, title, sku, pack_kind, pack_inner_count, "
                + "pack_content_value, pack_content_unit, price_amount, price_currency, price_per, price_status, price_updated_at, "
                + "status, visibility, source_kind, created_at, updated_at, version) values (?, ?, ?, ?, 'Сок старый', 'SK-1', 'CRATE', "
                + "12, 1, 'L', 8000, 'KZT', 'PACK', 'CONFIRMED_BY_SUPPLIER', ?, 'PUBLISHED', 'PUBLIC', 'OPERATOR', ?, ?, 0)",
                offer, supplier, product, category, longAgo, longAgo, longAgo);

        String importId = id(upload("price.csv", header() + "SK-1;Сок " + token + ";" + categoryName + ";12х1 л;8500;упаковка\n"));
        operator.client().get(imports() + "/" + importId + "/rows").andExpect(jsonPath("$.items[0].action").value("UPDATE"))
                .andExpect(jsonPath("$.items[0].existingOfferId").value(offer.toString()));
        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isOk());

        Map<String, Object> changed = jdbc.queryForMap("select * from offer where id = ?", offer);
        assertThat((BigDecimal) changed.get("price_amount")).isEqualByComparingTo("8500");
        assertThat(((Timestamp) changed.get("price_updated_at")).after(longAgo)).isTrue();
        assertThat(changed.get("title")).isEqualTo("Сок " + token);
        assertThat(changed.get("price_import_id")).isEqualTo(UUID.fromString(importId));
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ?", Integer.class, supplier)).isEqualTo(1);

        // the same price again: the offer is touched, the date of the price is not
        Timestamp datePrice = (Timestamp) changed.get("price_updated_at");
        String again = id(upload("price2.csv", header() + "SK-1;Сок " + token + ";" + categoryName + ";12х1 л;8500;упаковка\n"));
        publish(again, importVersion(again), UUID.randomUUID().toString()).andExpect(status().isOk());
        assertThat((Timestamp) jdbc.queryForMap("select * from offer where id = ?", offer).get("price_updated_at")).isEqualTo(datePrice);
    }

    @Test
    void anUncertainMatchIsPublishedForReview() throws Exception {
        UUID product = insertProduct("Йогурт " + token + " клубничный");
        String importId = id(upload("price.csv", header() + "A-1;Йогурт " + token + " клубничный 125 г;" + categoryName
                + ";12х125 г;9600;упаковка\n"));
        String rows = body(operator.client().get(imports() + "/" + importId + "/rows"));
        assertThat(JsonPath.<String>read(rows, "$.items[0].status")).isEqualTo("WARNING");
        assertThat(JsonPath.<String>read(rows, "$.items[0].issues[0].code")).isEqualTo("MATCH_UNCERTAIN");
        assertThat(JsonPath.<String>read(rows, "$.items[0].match.status")).isEqualTo("NEEDS_CONFIRMATION");
        assertThat(JsonPath.<String>read(rows, "$.items[0].match.candidates[0].productId")).isEqualTo(product.toString());
        UUID row = rowId(rows, 2);

        // a warning that nobody has acknowledged is not published
        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOTHING_TO_PUBLISH"));
        patch(importId, row, Map.of("acknowledged", true, "version", 0)).andExpect(jsonPath("$.status").value("WARNING"));
        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isOk());

        Map<String, Object> offer = jdbc.queryForMap("select * from offer where supplier_id = ?", supplier);
        assertThat(offer.get("product_id")).isEqualTo(product);
        assertThat(offer.get("match_status")).isEqualTo("NEEDS_CONFIRMATION");
        assertThat(offer.get("match_review")).isEqualTo("PENDING_REVIEW");
    }

    @Test
    void theProductOfARowIsChosenByAPersonAndAnUnreviewedOneOfAnotherSupplierIsRefused() throws Exception {
        UUID product = insertProduct("Сыр " + token + " твёрдый");
        UUID otherSupplier = insertSupplier(null, true);
        UUID unreviewed = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, review_status, created_by_supplier_id, created_at, "
                + "updated_at, version) values (?, ?, ?, 'KG', 'UNREVIEWED', ?, now(), now(), 0)", unreviewed, category,
                "Сыр " + token + " чужой", otherSupplier);
        String importId = id(upload("price.csv", header() + "A-1;Совсем другое " + token + ";" + categoryName + ";1 кг;1500;упаковка\n"));
        UUID row = rowId(body(operator.client().get(imports() + "/" + importId + "/rows")), 2);

        patch(importId, row, Map.of("productId", unreviewed.toString(), "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_REVIEWED"));
        patch(importId, row, Map.of("productId", UUID.randomUUID().toString(), "version", 0)).andExpect(status().isBadRequest());
        patch(importId, row, Map.of("productId", product.toString(), "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.match.productId").value(product.toString()))
                .andExpect(jsonPath("$.match.status").value("EXACT")).andExpect(jsonPath("$.status").value("VALID"));
        patch(importId, row, Map.of("version", 1, "action", "NOPE")).andExpect(status().isBadRequest());
        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isOk());
        assertThat(jdbc.queryForMap("select * from offer where supplier_id = ?", supplier).get("product_id")).isEqualTo(product);
    }

    @Test
    void cancellingClosesTheImportAndIsRepeatable() throws Exception {
        String importId = id(upload("price.csv", header() + "A-1;Квазар " + tok() + ";" + categoryName + ";12х1 л;9600;упаковка\n"));

        operator.client().delete(imports() + "/" + importId).andExpect(status().isNoContent());
        operator.client().delete(imports() + "/" + importId).andExpect(status().isNoContent());
        operator.client().get(imports() + "/" + importId).andExpect(jsonPath("$.status").value("CANCELLED"));
        publish(importId, importVersion(importId), UUID.randomUUID().toString()).andExpect(status().isConflict());
        put(importId, Map.of("headerRow", 1, "version", importVersion(importId), "mapping", Map.of("title", 0, "price", 3)))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from offer where supplier_id = ?", Integer.class, supplier)).isZero();
    }

    @Test
    void theSourceOfADemoSupplierIsDemoAndOfAnOrdinaryOneIsNot() throws Exception {
        UUID demo = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, source_label, is_demo, created_at, updated_at, version) "
                + "values (?, ?, now(), 'DEMO', 'Демо', true, now(), now(), 0)", demo, "Демо " + token);
        UUID withDemoSource = insertSupplier(null, true);
        jdbc.update("update supplier set source_kind = 'DEMO' where id = ?", withDemoSource);

        String demoImport = id(upload(demo, "price.csv", header() + "A-1;Квазар " + tok() + ";" + categoryName + ";12х1 л;9600;упаковка\n"));
        publish(demo, demoImport, importVersion(demo, demoImport), UUID.randomUUID().toString()).andExpect(status().isOk());
        String other = id(upload(withDemoSource, "price.csv", header() + "A-1;Квазар " + tok() + ";" + categoryName
                + ";12х1 л;9600;упаковка\n"));
        publish(withDemoSource, other, importVersion(withDemoSource, other), UUID.randomUUID().toString()).andExpect(status().isOk());

        Map<String, Object> demoOffer = jdbc.queryForMap("select * from offer where supplier_id = ?", demo);
        assertThat(demoOffer.get("source_kind")).isEqualTo("DEMO");
        assertThat(demoOffer.get("is_demo")).isEqualTo(true);
        // DEMO belongs to demo suppliers only
        Map<String, Object> ordinary = jdbc.queryForMap("select * from offer where supplier_id = ?", withDemoSource);
        assertThat(ordinary.get("source_kind")).isEqualTo("IMPORT");
        assertThat(ordinary.get("is_demo")).isEqualTo(false);

        // the database is shared: no demo row stays for the test of the demo base
        jdbc.update("delete from offer where supplier_id = ?", demo);
        jdbc.update("delete from price_import_row where price_import_id in (select id from price_import where supplier_id = ?)", demo);
        jdbc.update("delete from price_import where supplier_id = ?", demo);
        jdbc.update("delete from supplier where id = ?", demo);
    }

    // ------------------------------------------------------------------------------------------------ access

    @Test
    void aSupplierThatManagesItselfOrDoesNotExistIsNotFound() throws Exception {
        UUID cafe = createOrganization(operator, "Org " + token, "SUPPLIER");
        UUID managed = UUID.randomUUID();
        jdbc.update("insert into supplier (id, organization_id, name, source_kind, created_at, updated_at, version) "
                + "values (?, ?, ?, 'SUPPLIER', now(), now(), 0)", managed, cafe, "Управляемый " + token);

        for (UUID unreachable : List.of(managed, UUID.randomUUID())) {
            String base = "/api/admin/suppliers/" + unreachable + "/price-imports";
            operator.client().get(base).andExpect(status().isNotFound());
            operator.client().send(HttpMethod.POST, base, new ApiClient.FilePart("file", "p.csv", "text/csv",
                    (header() + "A;B;C;1;x\n").getBytes(StandardCharsets.UTF_8))).andExpect(status().isNotFound());
            operator.client().get(base + "/" + UUID.randomUUID()).andExpect(status().isNotFound());
        }
        // an import of another supplier is not found through this one
        UUID other = insertSupplier(null, true);
        String foreign = id(upload(other, "p.csv", header() + "A-1;Квазар " + tok() + ";" + categoryName + ";12х1 л;9600;упаковка\n"));
        operator.client().get(imports() + "/" + foreign).andExpect(status().isNotFound());
        operator.client().delete(imports() + "/" + foreign).andExpect(status().isNotFound());
    }

    @Test
    void everyRouteIsNotFoundForAUserWhoIsNotStaffAndUnauthorizedWithoutASession() throws Exception {
        String importId = id(upload("price.csv", header() + "A-1;Квазар " + tok() + ";" + categoryName + ";12х1 л;9600;упаковка\n"));
        long before = importVersion(importId);
        UUID row = rowId(body(operator.client().get(imports() + "/" + importId + "/rows")), 2);
        TestUser owner = registerAndLogin("import-not-staff");
        createOrganization(owner, "Org " + token, "SUPPLIER");
        ApiClient anonymous = newClient();
        String base = imports();
        FilePartHolder file = new FilePartHolder(header() + "A;B;C;1;x\n");

        for (ApiClient client : List.of(owner.client(), anonymous)) {
            boolean signedIn = client == owner.client();
            int expected = signedIn ? 404 : 401;
            check(client.get(base), expected);
            check(client.send(HttpMethod.POST, base, file.part()), expected);
            check(client.get(base + "/" + importId), expected);
            check(client.send(HttpMethod.PUT, base + "/" + importId + "/mapping",
                    Map.of("headerRow", 1, "version", 0, "mapping", Map.of("title", 0, "price", 3))), expected);
            check(client.get(base + "/" + importId + "/rows"), expected);
            check(client.patch(base + "/" + importId + "/rows/" + row, Map.of("acknowledged", true, "version", 0)), expected);
            check(client.post(base + "/" + importId + "/rows/bulk", Map.of("rowIds", List.of(row), "operation", "EXCLUDE")), expected);
            client.withHeader("Idempotency-Key", UUID.randomUUID().toString());
            check(client.post(base + "/" + importId + "/publish", Map.of("version", 0)), expected);
            check(client.delete(base + "/" + importId), expected);
            // a path that does not exist answers the same
            check(client.get("/api/admin/suppliers/" + UUID.randomUUID() + "/price-imports/" + UUID.randomUUID()), expected);
        }
        // nothing happened to the import
        operator.client().get(imports() + "/" + importId).andExpect(jsonPath("$.status").value("READY_FOR_REVIEW"))
                .andExpect(jsonPath("$.version").value(before));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private record FilePartHolder(String text) {
        ApiClient.FilePart part() {
            return new ApiClient.FilePart("file", "p.csv", "text/csv", text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void check(ResultActions result, int expected) throws Exception {
        result.andExpect(status().is(expected));
    }

    /** A word nobody else's data holds, so that a row is not taken for a product of another test. */
    private static String tok() {
        return "zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private static String header() {
        return "Артикул;Наименование;Категория;Фасовка;Цена;За\n";
    }

    private String imports() {
        return imports(supplier);
    }

    private static String imports(UUID supplierId) {
        return "/api/admin/suppliers/" + supplierId + "/price-imports";
    }

    private void grantOperator(UUID userId) {
        jdbc.update("insert into staff_member (user_id, role, created_at) values (?, 'OPERATOR', now())", userId);
    }

    /** A supplier that nobody manages, published. */
    private UUID insertSupplier(UUID organization, boolean published) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, organization_id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, ?, " + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, organization,
                "Поставщик " + UUID.randomUUID());
        return id;
    }

    private UUID insertProduct(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, created_at, updated_at, version) "
                + "values (?, ?, ?, 'KG', now(), now(), 0)", id, category, name);
        return id;
    }

    private ResultActions upload(String fileName, String text) throws Exception {
        return upload(supplier, fileName, text);
    }

    private ResultActions upload(UUID supplierId, String fileName, String text) throws Exception {
        return operator.client().send(HttpMethod.POST, imports(supplierId),
                new ApiClient.FilePart("file", fileName, "text/csv", text.getBytes(StandardCharsets.UTF_8)));
    }

    private ResultActions put(String importId, Object body) throws Exception {
        return operator.client().send(HttpMethod.PUT, imports() + "/" + importId + "/mapping", body);
    }

    private ResultActions patch(String importId, UUID row, Object body) throws Exception {
        return operator.client().patch(imports() + "/" + importId + "/rows/" + row, body);
    }

    private ResultActions bulk(String importId, List<String> rowIds, String operation) throws Exception {
        return operator.client().post(imports() + "/" + importId + "/rows/bulk", Map.of("rowIds", rowIds, "operation", operation));
    }

    private ResultActions publish(String importId, long version, String key) throws Exception {
        return publish(supplier, importId, version, key);
    }

    private ResultActions publish(UUID supplierId, String importId, long version, String key) throws Exception {
        operator.client().withHeader("Idempotency-Key", key);
        try {
            return operator.client().post(imports(supplierId) + "/" + importId + "/publish", Map.of("version", version));
        } finally {
            operator.client().withoutHeader("Idempotency-Key");
        }
    }

    private long importVersion(String importId) throws Exception {
        return importVersion(supplier, importId);
    }

    private long importVersion(UUID supplierId, String importId) throws Exception {
        return ((Number) JsonPath.read(body(operator.client().get(imports(supplierId) + "/" + importId)), "$.version")).longValue();
    }

    private static String id(ResultActions created) throws Exception {
        return JsonPath.read(body(created), "$.id");
    }

    /** The id of the row of this number, from a list of rows. */
    private static UUID rowId(String rows, int rowNumber) {
        List<String> ids = JsonPath.read(rows, "$.items[?(@.rowNumber==" + rowNumber + ")].id");
        return UUID.fromString(ids.getFirst());
    }
}
