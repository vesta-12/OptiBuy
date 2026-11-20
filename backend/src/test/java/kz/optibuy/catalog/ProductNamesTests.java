package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** D-34: how the brand goes into the name of a product, and when two brands or names are the same. */
class ProductNamesTests {

    @Test
    void theBrandIsPutInQuotesAfterTheName() {
        assertThat(ProductNames.display("Сметана 20 % 400 г", "Ферма Алатау")).isEqualTo("Сметана 20 % 400 г «Ферма Алатау»");
    }

    @Test
    void withoutABrandTheNameIsTheDisplayName() {
        assertThat(ProductNames.display("Укроп", null)).isEqualTo("Укроп");
        assertThat(ProductNames.display("Укроп", "")).isEqualTo("Укроп");
        assertThat(ProductNames.display("Укроп", "   ")).isEqualTo("Укроп");
        assertThat(ProductNames.display(null, "Бренд")).isNull();
    }

    @Test
    void aNameThatAlreadyHasTheBrandStaysAsItIsWhateverTheCase() {
        assertThat(ProductNames.display("Молоко Ферма Алатау 1 л", "ферма алатау")).isEqualTo("Молоко Ферма Алатау 1 л");
        assertThat(ProductNames.display("Coca-Cola 0,5 л", "COCA-COLA")).isEqualTo("Coca-Cola 0,5 л");
    }

    @Test
    void aBrandIsCleanedOfSpacesAndQuotesAroundIt() {
        assertThat(ProductNames.cleanBrand("  «Ферма   Алатау»  ")).isEqualTo("Ферма Алатау");
        assertThat(ProductNames.cleanBrand("\"Алма\"")).isEqualTo("Алма");
        assertThat(ProductNames.cleanBrand("'Алма'")).isEqualTo("Алма");
        assertThat(ProductNames.cleanBrand("„Алма“")).isEqualTo("Алма");
        assertThat(ProductNames.cleanBrand("Bon Aqua")).isEqualTo("Bon Aqua");
        assertThat(ProductNames.cleanBrand("Дом «Алма» 2")).isEqualTo("Дом «Алма» 2");
        assertThat(ProductNames.cleanBrand(" « » ")).isNull();
        assertThat(ProductNames.cleanBrand("")).isNull();
        assertThat(ProductNames.cleanBrand(null)).isNull();
    }

    @Test
    void theKeyIgnoresCaseSpacesQuotesAndYo() {
        assertThat(ProductNames.key("«Ферма   Алатау»")).isEqualTo(ProductNames.key("ферма алатау"));
        assertThat(ProductNames.key("Зелёный дом")).isEqualTo(ProductNames.key("зеленый  ДОМ"));
        assertThat(ProductNames.key("Ферма")).isNotEqualTo(ProductNames.key("Ферма Алатау"));
    }

    @Test
    void noBrandIsOneKeyWhateverItIsWrittenAs() {
        assertThat(ProductNames.key(null)).isEmpty();
        assertThat(ProductNames.key("")).isEmpty();
        assertThat(ProductNames.key("  ")).isEmpty();
        assertThat(ProductNames.key(null)).isEqualTo(ProductNames.key(" « » "));
    }
}
