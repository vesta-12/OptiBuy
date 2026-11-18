package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import kz.optibuy.catalog.imports.CellParsers;
import kz.optibuy.catalog.imports.CellParsers.PriceCell;
import kz.optibuy.catalog.imports.ColumnMapping;
import kz.optibuy.catalog.imports.ColumnMapping.PricePer;
import kz.optibuy.catalog.imports.HeaderMapper;
import kz.optibuy.catalog.imports.ImportFileException;
import kz.optibuy.catalog.imports.ImportParser;
import kz.optibuy.catalog.imports.MatchInfo;
import kz.optibuy.catalog.imports.PackText;
import kz.optibuy.catalog.imports.ParsedRow;
import kz.optibuy.catalog.imports.RowEvaluator;
import kz.optibuy.catalog.imports.RowEvaluator.Verdict;
import kz.optibuy.catalog.imports.RowIssue;
import kz.optibuy.catalog.imports.RowIssue.Code;
import kz.optibuy.catalog.imports.TableReader;
import kz.optibuy.catalog.imports.TableReader.Kind;
import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/**
 * The engine of the price list import without Spring: how a file is read, how the headers are understood, how a pack and a
 * price are read, and what each row is judged to be. A missing price is never 0, a price per box is never a price per piece.
 */
class PriceImportEngineTests {

    private static final UUID MILK = UUID.randomUUID();
    private static final Map<String, UUID> CATEGORIES = Map.of("молочная продукция", MILK, "сүт өнімдері", MILK);

    // ------------------------------------------------------------------------------------------------- CSV

    @Test
    void semicolonCsvInUtf8IsRead() throws Exception {
        TableReader.Table table = csv("Наименование;Артикул;Цена\nМолоко 1 л;ML-1;950\n", StandardCharsets.UTF_8, false);

        assertThat(table.rows()).hasSize(2);
        assertThat(table.rows().get(1)).containsExactly("Молоко 1 л", "ML-1", "950");
        assertThat(table.sheets()).isEmpty();
    }

    @Test
    void aUtf8ByteOrderMarkIsNotPartOfTheFirstHeader() throws Exception {
        TableReader.Table table = csv("Наименование,Цена\nКефир,700\n", StandardCharsets.UTF_8, true);

        assertThat(table.rows().getFirst().getFirst()).isEqualTo("Наименование");
        assertThat(table.rows().get(1)).containsExactly("Кефир", "700");
    }

    @Test
    void windows1251IsDetectedWhenTheBytesAreNotUtf8() throws Exception {
        TableReader.Table table = csv("Наименование;Цена\nСметана 20%;1200\n", Charset.forName("windows-1251"), false);

        assertThat(table.rows().get(1)).containsExactly("Сметана 20%", "1200");
    }

    @Test
    void theDelimiterIsFoundFromTheFirstLine() throws Exception {
        assertThat(csv("a,b,c\n1,2,3\n", StandardCharsets.UTF_8, false).rows().get(1)).containsExactly("1", "2", "3");
        assertThat(csv("a;b;c\n1;2;3\n", StandardCharsets.UTF_8, false).rows().get(1)).containsExactly("1", "2", "3");
        assertThat(csv("a\tb\tc\n1\t2\t3\n", StandardCharsets.UTF_8, false).rows().get(1)).containsExactly("1", "2", "3");
        // a comma inside quotes is not a delimiter, and a decimal comma does not turn a semicolon file into a comma file
        assertThat(csv("name;price\n\"Масло, 1 л\";\"1 250,50\"\n", StandardCharsets.UTF_8, false).rows().get(1))
                .containsExactly("Масло, 1 л", "1 250,50");
    }

    @Test
    void quotedNewlinesAndDoubledQuotesStayInTheirCell() throws Exception {
        TableReader.Table table = csv("a;b\n\"Строка\nвторая \"\"в кавычках\"\"\";2\n", StandardCharsets.UTF_8, false);

        assertThat(table.rows()).hasSize(2);
        assertThat(table.rows().get(1).getFirst()).isEqualTo("Строка вторая \"в кавычках\"");
    }

    // ------------------------------------------------------------------------------------------------- files that are not price lists

    @Test
    void theKindOfAFileIsFoundByItsContentAndItsName() {
        assertThat(TableReader.detect("price.csv", "a;b".getBytes(StandardCharsets.UTF_8))).isEqualTo(Kind.CSV);
        assertThat(TableReader.detect("price.xlsx", workbook(List.of(List.of("a"))))).isEqualTo(Kind.XLSX);
        assertThat(TableReader.detect("price.xlsx", "not a zip".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(TableReader.detect("price.csv", workbook(List.of(List.of("a"))))).isNull();
        assertThat(TableReader.detect("price.csv", new byte[] {'a', 0, 'b'})).isNull();
        assertThat(TableReader.detect("price.pdf", "%PDF-1.7".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(TableReader.detect("macro.xlsm", workbook(List.of(List.of("a"))))).isNull();
    }

    @Test
    void anEmptyFileOrAnUnreadableWorkbookIsRefusedWithACode() {
        assertThatThrownBy(() -> TableReader.read(Kind.CSV, "  \n \n".getBytes(StandardCharsets.UTF_8), null))
                .isInstanceOfSatisfying(ImportFileException.class, e -> assertThat(e.code()).isEqualTo("EMPTY_FILE"));
        byte[] broken = {'P', 'K', 3, 4, 1, 2, 3, 4, 5};
        assertThatThrownBy(() -> TableReader.read(Kind.XLSX, broken, null))
                .isInstanceOfSatisfying(ImportFileException.class, e -> assertThat(e.code()).isEqualTo("UNREADABLE_FILE"));
    }

    @Test
    void moreThanFiveThousandRowsIsRefused() throws Exception {
        StringBuilder text = new StringBuilder("Наименование;Цена\n");
        IntStream.rangeClosed(1, 5001).forEach(i -> text.append("Товар ").append(i).append(";100\n"));
        TableReader.Table table = TableReader.read(Kind.CSV, text.toString().getBytes(StandardCharsets.UTF_8), null);

        assertThatThrownBy(() -> ImportParser.parse(table, null, null, CATEGORIES))
                .isInstanceOfSatisfying(ImportFileException.class, e -> assertThat(e.code()).isEqualTo("TOO_MANY_ROWS"));
    }

    // ------------------------------------------------------------------------------------------------- XLSX

    @Test
    void anXlsxIsReadWithItsSheetsAndTheFormulaIsNotEvaluated() throws Exception {
        byte[] file;
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet prices = book.createSheet("Прайс");
            Row header = prices.createRow(0);
            header.createCell(0).setCellValue("Наименование");
            header.createCell(1).setCellValue("Цена");
            Row row = prices.createRow(1);
            row.createCell(0).setCellValue("Молоко");
            row.createCell(1).setCellValue(950.0);
            Row formula = prices.createRow(2);
            formula.createCell(0).setCellValue("Кефир");
            // never evaluated: the file holds no cached result for it, so the cell is empty, not 1000
            formula.createCell(1).setCellFormula("500+500");
            Row cached = prices.createRow(3);
            cached.createCell(0).setCellValue("Сметана");
            Cell result = cached.createCell(1);
            result.setCellFormula("400+400");
            // the test itself lets POI compute this one, so that the file holds a result; the reader must only read it
            book.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(result);
            book.createSheet("Архив").createRow(0).createCell(0).setCellValue("старое");
            book.write(out);
            file = out.toByteArray();
        }

        TableReader.Table table = TableReader.read(Kind.XLSX, file, null);

        assertThat(table.sheets()).containsExactly("Прайс", "Архив");
        assertThat(table.sheet()).isEqualTo("Прайс");
        assertThat(table.rows().get(1)).containsExactly("Молоко", "950");
        assertThat(table.rows().get(2)).containsExactly("Кефир", "");
        assertThat(table.rows().get(3)).containsExactly("Сметана", "800");
        assertThat(TableReader.read(Kind.XLSX, file, "Архив").rows().getFirst()).containsExactly("старое");
        assertThatThrownBy(() -> TableReader.read(Kind.XLSX, file, "Нет такого"))
                .isInstanceOfSatisfying(ImportFileException.class, e -> assertThat(e.code()).isEqualTo("SHEET_NOT_FOUND"));
    }

    @Test
    void numbersOfAnXlsxAreWrittenWithoutExponentOrTrailingZeros() throws Exception {
        byte[] file = workbook(List.of(List.of("Наименование", "Цена"), List.of("Масло", 12500.0), List.of("Соль", 99.5)));

        TableReader.Table table = TableReader.read(Kind.XLSX, file, null);

        assertThat(table.rows().get(1)).containsExactly("Масло", "12500");
        assertThat(table.rows().get(2)).containsExactly("Соль", "99.5");
    }

    // ------------------------------------------------------------------------------------------------- headers

    @Test
    void theHeaderIsFoundBelowAPreambleAndTheColumnsAreProposedFromWordsInThreeLanguages() throws Exception {
        TableReader.Table table = csv("""
                ТОО «Поставщик»;;;
                Прайс-лист на ноябрь;;;
                Артикул;Наименование товара;Производитель;Фасовка;Цена за упаковку;Остаток
                A-1;Молоко 1 л;Фермер;12х1 л;9600;да
                """, StandardCharsets.UTF_8, false);

        ImportParser.Outcome outcome = ImportParser.parse(table, null, null, CATEGORIES);

        assertThat(outcome.headerRow()).isEqualTo(3);
        ColumnMapping mapping = outcome.mapping();
        assertThat(mapping.sku()).isZero();
        assertThat(mapping.title()).isEqualTo(1);
        assertThat(mapping.brand()).isEqualTo(2);
        assertThat(mapping.packText()).isEqualTo(3);
        assertThat(mapping.price()).isEqualTo(4);
        assertThat(mapping.availability()).isEqualTo(5);
        assertThat(mapping.pricePer()).isEqualTo(new PricePer(null, "PACK"));
        assertThat(outcome.columns()).extracting(column -> column.header()).containsExactly("Артикул", "Наименование товара",
                "Производитель", "Фасовка", "Цена за упаковку", "Остаток");
        assertThat(outcome.lines()).hasSize(1);

        assertThat(HeaderMapper.suggest(List.of("Атауы", "Баға", "Санат"))).hasValueSatisfying(
                kazakh -> assertThat(kazakh).extracting(ColumnMapping::title, ColumnMapping::price, ColumnMapping::category)
                        .containsExactly(0, 1, 2));
        assertThat(HeaderMapper.suggest(List.of("Name", "Price", "Category", "Brand", "SKU", "Stock"))).hasValueSatisfying(
                english -> assertThat(english).extracting(ColumnMapping::title, ColumnMapping::price, ColumnMapping::category,
                        ColumnMapping::brand, ColumnMapping::sku, ColumnMapping::availability).containsExactly(0, 1, 2, 3, 4, 5));
    }

    @Test
    void withoutATitleOrAPriceColumnNoMappingIsProposed() throws Exception {
        TableReader.Table table = csv("Колонка А;Колонка Б\nмолоко;950\n", StandardCharsets.UTF_8, false);

        ImportParser.Outcome outcome = ImportParser.parse(table, null, null, CATEGORIES);

        assertThat(outcome.mapping()).isNull();
        assertThat(outcome.lines()).isEmpty();
        assertThat(outcome.columns()).hasSize(2);
        assertThat(outcome.columns().getFirst().samples()).containsExactly("молоко");
    }

    // ------------------------------------------------------------------------------------------------- packs

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            6х1 л          | CRATE  | 6  | 1   | L
            6 x 1л         | CRATE  | 6  | 1   | L
            6×1 л          | CRATE  | 6  | 1   | L
            ящик 12х0,5 л  | CRATE  | 12 | 0.5 | L
            короб 24 x 0.33 л | BOX | 24 | 0.33 | L
            12 бут. по 1 л | CRATE  | 12 | 1   | L
            мешок 25 кг    | BAG    | 1  | 25  | KG
            Мешок 25кг     | BAG    | 1  | 25  | KG
            1 кг           | PACK   | 1  | 1   | KG
            500 мл         | PACK   | 1  | 500 | ML
            250 г          | PACK   | 1  | 250 | G
            10 шт          | PACK   | 1  | 10  | PCS
            1 шт           | PIECE  | 1  | 1   | PCS
            шт             | PIECE  | 1  | 1   | PCS
            пучок          | BUNCH  | 1  | 1   | BUNCH
            бутылка 1 л    | BOTTLE | 1  | 1   | L
            ящик 6 кг      | CRATE  | 1  | 6   | KG
            """)
    void aPackTextIsReadIntoItsParts(String text, PackKind kind, int count, String value, MeasureUnit unit) {
        PackText.Result result = PackText.parse(text);

        assertThat(result.pack()).isNotNull();
        assertThat(result.pack().kind()).isEqualTo(kind);
        assertThat(result.pack().innerCount()).isEqualTo(count);
        assertThat(result.pack().content()).isEqualTo(new Quantity(new BigDecimal(value), unit));
        assertThat(result.pack().label()).isEqualTo(text.strip().replaceAll("\\s+", " "));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            короб
            ящик
            25
            много
            0 кг
            6х л
            """)
    void aPackTextThatIsNotUnderstoodGivesNoPack(String text) {
        assertThat(PackText.parse(text).pack()).isNull();
    }

    @Test
    void aWordThatIsNotAUnitIsAnUnknownUnitNotAGuess() {
        PackText.Result result = PackText.parse("25 фунтов");

        assertThat(result.pack()).isNull();
        assertThat(result.unitUnknown()).isTrue();
    }

    // ------------------------------------------------------------------------------------------------- prices

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            9600       | 9600.00
            9 600      | 9600.00
            9600,5     | 9600.50
            9 600,50   | 9600.50
            9,600.50   | 9600.50
            9.600      | 9600.00
            1.250.000  | 1250000.00
            1 250 ₸    | 1250.00
            450 тг     | 450.00
            0.5        | 0.50
            """)
    void aPriceIsReadWhateverTheSeparators(String text, String expected) {
        PriceCell cell = CellParsers.price(text);

        assertThat(cell.state()).isEqualTo(PriceCell.State.AMOUNT);
        assertThat(cell.amount()).isEqualTo(Money.of(expected, Money.KZT));
    }

    @Test
    void anEmptyPriceIsMissingNotZeroAndATextIsNotANumber() {
        assertThat(CellParsers.price("").state()).isEqualTo(PriceCell.State.MISSING);
        assertThat(CellParsers.price("   ").state()).isEqualTo(PriceCell.State.MISSING);
        assertThat(CellParsers.price("-").state()).isEqualTo(PriceCell.State.MISSING);
        assertThat(CellParsers.price("договорная").state()).isEqualTo(PriceCell.State.NOT_A_NUMBER);
        assertThat(CellParsers.price("1,2,3x").state()).isEqualTo(PriceCell.State.NOT_A_NUMBER);
        // a price finer than a tiyn is refused, not rounded
        assertThat(CellParsers.price("10.1234").state()).isEqualTo(PriceCell.State.NOT_A_NUMBER);
    }

    @Test
    void availabilityIsNeverAssumed() {
        assertThat(CellParsers.availability("в наличии")).isEqualTo(Availability.CONFIRMED);
        assertThat(CellParsers.availability("12")).isEqualTo(Availability.CONFIRMED);
        assertThat(CellParsers.availability("нет")).isEqualTo(Availability.ABSENT);
        assertThat(CellParsers.availability("0")).isEqualTo(Availability.ABSENT);
        assertThat(CellParsers.availability("")).isEqualTo(Availability.UNKNOWN);
        assertThat(CellParsers.availability("под заказ")).isEqualTo(Availability.UNKNOWN);
    }

    // ------------------------------------------------------------------------------------------------- rows

    private static final String HEADER = "Артикул;Наименование;Категория;Фасовка;Цена;За\n";

    private static List<ParsedRow> rows(String header, String... lines) throws Exception {
        TableReader.Table table = csv(header + String.join("\n", lines) + "\n", StandardCharsets.UTF_8, false);
        ImportParser.Outcome outcome = ImportParser.parse(table, null, null, CATEGORIES);
        assertThat(outcome.mapping()).isNotNull();
        return outcome.lines().stream().map(ImportParser.Line::parsed).collect(Collectors.toList());
    }

    private static Verdict judge(ParsedRow row) {
        return RowEvaluator.evaluate(row, MatchInfo.none(), row.duplicateOf() != null, false, null);
    }

    private static List<Code> codes(Verdict verdict) {
        return verdict.issues().stream().map(RowIssue::code).toList();
    }

    @Test
    void aGoodRowIsValid() throws Exception {
        ParsedRow row = rows(HEADER, "ML-1;Молоко 3,2 % 1 л;Молочная продукция;12х1 л;9600;упаковка").getFirst();

        Verdict verdict = judge(row);

        assertThat(verdict.status()).isEqualTo("VALID");
        assertThat(verdict.issues()).isEmpty();
        assertThat(verdict.action()).isEqualTo("CREATE");
        assertThat(row.categoryId()).isEqualTo(MILK);
        assertThat(row.sku()).isEqualTo("ML-1");
        assertThat(row.pack()).isEqualTo(new PackSpec(PackKind.CRATE, 12, new Quantity(BigDecimal.ONE, MeasureUnit.L), "12х1 л"));
        assertThat(row.price()).isEqualTo(Price.known(Money.of("9600", Money.KZT), PriceBasis.PACK));
    }

    @Test
    void aMissingPriceIsAnErrorUntilItIsAcceptedAndNeverBecomesZero() throws Exception {
        ParsedRow row = rows(HEADER, "T-6;Помидоры;Молочная продукция;ящик 6 кг;;упаковка").getFirst();

        Verdict verdict = judge(row);

        assertThat(row.price()).isEqualTo(Price.unknown(PriceBasis.PACK));
        assertThat(row.price().isKnown()).isFalse();
        assertThat(codes(verdict)).containsExactly(Code.PRICE_MISSING);
        assertThat(verdict.status()).isEqualTo("ERROR");
        assertThat(verdict.publishable(true)).isFalse();

        Verdict accepted = RowEvaluator.evaluate(row, MatchInfo.none(), false, true, null);

        assertThat(accepted.status()).isEqualTo("WARNING");
        assertThat(accepted.publishable(true)).isTrue();
        assertThat(accepted.publishable(false)).isFalse();
    }

    @Test
    void aPriceThatIsNotANumberKeepsTheTextAndGivesNoPrice() throws Exception {
        ParsedRow row = rows(HEADER, "P-25;Картофель;Молочная продукция;мешок 25 кг;договорная;упаковка").getFirst();

        Verdict verdict = judge(row);

        assertThat(row.price()).isNull();
        assertThat(row.priceText()).isEqualTo("договорная");
        assertThat(verdict.issues()).containsExactly(new RowIssue(Code.PRICE_NOT_NUMBER, "price", "договорная"));
        assertThat(verdict.status()).isEqualTo("ERROR");
        assertThat(verdict.action()).isEqualTo("SKIP");
    }

    @Test
    void zeroAndNegativePricesAreSuspiciousAndAreNotKept() throws Exception {
        List<ParsedRow> parsed = rows(HEADER, "A;Товар А;Молочная продукция;1 кг;0;упаковка",
                "B;Товар Б;Молочная продукция;1 кг;-50;упаковка");

        for (ParsedRow row : parsed) {
            assertThat(row.price()).isNull();
            assertThat(codes(judge(row))).containsExactly(Code.VALUE_SUSPICIOUS);
            assertThat(judge(row).status()).isEqualTo("ERROR");
        }
    }

    @Test
    void aVeryLargePriceIsAWarningToLookAt() throws Exception {
        ParsedRow row = rows(HEADER, "A;Товар;Молочная продукция;1 кг;10000001;упаковка").getFirst();

        Verdict verdict = judge(row);

        assertThat(codes(verdict)).containsExactly(Code.VALUE_SUSPICIOUS);
        assertThat(verdict.status()).isEqualTo("WARNING");
    }

    @Test
    void aBoxPriceStaysAPackPriceAndNeverBecomesAPiecePrice() throws Exception {
        ParsedRow box = rows(HEADER, "A;Масло;Молочная продукция;12х1 л;14000;короб").getFirst();
        ParsedRow perLitre = rows(HEADER, "B;Масло;Молочная продукция;12х1 л;1200;л").getFirst();

        assertThat(box.price().per()).isEqualTo(PriceBasis.PACK);
        assertThat(box.price().amount()).isEqualTo(Money.of("14000", Money.KZT));
        assertThat(judge(box).status()).isEqualTo("VALID");
        assertThat(perLitre.price().per()).isEqualTo(PriceBasis.L);
        assertThat(judge(perLitre).status()).isEqualTo("VALID");
    }

    @Test
    void whenThePriceIsNotSaidToBeForABoxOrAUnitTheRowAsksAPerson() throws Exception {
        ParsedRow row = rows("Наименование;Категория;Фасовка;Цена\n", "Масло;Молочная продукция;12х1 л;14000").getFirst();

        Verdict verdict = judge(row);

        // the price is kept per pack, as the only thing that is not a guess, and the row asks
        assertThat(row.price().per()).isEqualTo(PriceBasis.PACK);
        assertThat(codes(verdict)).containsExactly(Code.PRICE_BASIS_AMBIGUOUS);
        assertThat(verdict.status()).isEqualTo("ERROR");
        // an acknowledgement does not help: only an explicit basis (PATCH of the price) ends the note
        Verdict acknowledged = RowEvaluator.evaluate(row, MatchInfo.none(), false, true, null);
        assertThat(acknowledged.status()).isEqualTo("ERROR");
        assertThat(acknowledged.publishable(true)).isFalse();

        ParsedRow noPack = rows("Наименование;Категория;Цена\n", "Масло;Молочная продукция;14000").getFirst();
        assertThat(codes(judge(noPack))).contains(Code.PRICE_BASIS_AMBIGUOUS, Code.PACK_UNPARSED);
        assertThat(judge(noPack).status()).isEqualTo("ERROR");
    }

    @Test
    void aBasisThatDoesNotFitThePackIsAnError() throws Exception {
        ParsedRow row = rows(HEADER, "A;Масло;Молочная продукция;12х1 л;100;кг").getFirst();

        Verdict verdict = judge(row);

        assertThat(verdict.issues()).containsExactly(new RowIssue(Code.PRICE_BASIS_AMBIGUOUS, "price", "KG"));
        assertThat(verdict.status()).isEqualTo("ERROR");
    }

    @Test
    void anUnknownBasisWordIsAnUnknownUnit() throws Exception {
        ParsedRow row = rows(HEADER, "A;Масло;Молочная продукция;1 л;100;ведро").getFirst();

        assertThat(codes(judge(row))).contains(Code.UNIT_UNKNOWN);
        assertThat(judge(row).status()).isEqualTo("ERROR");
    }

    @Test
    void aPackThatIsNotUnderstoodIsAnError() throws Exception {
        ParsedRow row = rows(HEADER, "A;Масло подсолнечное;Молочная продукция;короб;14000;упаковка").getFirst();

        assertThat(row.pack()).isNull();
        assertThat(codes(judge(row))).containsExactly(Code.PACK_UNPARSED);
        assertThat(judge(row).status()).isEqualTo("ERROR");
    }

    @Test
    void aCategoryThatIsNotInTheDictionaryIsAnError() throws Exception {
        ParsedRow named = rows(HEADER, "A;Товар;Космические товары;1 кг;100;упаковка").getFirst();
        ParsedRow without = rows("Наименование;Фасовка;Цена;За\n", "Товар;1 кг;100;упаковка").getFirst();

        assertThat(codes(judge(named))).containsExactly(Code.CATEGORY_UNKNOWN);
        assertThat(named.notes()).extracting(RowIssue::argument).containsExactly("Космические товары");
        assertThat(codes(judge(without))).containsExactly(Code.CATEGORY_UNKNOWN);
        assertThat(judge(without).status()).isEqualTo("ERROR");
    }

    @Test
    void aRepeatedRowIsExcludedAndNamesTheFirstOne() throws Exception {
        List<ParsedRow> parsed = rows(HEADER, "ML-1;Молоко;Молочная продукция;1 л;900;упаковка",
                "ML-2;Кефир;Молочная продукция;1 л;800;упаковка", "ml-1;Молоко;Молочная продукция;1 л;900;упаковка");

        assertThat(parsed.get(0).duplicateOf()).isNull();
        assertThat(parsed.get(2).duplicateOf()).isEqualTo(2);
        Verdict verdict = judge(parsed.get(2));
        assertThat(verdict.status()).isEqualTo("EXCLUDED");
        assertThat(codes(verdict)).containsExactly(Code.DUPLICATE_ROW);
        assertThat(verdict.publishable(true)).isFalse();
    }

    @Test
    void anUncertainMatchIsAWarningThatNeedsAcknowledgement() throws Exception {
        ParsedRow row = rows(HEADER, "ML-1;Молоко;Молочная продукция;1 л;900;упаковка").getFirst();
        MatchInfo uncertain = new MatchInfo(UUID.randomUUID(), "Молоко 3,2 %", MatchInfo.STATUS_NEEDS_CONFIRMATION,
                List.of(new MatchInfo.Candidate(UUID.randomUUID(), "Молоко 3,2 %")), true);

        Verdict verdict = RowEvaluator.evaluate(row, uncertain, false, false, null);

        assertThat(codes(verdict)).containsExactly(Code.MATCH_UNCERTAIN);
        assertThat(verdict.status()).isEqualTo("WARNING");
        assertThat(verdict.publishable(false)).isFalse();
        assertThat(RowEvaluator.evaluate(row, uncertain, false, true, null).publishable(true)).isTrue();
    }

    @Test
    void anExistingOfferMakesTheActionAnUpdateUnlessACreateWasChosen() throws Exception {
        ParsedRow row = rows(HEADER, "ML-1;Молоко;Молочная продукция;1 л;900;упаковка").getFirst();
        UUID existing = UUID.randomUUID();

        Verdict update = RowEvaluator.evaluate(row, MatchInfo.none(), false, false, existing);
        Verdict create = RowEvaluator.evaluate(row.withPreferCreate(true), MatchInfo.none(), false, false, existing);

        assertThat(update.action()).isEqualTo("UPDATE");
        assertThat(update.existingOfferId()).isEqualTo(existing);
        assertThat(create.action()).isEqualTo("CREATE");
        assertThat(create.existingOfferId()).isNull();
    }

    @Test
    void correctingAFieldEndsTheNotesAboutIt() throws Exception {
        ParsedRow row = rows(HEADER, "A;Масло;Молочная продукция;короб;100;упаковка").getFirst();
        assertThat(judge(row).status()).isEqualTo("ERROR");

        ParsedRow fixed = row.withPack(PackText.parse("12х1 л").pack()).withoutNotesAbout("pack");

        assertThat(judge(fixed).status()).isEqualTo("VALID");
    }

    @Test
    void aRowKeepsEveryCellOfTheFileUnderItsHeader() throws Exception {
        TableReader.Table table = csv(HEADER + "ML-1;Молоко;Молочная продукция;1 л;900;упаковка\n", StandardCharsets.UTF_8, false);

        ImportParser.Line line = ImportParser.parse(table, null, null, CATEGORIES).lines().getFirst();

        assertThat(line.rowNumber()).isEqualTo(2);
        assertThat(line.raw()).containsEntry("Артикул", "ML-1").containsEntry("Цена", "900").containsEntry("За", "упаковка");
    }

    @Test
    void everyTextOfAnIssueIsInBothLanguages() throws Exception {
        List<String> keys = List.of("IMPORT.priceMissing", "IMPORT.priceNotNumber", "IMPORT.priceBasisAmbiguous",
                "IMPORT.priceBasisMismatch", "IMPORT.packUnparsed", "IMPORT.unitUnknown", "IMPORT.categoryUnknown",
                "IMPORT.categoryNotFound", "IMPORT.duplicateRow", "IMPORT.matchUncertain", "IMPORT.suspiciousPrice",
                "IMPORT.suspiciousTitle", "IMPORT.suspiciousValue", "NOT_FOUND.priceImport", "NOT_FOUND.importRow",
                "CONFLICT.importState", "CONFLICT.importPublished", "NOTHING_TO_PUBLISH");
        for (String bundle : List.of("messages_ru.properties", "messages_kk.properties")) {
            java.util.Properties texts = new java.util.Properties();
            try (var in = new java.io.InputStreamReader(getClass().getClassLoader().getResourceAsStream(bundle), StandardCharsets.UTF_8)) {
                texts.load(in);
            }
            assertThat(texts.stringPropertyNames()).as(bundle).containsAll(keys);
        }
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private static TableReader.Table csv(String text, Charset charset, boolean bom) throws ImportFileException {
        byte[] body = text.getBytes(charset);
        if (bom) {
            byte[] withBom = new byte[body.length + 3];
            withBom[0] = (byte) 0xEF;
            withBom[1] = (byte) 0xBB;
            withBom[2] = (byte) 0xBF;
            System.arraycopy(body, 0, withBom, 3, body.length);
            body = withBom;
        }
        return TableReader.read(Kind.CSV, body, null);
    }

    private static byte[] workbook(List<? extends List<?>> rows) {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Лист1");
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r);
                for (int c = 0; c < rows.get(r).size(); c++) {
                    Cell cell = row.createCell(c);
                    Object value = rows.get(r).get(c);
                    if (value instanceof Number number) {
                        cell.setCellValue(number.doubleValue());
                    } else {
                        cell.setCellValue(String.valueOf(value));
                    }
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
