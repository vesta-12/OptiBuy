package kz.optibuy.sourcing.service.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import kz.optibuy.sourcing.service.match.Lexicon;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Context;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Found;

/** The order of the search of the contract and the budget, with fake sources. */
class SupplierSearchTests {

    private static final Lexicon.Entry DAIRY = Lexicon.load().entry("demo-dairy").orElseThrow();
    private static final Context CONTEXT = new Context(List.of("сливки"), DAIRY.rubricStems(), DAIRY.foreignStems());

    private static final class FakeSource implements SupplierSource {
        final CandidateSource kind;
        final Function<String, List<RawCandidate>> answers;
        final List<String> queries = Collections.synchronizedList(new ArrayList<>());
        long sleepMillis;
        boolean enabled = true;

        FakeSource(CandidateSource kind, Function<String, List<RawCandidate>> answers) {
            this.kind = kind;
            this.answers = answers;
        }

        @Override
        public CandidateSource kind() {
            return kind;
        }

        @Override
        public boolean enabled() {
            return enabled;
        }

        @Override
        public List<RawCandidate> search(String query) throws IOException {
            queries.add(query);
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted");
            }
            return answers.apply(query);
        }
    }

    private static RawCandidate gis(String name, RawContact... contacts) {
        return new RawCandidate(name, "Алматы", null, CandidateSource.TWOGIS, List.of("Молочная продукция"), List.of(contacts), "", "");
    }

    private static RawContact phone(String value) {
        return new RawContact(SourcingChannel.PHONE, value);
    }

    private static SupplierSearch search(Duration budget, PageFetcher pages, SupplierSource... sources) {
        return new SupplierSearch(List.of(sources), pages, budget);
    }

    private static final PageFetcher NO_PAGES = url -> Optional.empty();

    @Test
    void twoGisIsAskedFirstWithThePhrasesOfTheCategoryAndTheQueryOptom() {
        FakeSource directory = new FakeSource(CandidateSource.TWOGIS, q -> List.of(gis("Алма " + q.hashCode(), phone("+7727" + (1000000 + Math.abs(q.hashCode()) % 8999999)))));
        FakeSource web = new FakeSource(CandidateSource.WEB, q -> List.of());

        List<Found> found = search(Duration.ofSeconds(5), NO_PAGES, directory, web)
                .search("сливки", List.of("молочная продукция оптом", "молочные продукты поставщик", "лишняя фраза"), CONTEXT);

        assertThat(directory.queries).containsExactlyInAnyOrder("молочная продукция оптом", "молочные продукты поставщик", "сливки оптом");
        assertThat(found).hasSize(3);
    }

    @Test
    void aDirectoryEntryWithoutAPhoneGetsOneFromAWebSearchAboutItsName() {
        FakeSource directory = new FakeSource(CandidateSource.TWOGIS, q -> List.of(gis("Алма Молоко")));
        FakeSource web = new FakeSource(CandidateSource.WEB, q -> q.equals("Алма Молоко Алматы телефон")
                ? List.of(new RawCandidate("Алма Молоко - контакты", null, "https://x.kz/", CandidateSource.WEB, List.of(),
                        List.of(phone("+77271234567")), "Алма Молоко Алматы, тел. 8 727 123 45 67", ""),
                        new RawCandidate("Другая фирма", null, "https://y.kz/", CandidateSource.WEB, List.of(),
                                List.of(phone("+77270000000")), "совсем другое", ""))
                : List.of());

        List<Found> found = search(Duration.ofSeconds(5), NO_PAGES, directory, web).search("сливки", List.of(), CONTEXT);

        assertThat(found).hasSize(1);
        assertThat(found.get(0).name()).isEqualTo("Алма Молоко");
        assertThat(found.get(0).contacts()).extracting(CandidateAssembler.FoundContact::value).containsExactly("+77271234567");
        assertThat(web.queries).contains("Алма Молоко Алматы телефон");
    }

    @Test
    void withFewerThanFiveGoodCandidatesTheWebIsSearchedForMoreAndItsPagesAreRead() {
        FakeSource directory = new FakeSource(CandidateSource.TWOGIS, q -> List.of(gis("Алма Молоко", phone("+77271234567"))));
        FakeSource web = new FakeSource(CandidateSource.WEB, q -> q.equals("сливки оптом Алматы поставщик")
                ? List.of(new RawCandidate("Сливки оптом", null, "https://slivki.example.kz/", CandidateSource.WEB, List.of(),
                        List.of(new RawContact(SourcingChannel.WEBSITE, "https://slivki.example.kz/")), "сливки со склада", ""))
                : List.of());
        List<String> fetched = Collections.synchronizedList(new ArrayList<>());
        PageFetcher pages = url -> {
            fetched.add(url);
            return Optional.of("<p>Заказ: sales@slivki.example.kz, 8 701 555 66 77</p><p>сливки</p>");
        };

        List<Found> found = search(Duration.ofSeconds(5), pages, directory, web).search("сливки", DAIRY.twoGisQueries(), CONTEXT);

        assertThat(web.queries).contains("сливки оптом Алматы поставщик");
        assertThat(found).extracting(Found::name).contains("Алма Молоко", "Сливки оптом");
        Found fromWeb = found.stream().filter(f -> f.name().equals("Сливки оптом")).findFirst().orElseThrow();
        assertThat(fromWeb.source()).isEqualTo(CandidateSource.WEB);
        assertThat(fromWeb.contacts()).extracting(CandidateAssembler.FoundContact::channel).contains(SourcingChannel.EMAIL, SourcingChannel.PHONE);
        assertThat(fetched).containsExactly("https://slivki.example.kz/");
    }

    @Test
    void aSourceThatIsLateIsSkippedNotWaitedFor() {
        FakeSource slow = new FakeSource(CandidateSource.TWOGIS, q -> List.of(gis("Алма", phone("+77271234567"))));
        slow.sleepMillis = 5000;
        long start = System.nanoTime();

        List<Found> found = search(Duration.ofMillis(400), NO_PAGES, slow).search("сливки", List.of(), CONTEXT);

        assertThat(found).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void aSourceThatFailsIsSkippedAndTheOthersStillAnswer() {
        FakeSource broken = new FakeSource(CandidateSource.TWOGIS, q -> {
            throw new IllegalStateException("boom");
        });
        FakeSource web = new FakeSource(CandidateSource.WEB, q -> List.of(new RawCandidate("Сливки оптом", null, "https://s.example.kz/", CandidateSource.WEB,
                List.of(), List.of(phone("+77271234567")), "сливки", "")));

        assertThat(search(Duration.ofSeconds(5), NO_PAGES, broken, web).search("сливки", List.of(), CONTEXT)).hasSize(1);
    }

    @Test
    void theWebAloneIsEnoughAndNoSourceMeansNotAvailable() {
        FakeSource web = new FakeSource(CandidateSource.WEB, q -> List.of(new RawCandidate("Сливки оптом", null, "https://s.example.kz/", CandidateSource.WEB,
                List.of(), List.of(phone("+77271234567")), "сливки", "")));
        FakeSource off = new FakeSource(CandidateSource.TWOGIS, q -> List.of());
        off.enabled = false;

        assertThat(search(Duration.ofSeconds(5), NO_PAGES, off, web).available()).isTrue();
        assertThat(search(Duration.ofSeconds(5), NO_PAGES, off, web).search("сливки", List.of(), CONTEXT)).hasSize(1);
        assertThat(off.queries).isEmpty();
        assertThat(search(Duration.ofSeconds(5), NO_PAGES, off).available()).isFalse();
        assertThat(search(Duration.ofSeconds(5), NO_PAGES).available()).isFalse();
    }

    @Test
    void theSameBusinessFromTwoQueriesIsListedOnce() {
        AtomicInteger calls = new AtomicInteger();
        FakeSource directory = new FakeSource(CandidateSource.TWOGIS, q -> {
            calls.incrementAndGet();
            return List.of(gis("Алма Молоко", phone("+77271234567")));
        });

        List<Found> found = search(Duration.ofSeconds(5), NO_PAGES, directory).search("сливки", List.of("молочная продукция оптом"), CONTEXT);

        assertThat(calls.get()).isEqualTo(2);
        assertThat(found).hasSize(1);
    }
}
