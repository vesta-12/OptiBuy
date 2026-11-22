package kz.optibuy.sourcing.service.match;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Multinomial naive Bayes with Laplace smoothing over word stems and character 3-grams with word boundary marks
 * ({@code ^мо}, {@code мол}, ..., {@code ка$}). The 3-grams are the "by syllables" part: they survive typos and word forms
 * ("молочка" is close to "молочная"). The model is immutable; a new one is built and swapped in as a whole.
 * <p>
 * Priors are equal: the lexicon has more synonyms for some categories than for others, and that must not tilt the answer.
 * The posterior is computed from the log-likelihood divided by a power (0.35) of the number of features, because plain
 * naive Bayes is far too sure of itself when a text has many correlated features (the 3-grams of one word). The query is
 * accepted only if the best category has a posterior of at least {@link #MIN_POSTERIOR} and at least one word of the query
 * is known ({@link #KNOWN_WORD_SHARE}): a query about nails has none. A word the model has never seen does not count against
 * the query: "йогурт греческий" is about yogurt.
 */
public final class CategoryModel {

    /** What the model says about a query. */
    public record Prediction(String slug, double posterior, int knownWords) {
    }

    /** A training text with its category and weight (a lexicon synonym counts more than a catalog name). */
    public record Document(String slug, String text, double weight) {
    }

    static final double MIN_POSTERIOR = 0.6;
    /** A word is known if its stem was seen or at least this share of its 3-grams was. */
    static final double KNOWN_WORD_SHARE = 0.5;
    private static final double ALPHA = 1.0;
    /** A stem counts three times a 3-gram: a whole known word says more than one of its pieces. */
    private static final int STEM_WEIGHT = 3;
    private static final double TEMPER = 0.35;

    private final List<String> slugs;
    private final Map<String, Integer> featureIndex;
    private final double[][] logProbability; // [class][feature]

    private CategoryModel(List<String> slugs, Map<String, Integer> featureIndex, double[][] logProbability) {
        this.slugs = slugs;
        this.featureIndex = featureIndex;
        this.logProbability = logProbability;
    }

    /** Learns from the documents. Never fails: no documents is a model that knows nothing. */
    public static CategoryModel train(List<Document> documents) {
        Map<String, Integer> classIndex = new LinkedHashMap<>();
        Map<String, Integer> featureIndex = new HashMap<>();
        List<Map<Integer, Double>> counts = new ArrayList<>();
        for (Document document : documents) {
            int category = classIndex.computeIfAbsent(document.slug(), slug -> {
                counts.add(new HashMap<>());
                return counts.size() - 1;
            });
            for (Map.Entry<String, Integer> feature : features(document.text()).entrySet()) {
                int index = featureIndex.computeIfAbsent(feature.getKey(), key -> featureIndex.size());
                counts.get(category).merge(index, feature.getValue() * document.weight(), Double::sum);
            }
        }
        int vocabulary = featureIndex.size();
        double[][] logProbability = new double[counts.size()][vocabulary];
        for (int c = 0; c < counts.size(); c++) {
            double total = counts.get(c).values().stream().mapToDouble(Double::doubleValue).sum();
            double denominator = total + ALPHA * vocabulary;
            for (int f = 0; f < vocabulary; f++) {
                logProbability[c][f] = Math.log((counts.get(c).getOrDefault(f, 0.0) + ALPHA) / denominator);
            }
        }
        return new CategoryModel(List.copyOf(classIndex.keySet()), Map.copyOf(featureIndex), logProbability);
    }

    /** The best category of the query, or empty if the model is not sure enough. */
    public Optional<Prediction> classify(String query) {
        Prediction best = best(query);
        if (best == null || best.posterior() < MIN_POSTERIOR || best.knownWords() == 0) {
            return Optional.empty();
        }
        return Optional.of(best);
    }

    /** The best category with its numbers, whatever they are; {@code null} if nothing is known. */
    Prediction best(String query) {
        if (slugs.isEmpty()) {
            return null;
        }
        Map<String, Integer> features = features(query);
        double known = 0;
        double[] score = new double[slugs.size()];
        for (Map.Entry<String, Integer> feature : features.entrySet()) {
            Integer index = featureIndex.get(feature.getKey());
            if (index == null) {
                continue;
            }
            known += feature.getValue();
            for (int c = 0; c < score.length; c++) {
                score[c] += feature.getValue() * logProbability[c][index];
            }
        }
        if (known == 0) {
            return null;
        }
        double scale = Math.pow(known, TEMPER);
        int top = 0;
        for (int c = 1; c < score.length; c++) {
            if (score[c] > score[top]) {
                top = c;
            }
        }
        double sum = 0;
        for (double s : score) {
            sum += Math.exp((s - score[top]) / scale);
        }
        return new Prediction(slugs.get(top), 1.0 / sum, knownWords(query));
    }

    private int knownWords(String query) {
        int knownWords = 0;
        for (String word : QueryNormalizer.words(query)) {
            if (featureIndex.containsKey("w:" + QueryNormalizer.stem(word))) {
                knownWords++;
                continue;
            }
            String marked = "^" + word + "$";
            int grams = 0;
            int seen = 0;
            for (int i = 0; i + 3 <= marked.length(); i++) {
                grams++;
                if (featureIndex.containsKey("c:" + marked.substring(i, i + 3))) {
                    seen++;
                }
            }
            if (grams > 0 && (double) seen / grams >= KNOWN_WORD_SHARE) {
                knownWords++;
            }
        }
        return knownWords;
    }

    /** Word stems ({@code w:}) and 3-grams of the words with boundary marks ({@code c:}), counted. */
    static Map<String, Integer> features(String text) {
        Map<String, Integer> features = new HashMap<>();
        for (String word : QueryNormalizer.words(text)) {
            features.merge("w:" + QueryNormalizer.stem(word), STEM_WEIGHT, Integer::sum);
            String marked = "^" + word + "$";
            for (int i = 0; i + 3 <= marked.length(); i++) {
                features.merge("c:" + marked.substring(i, i + 3), 1, Integer::sum);
            }
        }
        return features;
    }
}
