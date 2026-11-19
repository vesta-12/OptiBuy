package kz.optibuy.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Set;

import org.junit.jupiter.api.Test;

import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Quantity;

/** The article of an offer (D-32): the title in Latin, then the pack; letters, digits and dashes only, at most 40. */
class SkuGeneratorTests {

    private static PackSpec pack(int inner, String value, MeasureUnit unit) {
        return new PackSpec(PackKind.CRATE, inner, new Quantity(new BigDecimal(value), unit), null);
    }

    private static String sku(String title, PackSpec pack, Set<String> taken) {
        return SkuGenerator.generate(title, pack, taken::contains);
    }

    @Test
    void theTitleIsTransliteratedAndTheContentAndTheCountFollow() {
        assertThat(sku("Сметана 20%", pack(12, "400", MeasureUnit.G), Set.of())).isEqualTo("SMETANA-20-400G-X12");
        assertThat(sku("Молоко", pack(1, "1", MeasureUnit.L), Set.of())).isEqualTo("MOLOKO-1L-X1");
        assertThat(sku("Масло «Крестьянское» 82,5%", pack(20, "0.18", MeasureUnit.KG), Set.of()))
                .isEqualTo("MASLO-KRESTYANSKOE-82-5-0-18KG-X20");
    }

    @Test
    void kazakhLettersAndHardSignsAreHandled() {
        assertThat(SkuGenerator.transliterate("Қаймақ")).isEqualTo("KAYMAK");
        assertThat(SkuGenerator.transliterate("Ұн, жоғары сорт")).isEqualTo("UN-ZHOGARY-SORT");
        assertThat(SkuGenerator.transliterate("Объём щётка")).isEqualTo("OBEM-SCHETKA");
        assertThat(SkuGenerator.transliterate("  --Cola Zero!!  ")).isEqualTo("COLA-ZERO");
    }

    @Test
    void trailingZerosAndBigNumbersStayReadable() {
        assertThat(SkuGenerator.packPart(pack(6, "1.500", MeasureUnit.L))).isEqualTo("1-5L-X6");
        assertThat(SkuGenerator.packPart(pack(6, "1000", MeasureUnit.G))).isEqualTo("1000G-X6");
        assertThat(SkuGenerator.packPart(pack(1, "10E+1", MeasureUnit.PCS))).isEqualTo("100PCS-X1");
    }

    @Test
    void aLongTitleIsCutAndThePackStays() {
        String sku = sku("Очень длинное название товара которое совсем не помещается в сорок знаков", pack(12, "400", MeasureUnit.G),
                Set.of());

        assertThat(sku).hasSizeLessThanOrEqualTo(SkuGenerator.MAX_LENGTH).endsWith("-400G-X12").doesNotContain("--");
        assertThat(sku).matches("[A-Z0-9-]+");
        assertThat(sku).doesNotStartWith("-");
    }

    @Test
    void anArticleThatTheSupplierHasGetsANumber() {
        PackSpec pack = pack(12, "400", MeasureUnit.G);

        assertThat(sku("Сметана 20%", pack, Set.of("SMETANA-20-400G-X12"))).isEqualTo("SMETANA-20-400G-X12-2");
        assertThat(sku("Сметана 20%", pack, Set.of("SMETANA-20-400G-X12", "SMETANA-20-400G-X12-2")))
                .isEqualTo("SMETANA-20-400G-X12-3");
    }

    @Test
    void theNumberNeverPushesTheArticlePastTheLimit() {
        PackSpec pack = pack(12, "400", MeasureUnit.G);
        String longTitle = "Очень длинное название товара которое совсем не помещается в сорок знаков";
        String first = sku(longTitle, pack, Set.of());
        String second = sku(longTitle, pack, Set.of(first));

        assertThat(second).isNotEqualTo(first).hasSizeLessThanOrEqualTo(SkuGenerator.MAX_LENGTH).endsWith("-2");
        assertThat(second).matches("[A-Z0-9-]+");
    }

    @Test
    void aTitleWithNothingToTransliterateStillGetsAnArticle() {
        assertThat(sku("%%% !!!", pack(1, "1", MeasureUnit.L), Set.of())).isEqualTo("ITEM-1L-X1");
        assertThat(sku("商品", pack(1, "1", MeasureUnit.KG), Set.of())).isEqualTo("ITEM-1KG-X1");
    }

    @Test
    void anAmountInTheTitleThatThePackSaysAnywayIsNotRepeated() {
        assertThat(sku("Сливки 33 % 1 л", pack(12, "1", MeasureUnit.L), Set.of())).isEqualTo("SLIVKI-33-1L-X12");
        assertThat(sku("Сметана 20% 400г", pack(12, "400", MeasureUnit.G), Set.of())).isEqualTo("SMETANA-20-400G-X12");
        assertThat(sku("Молоко 3,2 % 0,9 л", pack(6, "0.9", MeasureUnit.L), Set.of())).isEqualTo("MOLOKO-3-2-0-9L-X6");
        // another amount stays: it says something the pack does not
        assertThat(sku("Сливки 33 % 1 л", pack(12, "0.5", MeasureUnit.L), Set.of())).isEqualTo("SLIVKI-33-1-L-0-5L-X12");
    }

    @Test
    void theBrandGoesBetweenTheTitleAndThePack() {
        PackSpec pack = pack(12, "400", MeasureUnit.G);
        assertThat(SkuGenerator.generate("Сметана 20%", "Ферма Алатау", pack, any -> false)).isEqualTo("SMETANA-20-FERMA-ALATAU-400G-X12");
        assertThat(SkuGenerator.generate("Сметана 20%", "  ", pack, any -> false)).isEqualTo("SMETANA-20-400G-X12");
        // a brand that the title already names is not repeated
        assertThat(SkuGenerator.generate("Сметана Простоквашино 20%", "Простоквашино", pack, any -> false))
                .isEqualTo("SMETANA-PROSTOKVASHINO-20-400G-X12");
        // a long brand is cut, the pack stays whole, the article fits
        String sku = SkuGenerator.generate("Сыр полутвёрдый Российский 50 %", "Молочный комбинат Алматы", pack, any -> false);
        assertThat(sku).endsWith("-MOLOCHNYY-KO-400G-X12").hasSizeLessThanOrEqualTo(SkuGenerator.MAX_LENGTH);
    }
}
