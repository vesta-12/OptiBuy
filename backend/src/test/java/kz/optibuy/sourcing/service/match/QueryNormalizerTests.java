package kz.optibuy.sourcing.service.match;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QueryNormalizerTests {

    @Test
    void quantitiesPercentsAndNumbersAreDropped() {
        assertThat(QueryNormalizer.normalize("Сливки 33 % 1 л")).isEqualTo("сливки");
        assertThat(QueryNormalizer.normalize("Молоко 3,2% 12х1 л")).isEqualTo("молоко");
        assertThat(QueryNormalizer.normalize("Фарш 400 г, 2 кг")).isEqualTo("фарш");
        assertThat(QueryNormalizer.normalize("Мука 50 кг")).isEqualTo("мука");
    }

    @Test
    void yoIsEAndCaseIsIgnored() {
        assertThat(QueryNormalizer.normalize("СМЕТАНА Лёгкая")).isEqualTo("сметана легкая");
    }

    @Test
    void stopWordsAndShortWordsAreDropped() {
        assertThat(QueryNormalizer.words("Нужен сыр для пиццы оптом в Алматы")).containsExactly("сыр", "пиццы");
    }

    @Test
    void russianWordsAreStemmedAndKazakhWordsAreNot() {
        assertThat(QueryNormalizer.stem("сливки")).isEqualTo("сливк");
        assertThat(QueryNormalizer.stem("молочная")).isEqualTo("молочн");
        assertThat(QueryNormalizer.stem("колбасы")).isEqualTo("колбас");
        assertThat(QueryNormalizer.stem("сүт")).isEqualTo("сүт");
        assertThat(QueryNormalizer.stem("қаймақ")).isEqualTo("қаймақ");
        assertThat(QueryNormalizer.stem("сыр")).isEqualTo("сыр");
    }

    @Test
    void twoStemsAreTheSameWhenOneBeginsWithTheOtherAndBothAreLongEnough() {
        assertThat(QueryNormalizer.sameStem("сливк", "сливк")).isTrue();
        assertThat(QueryNormalizer.sameStem("молочн", "молоч")).isTrue();
        assertThat(QueryNormalizer.sameStem("бар", "барабан")).isFalse();
        assertThat(QueryNormalizer.sameStem("сыр", "сырн")).isFalse();
    }
}
