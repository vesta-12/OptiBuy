package kz.optibuy.sourcing.service.source;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

import kz.optibuy.sourcing.service.match.QueryNormalizer;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Context;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Found;

/**
 * The search of suppliers for a request, in the order of the contract: 2GIS first (the phrases of the category and "{query}
 * оптом"); for a 2GIS candidate without a phone a web search "{name} Алматы телефон"; the sites of the candidates are read
 * for e-mails, WhatsApp and Telegram; and if fewer than five good candidates came out, a web search
 * "{query} оптом Алматы поставщик". Everything runs under one budget ({@code search-timeout}): a source or a page that is
 * late is skipped, not waited for. Calls of one stage run in parallel on virtual threads, a few at a time.
 * <p>
 * Never logged: keys, names of candidates, phones, e-mails.
 */
public final class SupplierSearch implements DisposableBean {

    static final int MAX_PAGES = 6;
    static final int MAX_PHONE_LOOKUPS = 5;
    static final int MAX_TWOGIS_QUERIES = 3;
    private static final Logger log = LoggerFactory.getLogger(SupplierSearch.class);

    private final List<SupplierSource> sources;
    private final PageFetcher pages;
    private final Duration budget;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public SupplierSearch(List<SupplierSource> sources, PageFetcher pages, Duration budget) {
        this.sources = List.copyOf(sources);
        this.pages = pages;
        this.budget = budget;
    }

    /** Whether any source can be asked; if not, the request is refused before it costs anything. */
    public boolean available() {
        return sources.stream().anyMatch(SupplierSource::enabled);
    }

    /**
     * @param query what the cafe typed
     * @param twoGisPhrases the 2GIS phrases of the category of the query, empty if the category is unknown
     * @return up to five candidates, best first; empty if nothing fits or every source failed
     */
    public List<Found> search(String query, List<String> twoGisPhrases, Context context) {
        long deadline = System.nanoTime() + budget.toNanos();
        Optional<SupplierSource> directory = source(CandidateSource.TWOGIS);
        Optional<SupplierSource> web = source(CandidateSource.WEB);
        List<RawCandidate> raw = new ArrayList<>();

        if (directory.isPresent()) {
            Set<String> phrases = new LinkedHashSet<>(twoGisPhrases.stream().limit(MAX_TWOGIS_QUERIES - 1).toList());
            phrases.add(query + " оптом");
            List<Callable<List<RawCandidate>>> tasks = phrases.stream()
                    .<Callable<List<RawCandidate>>>map(phrase -> () -> directory.get().search(phrase)).toList();
            runAll(tasks, deadline).forEach(raw::addAll);
            raw = distinct(raw);
            if (web.isPresent()) {
                raw = findMissingPhones(raw, web.get(), deadline);
            }
            raw = readSites(raw, 0, deadline);
        }
        List<Found> found = CandidateAssembler.assemble(raw, context, CandidateAssembler.MAX_CANDIDATES);
        if (found.size() < CandidateAssembler.MAX_CANDIDATES && web.isPresent() && System.nanoTime() < deadline) {
            int already = raw.size();
            SupplierSource webSource = web.get();
            List<Callable<List<RawCandidate>>> lookup = List.of(() -> webSource.search(query + " оптом Алматы поставщик"));
            runAll(lookup, deadline).forEach(raw::addAll);
            raw = readSites(raw, already, deadline);
            found = CandidateAssembler.assemble(raw, context, CandidateAssembler.MAX_CANDIDATES);
        }
        return found;
    }

    private Optional<SupplierSource> source(CandidateSource kind) {
        return sources.stream().filter(source -> source.kind() == kind && source.enabled()).findFirst();
    }

    /** The same business found by two of the queries is one. */
    private static List<RawCandidate> distinct(List<RawCandidate> raw) {
        List<RawCandidate> unique = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (RawCandidate candidate : raw) {
            if (seen.add(candidate.name().toLowerCase(java.util.Locale.ROOT) + "|" + String.valueOf(candidate.address()).toLowerCase(java.util.Locale.ROOT))) {
                unique.add(candidate);
            }
        }
        return unique;
    }

    /** A directory entry without a phone: the contacts of the same business from a web search. */
    private List<RawCandidate> findMissingPhones(List<RawCandidate> raw, SupplierSource web, long deadline) {
        List<Integer> missing = new ArrayList<>();
        for (int i = 0; i < raw.size() && missing.size() < MAX_PHONE_LOOKUPS; i++) {
            if (!raw.get(i).has(SourcingChannel.PHONE) && !raw.get(i).has(SourcingChannel.WHATSAPP)) {
                missing.add(i);
            }
        }
        List<Callable<Indexed>> tasks = new ArrayList<>();
        for (int index : missing) {
            RawCandidate candidate = raw.get(index);
            tasks.add(() -> new Indexed(index, contactsAbout(candidate, web.search(candidate.name() + " Алматы телефон"))));
        }
        List<RawCandidate> updated = new ArrayList<>(raw);
        for (Indexed result : runAll(tasks, deadline)) {
            updated.set(result.index(), updated.get(result.index()).withContacts(result.contacts()));
        }
        return updated;
    }

    private record Indexed(int index, List<RawContact> contacts) {
    }

    /** Contacts from the hits that are about this business: a hit that shares no word with its name is somebody else. */
    private static List<RawContact> contactsAbout(RawCandidate candidate, List<RawCandidate> hits) {
        List<String> nameStems = QueryNormalizer.stems(candidate.name()).stream().filter(stem -> stem.length() >= 4).toList();
        List<RawContact> contacts = new ArrayList<>();
        for (RawCandidate hit : hits) {
            List<String> hitStems = QueryNormalizer.stems(hit.snippet());
            boolean about = nameStems.stream().anyMatch(name -> hitStems.stream().anyMatch(stem -> QueryNormalizer.sameStem(stem, name)));
            if (about) {
                hit.contacts().stream().filter(contact -> contact.channel() != SourcingChannel.WEBSITE).forEach(contacts::add);
            }
        }
        return contacts;
    }

    /** The sites of the candidates (from {@code from} on): e-mail, WhatsApp, Telegram, phones, and the text for the word search. */
    private List<RawCandidate> readSites(List<RawCandidate> raw, int from, long deadline) {
        List<Callable<Page>> tasks = new ArrayList<>();
        for (int i = from; i < raw.size() && tasks.size() < MAX_PAGES; i++) {
            int index = i;
            raw.get(i).contacts().stream().filter(contact -> contact.channel() == SourcingChannel.WEBSITE).findFirst()
                    .ifPresent(site -> tasks.add(() -> pages.fetch(site.value())
                            .map(html -> new Page(index, ContactExtractor.extract(html), ContactExtractor.visibleText(html))).orElse(null)));
        }
        List<RawCandidate> updated = new ArrayList<>(raw);
        for (Page page : runAll(tasks, deadline)) {
            updated.set(page.index(), updated.get(page.index()).withContacts(page.contacts()).withPageText(page.text()));
        }
        return updated;
    }

    private record Page(int index, List<RawContact> contacts, String text) {
    }

    /** Runs the tasks in parallel until the deadline; a task that failed or is late gives nothing. */
    private <T> List<T> runAll(List<Callable<T>> tasks, long deadline) {
        long remaining = deadline - System.nanoTime();
        if (tasks.isEmpty() || remaining <= 0) {
            return List.of();
        }
        List<T> results = new ArrayList<>();
        try {
            for (Future<T> future : executor.invokeAll(tasks, remaining, TimeUnit.NANOSECONDS)) {
                if (future.isCancelled()) {
                    continue;
                }
                try {
                    T value = future.get();
                    if (value != null) {
                        results.add(value);
                    }
                } catch (ExecutionException e) {
                    log.debug("A source failed: {}", e.getCause() == null ? "?" : e.getCause().getClass().getSimpleName());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return results;
    }

    @Override
    public void destroy() {
        executor.shutdownNow();
    }
}
