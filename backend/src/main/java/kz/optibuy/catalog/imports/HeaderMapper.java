package kz.optibuy.catalog.imports;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import kz.optibuy.catalog.imports.ColumnMapping.PricePer;

/**
 * Finds the header of a price list and proposes which column is what, from the words of the header (Russian, Kazakh,
 * English). The proposal is only a proposal: a person confirms it. A file whose title or price column is not found
 * gets no proposal at all ({@code NEEDS_MAPPING}), a half-guessed one would be worse.
 */
public final class HeaderMapper {

    /** How far down the header is looked for. */
    private static final int HEADER_SEARCH_ROWS = 30;

    private static final Pattern PRICE_PER = Pattern.compile(
            "^(?:за|ед(?:иница)?\\.? (?:цены|измерения|изм)|ед\\.? ?изм\\.?|единица|ед|цена за единицу|баға бірлігі|өлшем бірлігі|price per|per|unit)$");
    private static final Pattern SKU = Pattern.compile(
            "(?:артикул|арт\\b|код|sku|article|code|штрихкод|баркод)");
    private static final Pattern TITLE = Pattern.compile(
            "(?:наименование|название|товар|продукт|номенклатура|позиция|атауы|тауар|өнім|name|title|product|item|description)");
    private static final Pattern BRAND = Pattern.compile(
            "(?:бренд|марка|производитель|торговая марка|өндіруші|брэнд|brand|manufacturer|producer)");
    private static final Pattern CATEGORY = Pattern.compile(
            "(?:категория|группа|раздел|рубрика|санат|топ\\b|category|group|section)");
    private static final Pattern PRICE = Pattern.compile(
            "(?:цена|стоимость|прайс|баға|құны|price|cost|сумма)");
    private static final Pattern PACK = Pattern.compile(
            "(?:фасовка|упаковка|вес\\b|объем|масса|тара|орам|салмақ|pack|packaging|size|volume|weight)");
    private static final Pattern AVAILABILITY = Pattern.compile(
            "(?:наличие|остаток|остатки|склад|қалдық|барлығы|stock|availability|qty|кол-во|количество)");

    private HeaderMapper() {
    }

    /** The 0-based index of the header row: the first row (near the top) that names a title and a price, else the first with text. */
    public static int detectHeaderRow(List<List<String>> rows) {
        int firstWithText = -1;
        for (int i = 0; i < Math.min(rows.size(), HEADER_SEARCH_ROWS); i++) {
            List<String> row = rows.get(i);
            if (row.stream().allMatch(String::isBlank)) {
                continue;
            }
            if (firstWithText < 0) {
                firstWithText = i;
            }
            if (suggest(row).isPresent()) {
                return i;
            }
        }
        return Math.max(firstWithText, 0);
    }

    /** A mapping if both the title and the price are found in the headers. */
    public static Optional<ColumnMapping> suggest(List<String> headers) {
        List<String> names = headers.stream().map(HeaderMapper::normalize).toList();
        Set<Integer> used = new HashSet<>();
        PricePer pricePer = null;
        Integer perColumn = take(names, used, PRICE_PER);
        if (perColumn != null) {
            pricePer = new PricePer(perColumn, null);
        }
        Integer sku = take(names, used, SKU);
        Integer title = take(names, used, TITLE);
        Integer brand = take(names, used, BRAND);
        Integer category = take(names, used, CATEGORY);
        Integer price = take(names, used, PRICE);
        Integer pack = take(names, used, PACK);
        Integer availability = take(names, used, AVAILABILITY);
        if (title == null || price == null) {
            return Optional.empty();
        }
        if (pricePer == null) {
            pricePer = fixedFromHeader(names.get(price));
        }
        return Optional.of(new ColumnMapping(title, sku, brand, category, pack, null, null, null, null, price, pricePer,
                availability, null));
    }

    /** «Цена за кг», «Цена за упаковку»: the header itself says what the price is for. */
    private static PricePer fixedFromHeader(String priceHeader) {
        int at = priceHeader.indexOf(" за ");
        String tail = at >= 0 ? priceHeader.substring(at + 1) : priceHeader.startsWith("за ") ? priceHeader : null;
        if (tail == null) {
            return null;
        }
        return CellParsers.basis(tail).filter(cell -> !cell.unknown() && cell.basis() != null)
                .map(cell -> new PricePer(null, cell.basis().name())).orElse(null);
    }

    private static Integer take(List<String> names, Set<Integer> used, Pattern pattern) {
        for (int i = 0; i < names.size(); i++) {
            if (!used.contains(i) && !names.get(i).isEmpty() && pattern.matcher(names.get(i)).find()) {
                used.add(i);
                return i;
            }
        }
        return null;
    }

    static String normalize(String header) {
        String lower = header == null ? "" : header.toLowerCase(Locale.ROOT).replace('ё', 'е').replace(' ', ' ');
        return lower.replaceAll("[^\\p{L}\\p{N}/\\-]+", " ").replaceAll("\\s+", " ").strip();
    }
}
