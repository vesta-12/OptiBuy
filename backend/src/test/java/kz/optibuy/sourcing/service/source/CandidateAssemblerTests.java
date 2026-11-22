package kz.optibuy.sourcing.service.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import kz.optibuy.sourcing.service.match.Lexicon;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Context;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Found;
import kz.optibuy.sourcing.service.source.CandidateAssembler.ReasonKind;

/** The scoring and the merge of the contract ("Оценка кандидата"). */
class CandidateAssemblerTests {

    private static final Lexicon.Entry DAIRY = Lexicon.load().entry("demo-dairy").orElseThrow();
    private static final Context CONTEXT = new Context(List.of("сливки"), DAIRY.rubricStems(), DAIRY.foreignStems());
    private static final Context NO_CATEGORY = new Context(List.of("сливки"), List.of(), List.of());

    private static RawContact phone(String value) {
        return new RawContact(SourcingChannel.PHONE, value);
    }

    private static RawContact email(String value) {
        return new RawContact(SourcingChannel.EMAIL, value);
    }

    private static RawContact site(String value) {
        return new RawContact(SourcingChannel.WEBSITE, value);
    }

    private static RawCandidate gis(String name, List<String> rubrics, RawContact... contacts) {
        return new RawCandidate(name, "Алматы, ул. Тестовая 1", "https://2gis.kz/almaty/firm/1", CandidateSource.TWOGIS, rubrics,
                List.of(contacts), "", "");
    }

    private static RawCandidate web(String name, String snippet, RawContact... contacts) {
        return new RawCandidate(name, null, "https://w" + Math.abs(name.hashCode()) + ".example.kz/", CandidateSource.WEB, List.of(), List.of(contacts),
                snippet, "");
    }

    private static List<ReasonKind> kinds(Found found) {
        return found.reasons().stream().map(CandidateAssembler.Reason::kind).toList();
    }

    @Test
    void aRubricOfTheCategoryScoresThreeAndSaysWhich() {
        List<Found> found = CandidateAssembler.assemble(List.of(gis("Алма", List.of("Молочная продукция"), phone("+77271234567"))), CONTEXT, 5);

        assertThat(found).hasSize(1);
        assertThat(found.get(0).score()).isEqualTo(3);
        assertThat(found.get(0).reasons().get(0).kind()).isEqualTo(ReasonKind.RUBRIC);
        assertThat(found.get(0).reasons().get(0).argument()).isEqualTo("Молочная продукция");
    }

    @Test
    void aWordOfTheQueryScoresTwoInTheNameTheRubricTheSnippetOrOnThePage() {
        RawCandidate inName = gis("Сливки Алматы", List.of(), phone("+77271111111"));
        RawCandidate inRubric = gis("Фирма 1", List.of("Сливки и масло"), phone("+77272222222"));
        RawCandidate inSnippet = web("Фирма 2", "Продаём сливки 33%", phone("+77273333333"));
        RawCandidate onPage = web("Фирма 3", "", phone("+77274444444")).withPageText("Каталог: сливки, творог");

        List<Found> found = CandidateAssembler.assemble(List.of(inName, inRubric, inSnippet, onPage), NO_CATEGORY, 5);

        assertThat(found).extracting(Found::name).containsExactlyInAnyOrder("Сливки Алматы", "Фирма 1", "Фирма 2", "Фирма 3");
        assertThat(found).allSatisfy(candidate -> assertThat(candidate.score()).isEqualTo(2));
        assertThat(found.stream().flatMap(f -> kinds(f).stream()).distinct()).contains(ReasonKind.NAME_MATCH, ReasonKind.RUBRIC_MATCH,
                ReasonKind.SNIPPET_MATCH, ReasonKind.PAGE_MATCH);
        // the reason names the word as the cafe wrote it, not its stem
        assertThat(found.stream().flatMap(f -> f.reasons().stream()).filter(r -> r.kind() == ReasonKind.PAGE_MATCH).map(r -> r.argument()))
                .containsExactly("сливки");
    }

    @Test
    void wholesaleAndADirectChannelScoreOneEach() {
        RawCandidate candidate = gis("Сливки оптом", List.of(), phone("+77271234567"), email("a@b.kz"));

        Found found = CandidateAssembler.assemble(List.of(candidate), NO_CATEGORY, 5).get(0);

        assertThat(found.score()).isEqualTo(2 + 1 + 1);
        assertThat(kinds(found)).contains(ReasonKind.NAME_MATCH, ReasonKind.WHOLESALE, ReasonKind.DIRECT);
    }

    @Test
    void aDerivedWhatsAppIsNotADirectChannel() {
        Found found = CandidateAssembler.assemble(List.of(gis("Сливки", List.of(), phone("+77011234567"))), NO_CATEGORY, 5).get(0);

        assertThat(found.score()).isEqualTo(2);
        assertThat(found.contacts().get(0).channel()).isEqualTo(SourcingChannel.WHATSAPP);
        assertThat(found.contacts().get(0).derived()).isTrue();
    }

    @Test
    void aRubricOfABusinessThatIsNotASupplierTakesFive() {
        RawCandidate cafe = gis("Кафе Сливки", List.of("Кафе"), phone("+77271234567"), email("a@b.kz"));
        RawCandidate restaurant = gis("Ресторан", List.of("Молочная продукция", "Рестораны"), phone("+77272345678"));

        assertThat(CandidateAssembler.assemble(List.of(cafe), CONTEXT, 5)).isEmpty();
        // 3 for the rubric of the category, -5 for the restaurant: below the threshold
        assertThat(CandidateAssembler.assemble(List.of(restaurant), CONTEXT, 5)).isEmpty();
    }

    @Test
    void aCandidateWithoutATopicalSignIsNotShownHoweverWellItIsReachable() {
        RawCandidate generic = gis("Оптовый склад", List.of("Склады"), phone("+77271234567"), email("a@b.kz"));

        assertThat(CandidateAssembler.assemble(List.of(generic), CONTEXT, 5)).isEmpty();
    }

    @Test
    void aCandidateNeedsAContactThatIsNotAWebSite() {
        RawCandidate onlySite = web("Сливки оптом", "сливки", site("https://site.example.kz/"));
        RawCandidate withPhone = web("Сливки оптом 2", "сливки", site("https://other.example.kz/"), phone("+77271234567"));

        assertThat(CandidateAssembler.assemble(List.of(onlySite, withPhone), NO_CATEGORY, 5)).extracting(Found::name)
                .containsExactly("Сливки оптом 2");
    }

    @Test
    void theSameSupplierFromTwoSourcesIsOneCandidateWithTheDataOfBoth() {
        RawCandidate fromGis = gis("Алма Молоко", List.of("Молочная продукция"), phone("+77271234567"));
        RawCandidate fromWeb = web("Сливки оптом | Алма", "сливки", phone("+77271234567"), email("opt@alma.kz"), site("https://alma.kz/"));

        List<Found> found = CandidateAssembler.assemble(List.of(fromWeb, fromGis), CONTEXT, 5);

        assertThat(found).hasSize(1);
        Found one = found.get(0);
        assertThat(one.name()).isEqualTo("Алма Молоко");
        assertThat(one.address()).isEqualTo("Алматы, ул. Тестовая 1");
        assertThat(one.source()).isEqualTo(CandidateSource.TWOGIS);
        assertThat(one.contacts()).extracting(CandidateAssembler.FoundContact::channel)
                .containsExactly(SourcingChannel.EMAIL, SourcingChannel.PHONE, SourcingChannel.WEBSITE);
        assertThat(one.score()).isEqualTo(3 + 2 + 1); // rubric, word in snippet, e-mail
    }

    @Test
    void theSameSiteIsOneCandidateEvenWithoutASharedPhone() {
        RawCandidate first = gis("Фирма", List.of("Молочная продукция"), phone("+77271234567"), site("http://www.alma.kz/"));
        RawCandidate second = web("Фирма сайт", "сливки", phone("+77272345678"), site("https://alma.kz/catalog"));

        assertThat(CandidateAssembler.assemble(List.of(first, second), CONTEXT, 5)).hasSize(1);
    }

    @Test
    void twoPagesOfTheSameSocialNetworkAreTwoCandidates() {
        RawCandidate one = web("Сливки А", "сливки", phone("+77271111111"), site("https://instagram.com/slivki_a"));
        RawCandidate two = web("Сливки Б", "сливки", phone("+77272222222"), site("https://instagram.com/slivki_b"));

        assertThat(CandidateAssembler.assemble(List.of(one, two), NO_CATEGORY, 5)).hasSize(2);
    }

    @Test
    void whatsAppIsDerivedFromAMobileNumberOnlyAndOnlyIfNoneIsGiven() {
        Found mobile = CandidateAssembler.assemble(List.of(gis("Сливки 1", List.of(), phone("+77011234567"), phone("+77271234567"))), NO_CATEGORY, 5).get(0);
        Found landline = CandidateAssembler.assemble(List.of(gis("Сливки 2", List.of(), phone("+77271234567"))), NO_CATEGORY, 5).get(0);
        Found given = CandidateAssembler.assemble(List.of(gis("Сливки 3", List.of(), phone("+77011234567"),
                new RawContact(SourcingChannel.WHATSAPP, "+77019998877"))), NO_CATEGORY, 5).get(0);

        assertThat(mobile.contacts().get(0)).isEqualTo(new CandidateAssembler.FoundContact(SourcingChannel.WHATSAPP, "+77011234567",
                "+7 701 123 45 67", true));
        assertThat(landline.contacts()).extracting(CandidateAssembler.FoundContact::channel).containsExactly(SourcingChannel.PHONE);
        assertThat(given.contacts().get(0)).isEqualTo(new CandidateAssembler.FoundContact(SourcingChannel.WHATSAPP, "+77019998877",
                "+7 701 999 88 77", false));
        assertThat(given.contacts().stream().filter(c -> c.channel() == SourcingChannel.WHATSAPP)).hasSize(1);
    }

    @Test
    void contactsComeInTheOrderOfTheContractAndTheSiteIsHttps() {
        RawCandidate candidate = gis("Сливки", List.of(), site("http://www.alma.kz/catalog/"), phone("+77271234567"),
                new RawContact(SourcingChannel.TELEGRAM, "almamoloko"), email("a@b.kz"), new RawContact(SourcingChannel.WHATSAPP, "+77011234567"));

        Found found = CandidateAssembler.assemble(List.of(candidate), NO_CATEGORY, 5).get(0);

        assertThat(found.contacts()).extracting(CandidateAssembler.FoundContact::channel).containsExactly(SourcingChannel.WHATSAPP,
                SourcingChannel.EMAIL, SourcingChannel.TELEGRAM, SourcingChannel.PHONE, SourcingChannel.WEBSITE);
        CandidateAssembler.FoundContact website = found.contacts().get(4);
        assertThat(website.value()).isEqualTo("https://www.alma.kz/catalog/");
        assertThat(website.display()).isEqualTo("alma.kz/catalog");
        assertThat(found.contacts().get(2).display()).isEqualTo("@almamoloko");
    }

    @Test
    void atMostFiveCandidatesBestFirst() {
        List<RawCandidate> many = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            many.add(gis("Сливки " + i, i == 7 ? List.of("Молочная продукция") : List.of(), phone("+7727123456" + i)));
        }

        List<Found> found = CandidateAssembler.assemble(many, CONTEXT, 5);

        assertThat(found).hasSize(5);
        assertThat(found.get(0).name()).isEqualTo("Сливки 7");
        assertThat(found).extracting(Found::score).isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }

    @Test
    void nothingFoundIsAnEmptyList() {
        assertThat(CandidateAssembler.assemble(List.of(), CONTEXT, 5)).isEmpty();
    }
}
