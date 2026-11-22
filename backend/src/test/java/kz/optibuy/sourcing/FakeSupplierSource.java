package kz.optibuy.sourcing;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import kz.optibuy.sourcing.service.match.QueryNormalizer;
import kz.optibuy.sourcing.service.source.CandidateSource;
import kz.optibuy.sourcing.service.source.RawCandidate;
import kz.optibuy.sourcing.service.source.RawContact;
import kz.optibuy.sourcing.service.source.SourcingChannel;
import kz.optibuy.sourcing.service.source.SupplierSource;

/**
 * The only source of the integration tests (no real network in tests). By default it answers every phrase with two directory
 * entries named after the first word of the phrase, with phones that depend on the phrase, so the same query of two cafes
 * gives the same suppliers. A test scripts it with {@link #respondWith} and must {@link #reset()} afterwards.
 */
public final class FakeSupplierSource implements SupplierSource {

    private volatile boolean enabled = true;
    private volatile Function<String, List<RawCandidate>> script = FakeSupplierSource::generic;
    private final List<String> queries = new CopyOnWriteArrayList<>();

    @Override
    public CandidateSource kind() {
        return CandidateSource.TWOGIS;
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public List<RawCandidate> search(String query) throws IOException {
        queries.add(query);
        return script.apply(query);
    }

    public void enable(boolean on) {
        this.enabled = on;
    }

    public void respondWith(Function<String, List<RawCandidate>> answers) {
        this.script = answers;
    }

    public List<String> queries() {
        return List.copyOf(queries);
    }

    public void reset() {
        this.enabled = true;
        this.script = FakeSupplierSource::generic;
        queries.clear();
    }

    /** A directory entry of the fake. */
    public static RawCandidate entry(String name, List<String> rubrics, RawContact... contacts) {
        return new RawCandidate(name, "Алматы, ул. Тестовая 1", "https://2gis.kz/almaty/firm/70000001000000", CandidateSource.TWOGIS, rubrics,
                List.of(contacts), "", "");
    }

    public static RawContact phone(String value) {
        return new RawContact(SourcingChannel.PHONE, value);
    }

    public static RawContact email(String value) {
        return new RawContact(SourcingChannel.EMAIL, value);
    }

    public static RawContact site(String value) {
        return new RawContact(SourcingChannel.WEBSITE, value);
    }

    /** Two entries per phrase: a mobile number with an e-mail and a site, and a landline. */
    static List<RawCandidate> generic(String phrase) {
        List<String> words = QueryNormalizer.words(phrase);
        String word = words.isEmpty() ? "поставщик" : words.get(0);
        String title = word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1);
        int h = Math.abs(phrase.hashCode());
        List<RawCandidate> found = new ArrayList<>();
        found.add(entry(title + " Опт " + h % 1000, List.of("Молочная продукция"), phone("+7701" + "%07d".formatted(h % 10_000_000)),
                email("sales" + h + "@fake.example.kz"), site("https://fake" + h + ".example.kz")));
        found.add(entry(title + " Сервис " + h % 1000, List.of("Молочная продукция"), phone("+7727" + "%07d".formatted((h / 7) % 10_000_000))));
        return found;
    }
}
