package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import kz.optibuy.catalog.ProductSimilarity.Candidate;

/** The rule of "similar products" (D-35): the name without brand, numbers with units and percents; a different value of a characteristic that matters excludes. */
class ProductSimilarityTests {

    private static Candidate product(String name, String brand, String fat) {
        return new Candidate(name, brand, fat == null ? Map.of() : Map.of("fat_percent", fat));
    }

    @Test
    void theWordsAreTheKindOfProductWithoutBrandNumbersAndUnits() {
        assertThat(ProductSimilarity.words(product("Сметана 20 % 400 г", "Ферма Алатау", "20"))).containsExactly("сметана");
        assertThat(ProductSimilarity.words(product("Молоко 3,2 % 1 л", null, "3.2"))).containsExactly("молоко");
        assertThat(ProductSimilarity.words(product("Масло подсолнечное рафинированное 5 л", null, null)))
                .containsExactly("масло", "подсолнечное", "рафинированное");
        assertThat(ProductSimilarity.words(product("Мёд цветочный 12х1 л «Пасека»", "Пасека", null))).containsExactly("мед", "цветочный");
        assertThat(ProductSimilarity.words(product("Яйца куриные С1", null, null))).containsExactly("яйца", "куриные", "с1");
    }

    @Test
    void theBrandIsRemovedOnlyAsAWholeWord() {
        assertThat(ProductSimilarity.words(product("Фермерская сметана Ферма", "Ферма", null))).containsExactly("фермерская", "сметана");
    }

    @Test
    void sourCreamOfTwoBrandsAndPacksIsSimilar() {
        int score = ProductSimilarity.score(product("Сметана 20 % 400 г", "Ферма Алатау", "20"),
                product("Сметана 20 % 350 г", "Зелёный луг", "20"));

        assertThat(score).isEqualTo(110);
    }

    @Test
    void sourCreamAndMilkAreNotSimilar() {
        assertThat(ProductSimilarity.score(product("Сметана 20 % 400 г", "Ферма Алатау", "20"),
                product("Молоко 3,2 % 1 л", "Ферма Алатау", "3.2"))).isZero();
        assertThat(ProductSimilarity.score(product("Масло подсолнечное 1 л", null, null),
                product("Масло оливковое 500 мл", null, null))).isZero();
    }

    @Test
    void aDifferentValueOfACharacteristicThatMattersExcludes() {
        assertThat(ProductSimilarity.score(product("Сметана 20 % 400 г", "A", "20"), product("Сметана 15 % 400 г", "B", "15"))).isZero();
        // the same number written another way is the same value
        assertThat(ProductSimilarity.score(product("Сметана 400 г", "A", "20"), product("Сметана 350 г", "B", "20.0"))).isEqualTo(110);
        assertThat(ProductSimilarity.score(product("Молоко", "A", "3,2"), product("Молоко", "B", "3.2"))).isEqualTo(110);
    }

    @Test
    void aCharacteristicThatOneProductLacksSaysNothing() {
        assertThat(ProductSimilarity.score(product("Сметана 400 г", "A", "20"), product("Сметана 350 г", "B", null))).isEqualTo(100);
    }

    @Test
    void halfOfTheWordsMustBeTheSame() {
        assertThat(ProductSimilarity.score(product("Сметана классическая", null, null), product("Сметана", null, null))).isEqualTo(50);
        assertThat(ProductSimilarity.score(product("Сметана классическая домашняя", null, null), product("Сметана", null, null))).isZero();
    }

    @Test
    void aNameWithNoWordsLeftIsSimilarToNothing() {
        assertThat(ProductSimilarity.score(product("400 г", null, null), product("400 г", null, null))).isZero();
    }
}
