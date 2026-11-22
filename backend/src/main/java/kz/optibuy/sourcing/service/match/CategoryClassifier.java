package kz.optibuy.sourcing.service.match;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import kz.optibuy.catalog.VerifiedProductNames;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.sourcing.service.match.CategoryModel.Document;
import kz.optibuy.sourcing.service.match.CategoryModel.Prediction;

/**
 * The category of a request, without an LLM: the {@link CategoryModel} trained on the lexicon (synonyms with weight 3, the
 * phrases for 2GIS with weight 2) and on the names of the verified products of the catalog with their categories (weight 1:
 * ready labelled data). The model is built on first use, rebuilt by {@link #retrain()} (every hour, see
 * {@code SourcingConfig}) and swapped in as a whole, so a request never sees a half-built model. A failure to read the
 * catalog leaves the model of the lexicon alone.
 */
public final class CategoryClassifier {

    static final double SYNONYM_WEIGHT = 3;
    static final double PHRASE_WEIGHT = 2;
    static final double CATALOG_WEIGHT = 1;

    private static final Logger log = LoggerFactory.getLogger(CategoryClassifier.class);

    private final Lexicon lexicon;
    private final Supplier<List<Document>> catalogDocuments;
    private volatile CategoryModel model;

    public CategoryClassifier(Lexicon lexicon, VerifiedProductNames products, CategoryDirectory categories) {
        this(lexicon, () -> catalogDocuments(products, categories));
    }

    /** For tests and for a deployment without a database: the extra documents come from the supplier. */
    CategoryClassifier(Lexicon lexicon, Supplier<List<Document>> catalogDocuments) {
        this.lexicon = lexicon;
        this.catalogDocuments = catalogDocuments;
    }

    /** The probable category slug of the query, or empty if the model is not sure. */
    public Optional<Prediction> classify(String query) {
        return current().classify(query);
    }

    /** The lexicon row of a slug: the 2GIS phrases and the rubric words of the category. */
    public Optional<Lexicon.Entry> entry(String slug) {
        return lexicon.entry(slug);
    }

    /** Builds a new model from the lexicon and the catalog and swaps it in. */
    public void retrain() {
        model = build();
    }

    private CategoryModel current() {
        CategoryModel built = model;
        if (built == null) {
            synchronized (this) {
                if (model == null) {
                    model = build();
                }
                built = model;
            }
        }
        return built;
    }

    private CategoryModel build() {
        List<Document> documents = new ArrayList<>(lexiconDocuments(lexicon));
        try {
            documents.addAll(catalogDocuments.get());
        } catch (RuntimeException e) {
            log.warn("The catalog was not read for the classifier, the lexicon alone is used: {}", e.getClass().getSimpleName());
        }
        return CategoryModel.train(documents);
    }

    /** The documents of the lexicon alone: what the accuracy test trains on. */
    public static List<Document> lexiconDocuments(Lexicon lexicon) {
        List<Document> documents = new ArrayList<>();
        for (Lexicon.Entry entry : lexicon.entries()) {
            entry.synonyms().forEach(synonym -> documents.add(new Document(entry.slug(), synonym, SYNONYM_WEIGHT)));
            entry.twoGisQueries().forEach(phrase -> documents.add(new Document(entry.slug(), phrase, PHRASE_WEIGHT)));
        }
        return documents;
    }

    private static List<Document> catalogDocuments(VerifiedProductNames products, CategoryDirectory categories) {
        Map<UUID, String> slugs = new HashMap<>();
        categories.selectableIdsBySlug().forEach((slug, id) -> slugs.put(id, slug));
        List<Document> documents = new ArrayList<>();
        for (VerifiedProductNames.Name name : products.list()) {
            String slug = slugs.get(name.categoryId());
            if (slug == null) {
                continue;
            }
            documents.add(new Document(slug, name.nameRu(), CATALOG_WEIGHT));
            if (name.nameKk() != null) {
                documents.add(new Document(slug, name.nameKk(), CATALOG_WEIGHT));
            }
        }
        return documents;
    }
}
