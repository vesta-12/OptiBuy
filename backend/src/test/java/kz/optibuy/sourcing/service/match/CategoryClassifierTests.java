package kz.optibuy.sourcing.service.match;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import kz.optibuy.sourcing.service.match.CategoryModel.Document;

/**
 * The classifier of D-36 on the lexicon alone (no database, no catalog): a fixed set of realistic queries with typos, Kazakh
 * words and colloquial forms must be put in the right category at least 85 % of the time, and a query that is not food must
 * get no category.
 */
class CategoryClassifierTests {

    private static final Set<String> SLUGS = Set.of("demo-dairy", "demo-cheese", "demo-produce", "demo-greens", "demo-grocery",
            "demo-meat", "demo-deli", "demo-seafood", "demo-oils", "demo-drinks", "demo-coffee-tea", "demo-eggs", "demo-bakery",
            "demo-confectionery", "demo-spices", "demo-canned", "demo-frozen", "demo-packaging", "demo-household");

    private static Lexicon lexicon;
    private static CategoryModel model;

    @BeforeAll
    static void train() {
        lexicon = Lexicon.load();
        model = CategoryModel.train(CategoryClassifier.lexiconDocuments(lexicon));
    }

    private static Map<String, String> queries() {
        Map<String, String> q = new LinkedHashMap<>();
        // dairy
        q.put("сливки 33 % 1 л", "demo-dairy");
        q.put("молочка оптом", "demo-dairy");
        q.put("кефир 1% 900 мл", "demo-dairy");
        q.put("сметана 20 процентов", "demo-dairy");
        q.put("творог 5 %", "demo-dairy");
        q.put("айран", "demo-dairy");
        q.put("сүт 1 литр", "demo-dairy");
        q.put("ряженка", "demo-dairy");
        q.put("йогурт греческий", "demo-dairy");
        q.put("масло сливочное 82,5% 180 г", "demo-dairy");
        q.put("молко 3.2", "demo-dairy");
        q.put("кифир", "demo-dairy");
        // cheese
        q.put("сыр моцарелла для пиццы", "demo-cheese");
        q.put("пармезан", "demo-cheese");
        q.put("брынза овечья", "demo-cheese");
        q.put("сулугуни 400 г", "demo-cheese");
        q.put("ірімшік", "demo-cheese");
        q.put("чеддер слайсы", "demo-cheese");
        q.put("сыр плавленый", "demo-cheese");
        q.put("маскарпоне", "demo-cheese");
        // produce
        q.put("картошка мытая 25 кг", "demo-produce");
        q.put("помидоры розовые", "demo-produce");
        q.put("огурцы тепличные", "demo-produce");
        q.put("лук репчатый", "demo-produce");
        q.put("морковь", "demo-produce");
        q.put("яблоки голден", "demo-produce");
        q.put("бананы", "demo-produce");
        q.put("көкөніс", "demo-produce");
        q.put("картоп", "demo-produce");
        q.put("капуста белокочанная", "demo-produce");
        // greens
        q.put("укроп", "demo-greens");
        q.put("петрушка пучок", "demo-greens");
        q.put("кинза", "demo-greens");
        q.put("руккола", "demo-greens");
        q.put("салат айсберг", "demo-greens");
        q.put("зелень", "demo-greens");
        q.put("шпинат", "demo-greens");
        // grocery
        q.put("гречка 800 г", "demo-grocery");
        q.put("рис басмати", "demo-grocery");
        q.put("макароны спагетти", "demo-grocery");
        q.put("мука высший сорт 50 кг", "demo-grocery");
        q.put("сахар песок мешок", "demo-grocery");
        q.put("перловка", "demo-grocery");
        q.put("геркулес", "demo-grocery");
        q.put("чечевица красная", "demo-grocery");
        q.put("қант", "demo-grocery");
        q.put("ұн", "demo-grocery");
        // meat
        q.put("говядина мякоть", "demo-meat");
        q.put("курица охлажденная", "demo-meat");
        q.put("филе грудки куриной", "demo-meat");
        q.put("баранина лопатка", "demo-meat");
        q.put("свиной фарш", "demo-meat");
        q.put("индейка", "demo-meat");
        q.put("голень куриная", "demo-meat");
        q.put("ет", "demo-meat");
        // deli
        q.put("колбаса докторская", "demo-deli");
        q.put("сосиски молочные", "demo-deli");
        q.put("ветчина", "demo-deli");
        q.put("бекон нарезка", "demo-deli");
        q.put("казы", "demo-deli");
        q.put("сервелат", "demo-deli");
        // seafood
        q.put("семга охлажденная", "demo-seafood");
        q.put("креветки 31/40", "demo-seafood");
        q.put("форель", "demo-seafood");
        q.put("филе трески", "demo-seafood");
        q.put("балық", "demo-seafood");
        q.put("скумбрия холодного копчения", "demo-seafood");
        // oils and sauces
        q.put("масло подсолнечное рафинированное 5 л", "demo-oils");
        q.put("оливковое масло", "demo-oils");
        q.put("кетчуп 5 кг", "demo-oils");
        q.put("майонез провансаль", "demo-oils");
        q.put("соевый соус", "demo-oils");
        q.put("томатная паста", "demo-oils");
        // drinks
        q.put("вода негазированная 0,5", "demo-drinks");
        q.put("сок яблочный 1л", "demo-drinks");
        q.put("кола 0,33", "demo-drinks");
        q.put("лимонад груша", "demo-drinks");
        q.put("минералка", "demo-drinks");
        q.put("газировка", "demo-drinks");
        // coffee and tea
        q.put("кофе в зернах 1 кг", "demo-coffee-tea");
        q.put("чай черный пакетированный", "demo-coffee-tea");
        q.put("какао порошок", "demo-coffee-tea");
        q.put("кофе арабика", "demo-coffee-tea");
        q.put("шай", "demo-coffee-tea");
        // eggs
        q.put("яйцо С1", "demo-eggs");
        q.put("яйца куриные 30 шт", "demo-eggs");
        q.put("перепелиные яйца", "demo-eggs");
        q.put("жұмыртқа", "demo-eggs");
        // bakery
        q.put("хлеб ржаной", "demo-bakery");
        q.put("булочки для бургеров", "demo-bakery");
        q.put("лаваш", "demo-bakery");
        q.put("багет", "demo-bakery");
        q.put("круассаны", "demo-bakery");
        // confectionery
        q.put("шоколад молочный", "demo-confectionery");
        q.put("конфеты", "demo-confectionery");
        q.put("печенье овсяное", "demo-confectionery");
        q.put("зефир", "demo-confectionery");
        q.put("торт наполеон", "demo-confectionery");
        // spices
        q.put("паприка молотая", "demo-spices");
        q.put("приправа для плова", "demo-spices");
        q.put("куркума", "demo-spices");
        q.put("зира", "demo-spices");
        q.put("лавровый лист", "demo-spices");
        // canned
        q.put("тушенка", "demo-canned");
        q.put("кукуруза консервированная", "demo-canned");
        q.put("консервы рыбные", "demo-canned");
        q.put("джем клубничный", "demo-canned");
        // frozen
        q.put("пельмени", "demo-frozen");
        q.put("картофель фри замороженный", "demo-frozen");
        q.put("мороженое пломбир", "demo-frozen");
        q.put("замороженные овощи", "demo-frozen");
        q.put("наггетсы", "demo-frozen");
        q.put("вареники с картошкой", "demo-frozen");
        // packaging
        q.put("стаканчики бумажные", "demo-packaging");
        q.put("контейнеры пищевые", "demo-packaging");
        q.put("пакеты майка", "demo-packaging");
        q.put("пленка стрейч", "demo-packaging");
        q.put("коробка для пиццы", "demo-packaging");
        q.put("одноразовая посуда", "demo-packaging");
        // household
        q.put("средство для мытья посуды", "demo-household");
        q.put("мусорные мешки", "demo-household");
        q.put("хозтовары", "demo-household");
        q.put("жидкое мыло", "demo-household");
        q.put("антисептик", "demo-household");
        q.put("бытовая химия", "demo-household");
        // typos and colloquial forms that are not in the lexicon
        q.put("смитана", "demo-dairy");
        q.put("тварог", "demo-dairy");
        q.put("мацарелла", "demo-cheese");
        q.put("огурчики", "demo-produce");
        q.put("картошечка", "demo-produce");
        q.put("морква", "demo-produce");
        q.put("киндза", "demo-greens");
        q.put("гречневая", "demo-grocery");
        q.put("макарошки", "demo-grocery");
        q.put("сахарок", "demo-grocery");
        q.put("курятина", "demo-meat");
        q.put("говядинка", "demo-meat");
        q.put("колбаска", "demo-deli");
        q.put("сосиськи", "demo-deli");
        q.put("рыбка красная", "demo-seafood");
        q.put("креветка", "demo-seafood");
        q.put("оливковое", "demo-oils");
        q.put("лимонады", "demo-drinks");
        q.put("соки", "demo-drinks");
        q.put("булка", "demo-bakery");
        q.put("хлебушек", "demo-bakery");
        q.put("шоколадка", "demo-confectionery");
        q.put("печеньки", "demo-confectionery");
        q.put("специя", "demo-spices");
        q.put("тушёнка говяжья", "demo-canned");
        q.put("пельмешки", "demo-frozen");
        q.put("стаканы одноразовые", "demo-packaging");
        q.put("моющее", "demo-household");
        return q;
    }

    @Test
    void theLexiconHasEveryCategoryWithGenerousSynonyms() {
        assertThat(lexicon.entries().stream().map(Lexicon.Entry::slug).collect(Collectors.toSet())).isEqualTo(SLUGS);
        for (Lexicon.Entry entry : lexicon.entries()) {
            assertThat(entry.synonyms().size()).as("synonyms of %s", entry.slug()).isBetween(15, 70);
            assertThat(entry.twoGisQueries().size()).as("2GIS queries of %s", entry.slug()).isBetween(2, 4);
            assertThat(entry.rubricStems()).as("rubric words of %s", entry.slug()).isNotEmpty();
            assertThat(entry.foreignStems()).as("foreign rubrics of %s", entry.slug()).isNotEmpty();
        }
    }

    @Test
    void aFixedSetOfRealisticQueriesIsClassifiedWithAtLeast85PercentAccuracy() {
        Map<String, String> queries = queries();
        assertThat(queries.size()).isGreaterThanOrEqualTo(60);

        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, String> query : queries.entrySet()) {
            String got = model.classify(query.getKey()).map(CategoryModel.Prediction::slug).orElse("null");
            if (!got.equals(query.getValue())) {
                wrong.add(query.getKey() + " -> " + got + " (wanted " + query.getValue() + ")");
            }
        }
        double accuracy = 1.0 - (double) wrong.size() / queries.size();
        System.out.printf("[sourcing] classifier accuracy %.1f %% on %d queries, wrong: %s%n", accuracy * 100, queries.size(), wrong);

        assertThat(accuracy).as("accuracy %.1f %% on %d queries, wrong: %s", accuracy * 100, queries.size(), wrong)
                .isGreaterThanOrEqualTo(0.85);
    }

    @Test
    void aQueryThatIsNotAboutFoodGetsNoCategory() {
        for (String query : List.of("гвозди строительные 100 мм", "ноутбук lenovo", "xyz", "шины зимние 205/55", "краска фасадная", "телефон samsung",
                "мебель офисная", "стулья", "перфоратор", "кроссовки nike")) {
            assertThat(model.classify(query)).as(query).isEmpty();
        }
    }

    @Test
    void theCatalogNamesTeachTheModelWordsTheLexiconDoesNot() {
        List<Document> documents = new ArrayList<>(CategoryClassifier.lexiconDocuments(lexicon));
        assertThat(model.classify("тирамису")).isEmpty();
        for (int i = 0; i < 3; i++) {
            documents.add(new Document("demo-confectionery", "Тирамису классический 500 г", CategoryClassifier.CATALOG_WEIGHT));
        }

        assertThat(CategoryModel.train(documents).classify("тирамису").map(CategoryModel.Prediction::slug))
                .contains("demo-confectionery");
    }

    @Test
    void theClassifierSwapsTheModelWhole() {
        CategoryClassifier classifier = new CategoryClassifier(lexicon, () -> {
            throw new IllegalStateException("no database");
        });

        // a failure to read the catalog leaves the lexicon model
        assertThat(classifier.classify("кефир").map(CategoryModel.Prediction::slug)).contains("demo-dairy");
        classifier.retrain();
        assertThat(classifier.classify("кефир").map(CategoryModel.Prediction::slug)).contains("demo-dairy");
    }
}
