package kz.optibuy.sourcing.service.match;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The dictionary of {@code sourcing/lexicon.tsv}: for every category slug the synonyms (Russian and Kazakh, colloquial
 * forms), the phrases to search 2GIS with, the stems of rubric names that confirm the category and the rubrics of
 * businesses that are not suppliers. The file is the only place where this knowledge lives; the classifier learns from it.
 */
public final class Lexicon {

    static final String RESOURCE = "/sourcing/lexicon.tsv";

    /** One row of the file. {@code rubricStems} and {@code foreignStems} are already stems of the normalizer. */
    public record Entry(String slug, List<String> synonyms, List<String> twoGisQueries, List<String> rubricStems,
            List<String> foreignStems) {

        public Entry {
            synonyms = List.copyOf(synonyms);
            twoGisQueries = List.copyOf(twoGisQueries);
            rubricStems = List.copyOf(rubricStems);
            foreignStems = List.copyOf(foreignStems);
        }
    }

    private final Map<String, Entry> bySlug;

    private Lexicon(Map<String, Entry> bySlug) {
        this.bySlug = bySlug;
    }

    /** @throws IllegalStateException the file is missing or a row is broken: the application must not start without it */
    public static Lexicon load() {
        try (InputStream in = Lexicon.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + RESOURCE);
            }
            return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Lexicon parse(BufferedReader reader) throws IOException {
        Map<String, Entry> entries = new LinkedHashMap<>();
        String line;
        int number = 0;
        while ((line = reader.readLine()) != null) {
            number++;
            if (line.isBlank() || line.startsWith("#") || line.startsWith("slug\t")) {
                continue;
            }
            String[] cells = line.split("\t", -1);
            if (cells.length != 5 || cells[0].isBlank()) {
                throw new IllegalStateException("lexicon.tsv line " + number + ": five tab-separated columns expected");
            }
            Entry entry = new Entry(cells[0].strip(), list(cells[1]), list(cells[2]),
                    list(cells[3]).stream().map(QueryNormalizer::stem).toList(),
                    list(cells[4]).stream().map(word -> QueryNormalizer.stems(word).stream().findFirst().orElse(word)).toList());
            if (entries.put(entry.slug(), entry) != null) {
                throw new IllegalStateException("lexicon.tsv line " + number + ": slug listed twice");
            }
        }
        return new Lexicon(entries);
    }

    public List<Entry> entries() {
        return List.copyOf(bySlug.values());
    }

    public Optional<Entry> entry(String slug) {
        return Optional.ofNullable(bySlug.get(slug));
    }

    private static List<String> list(String cell) {
        List<String> items = new ArrayList<>();
        for (String item : cell.split(",")) {
            String value = item.strip();
            if (!value.isEmpty()) {
                items.add(value);
            }
        }
        return items;
    }
}
