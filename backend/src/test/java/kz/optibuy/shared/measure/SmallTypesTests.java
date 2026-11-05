package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import kz.optibuy.shared.i18n.ApiLanguages;

/** {@code Tri}, {@code DataSource} and {@code LocalizedText}. */
class SmallTypesTests {

    // ---------------------------------------------------------------- Tri

    @Test
    void triHasTheThreeStatesOfTheContractAndNoOperations() {
        assertThat(EnumSet.allOf(Tri.class)).extracting(Enum::name).containsExactly("YES", "NO", "UNKNOWN");
        assertThat(Tri.UNKNOWN).isNotEqualTo(Tri.NO);
        // no logical operators: the contract asks for none
        assertThat(java.util.Arrays.stream(Tri.class.getDeclaredMethods())
                .filter(method -> !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                        && java.lang.reflect.Modifier.isPublic(method.getModifiers()))).isEmpty();
    }

    // ---------------------------------------------------------------- DataSource

    @Test
    void theKindsOfASourceAreTheContracts() {
        assertThat(EnumSet.allOf(DataSource.Kind.class)).extracting(Enum::name)
                .containsExactly("SUPPLIER", "OPERATOR", "IMPORT", "CAFE_PRIVATE", "USER_MARK", "DEMO");
    }

    @Test
    void aSourceKeepsItsValues() {
        DataSource source = new DataSource(DataSource.Kind.IMPORT, "Прайс поставщика от 01.11.2026", "https://supplier.example/price");

        assertThat(source.kind()).isEqualTo(DataSource.Kind.IMPORT);
        assertThat(source.label()).isEqualTo("Прайс поставщика от 01.11.2026");
        assertThat(source.url()).isEqualTo("https://supplier.example/price");
        assertThat(DataSource.of(DataSource.Kind.DEMO).label()).isNull();
        assertThat(DataSource.of(DataSource.Kind.DEMO).url()).isNull();
    }

    @Test
    void aSourceHasAKindAndNoBlanks() {
        assertThatThrownBy(() -> DataSource.of(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DataSource(DataSource.Kind.DEMO, " ", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://a.example", "https://a.example/b?c=d", "HTTPS://A.EXAMPLE", "https://прайс.example/файл"})
    void linksAreKept(String url) {
        assertThat(new DataSource(DataSource.Kind.IMPORT, null, url).url()).isEqualTo(url);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "javascript:alert(1)", "JaVaScRiPt:alert(1)", "data:text/html,x", "ftp://a.example", "file:///etc/passwd",
        "//a.example", "a.example", "https:", "https:/a", "http://a b", "https://bank.kz@evil.example/", "https://u:p@a.example"})
    void onlyHttpLinksAreAccepted(String url) {
        assertThatThrownBy(() -> new DataSource(DataSource.Kind.IMPORT, null, url)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---------------------------------------------------------------- LocalizedText

    private static final LocalizedText BOTH = new LocalizedText("Молоко", "Сүт");
    private static final LocalizedText RUSSIAN_ONLY = LocalizedText.ofRussian("Молоко");

    @ParameterizedTest
    @CsvSource({"ru, Сүт, Молоко", "kk, Сүт, Сүт", "kk-KZ, Сүт, Сүт", "ru-RU, Сүт, Молоко", "en, Сүт, Молоко"})
    void theTextForALanguage(String tag, String kk, String expected) {
        assertThat(new LocalizedText("Молоко", kk).in(Locale.forLanguageTag(tag))).isEqualTo(expected);
    }

    @Test
    void aMissingTranslationFallsBackToRussian() {
        assertThat(RUSSIAN_ONLY.in(ApiLanguages.KK)).isEqualTo("Молоко");
        assertThat(RUSSIAN_ONLY.kk()).isNull();
        assertThat(BOTH.in(ApiLanguages.KK)).isEqualTo("Сүт");
    }

    @Test
    void russianIsRequiredAndNothingIsBlank() {
        assertThatThrownBy(() -> new LocalizedText(null, "Сүт")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocalizedText("", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocalizedText(" ", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocalizedText("Молоко", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LocalizedText("Молоко", " ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theValuesAreKeptAsTheyCame() {
        assertThat(new LocalizedText(" Молоко  3,2% ", "сүт").ru()).isEqualTo(" Молоко  3,2% ");
    }
}
