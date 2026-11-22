package kz.optibuy.sourcing.service.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ContactExtractionTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "8 (701) 123-45-67|+77011234567", "+7 701 123 45 67|+77011234567", "+77011234567|+77011234567", "7011234567|+77011234567",
        "87271234567|+77271234567", "8-727-123-45-67|+77271234567", "+7(727)1234567|+77271234567", "tel:+77771234567|+77771234567"})
    void kazakhPhonesInAnyWritingBecomeE164(String written, String expected) {
        assertThat(Phones.normalize(written)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"8 (916) 123-45-67", "+7 495 123 45 67", "+1 202 555 0143", "12345", "+7 701 123 45", "88001234567"})
    void anythingThatIsNotAKazakhNumberIsNotOne(String written) {
        assertThat(Phones.normalize(written)).isEmpty();
    }

    @Test
    void mobileNumbersAreTheOnesThatCanHaveWhatsApp() {
        for (String mobile : List.of("+77011234567", "+77051234567", "+77091234567", "+77471234567", "+77711234567", "+77751234567",
                "+77761234567", "+77771234567", "+77781234567")) {
            assertThat(Phones.isMobile(mobile)).as(mobile).isTrue();
        }
        for (String other : List.of("+77271234567", "+77172345678", "+77791234567", "+77211234567", "+74951234567")) {
            assertThat(Phones.isMobile(other)).as(other).isFalse();
        }
    }

    @Test
    void aPhoneIsShownWithSpaces() {
        assertThat(Phones.display("+77011234567")).isEqualTo("+7 701 123 45 67");
        assertThat(Phones.display("odd")).isEqualTo("odd");
    }

    @Test
    void phonesEmailsAndLinksAreFoundInAPage() {
        String page = """
                <html><head><script>var tel = "8 700 000 00 00";</script><style>.a{}</style></head><body>
                <a href="tel:+77271234567">Позвонить</a> Заказы: 8 (701) 234-56-78, +7 702 345 67 89
                <a href="mailto:Sales@Shop.Example.kz">почта</a> <img src="logo@2x.png">
                <a href="https://wa.me/77013334455?text=hi">WhatsApp</a> <a href="https://t.me/shop_almaty">Telegram</a>
                <a href="https://t.me/share/url?u=x">share</a>
                </body></html>""";

        List<RawContact> found = ContactExtractor.extract(page);

        assertThat(found).containsExactly(new RawContact(SourcingChannel.WHATSAPP, "+77013334455"),
                new RawContact(SourcingChannel.EMAIL, "sales@shop.example.kz"),
                new RawContact(SourcingChannel.TELEGRAM, "shop_almaty"),
                new RawContact(SourcingChannel.PHONE, "+77271234567"), new RawContact(SourcingChannel.PHONE, "+77012345678"),
                new RawContact(SourcingChannel.PHONE, "+77023456789"));
    }

    @Test
    void scriptsAreNotReadAndTheNumberOfContactsIsSmall() {
        String page = "<script>8 701 111 11 11 a@b.kz</script> 8 701 222 22 21 8 701 222 22 22 8 701 222 22 23 8 701 222 22 24 "
                + "a@x.kz b@x.kz c@x.kz";

        List<RawContact> found = ContactExtractor.extract(page);

        assertThat(found.stream().filter(c -> c.channel() == SourcingChannel.PHONE)).hasSize(3);
        assertThat(found.stream().filter(c -> c.channel() == SourcingChannel.EMAIL)).hasSize(2);
        assertThat(found).doesNotContain(new RawContact(SourcingChannel.PHONE, "+77011111111"),
                new RawContact(SourcingChannel.EMAIL, "a@b.kz"));
    }

    @Test
    void nothingIsFoundInNothing() {
        assertThat(ContactExtractor.extract(null)).isEmpty();
        assertThat(ContactExtractor.extract("  ")).isEmpty();
        assertThat(ContactExtractor.extract("просто текст без контактов 2026")).isEmpty();
    }

    @Test
    void theVisibleTextHasNoMarkup() {
        assertThat(ContactExtractor.visibleText("<style>x{}</style><h1>Сливки</h1><script>evil()</script><p>оптом  в\nАлматы</p>"))
                .isEqualTo("Сливки оптом в Алматы");
        assertThat(ContactExtractor.visibleText(null)).isEmpty();
    }

    @Test
    void aRawContactNeverPrintsItsValue() {
        assertThat(new RawContact(SourcingChannel.PHONE, "+77011234567").toString()).doesNotContain("7701");
        assertThat(Optional.of(new RawCandidate("Имя", null, null, CandidateSource.WEB, List.of(), List.of(), "", "")).toString())
                .doesNotContain("Имя");
    }
}
