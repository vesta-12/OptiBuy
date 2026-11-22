package kz.optibuy.sourcing.service.source;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import kz.optibuy.sourcing.service.match.QueryNormalizer;

/**
 * Merges what the sources found, scores every candidate and keeps the best ones (the "Оценка кандидата" of the contract):
 * <ul>
 *   <li>a 2GIS rubric that matches the words of the category +3;</li>
 *   <li>a word of the query in the name, the rubric, the snippet or on the page +2 (once);</li>
 *   <li>a sign of wholesale ({@code опт}, {@code дистрибьютор}, {@code поставка}, {@code склад}, {@code көтерме}) +1;</li>
 *   <li>an explicit WhatsApp or e-mail +1;</li>
 *   <li>a rubric of a business that is not a supplier (café, restaurant) -5.</li>
 * </ul>
 * A candidate needs the score of {@value #THRESHOLD}, a topical sign (the category rubric or a word of the query) and a
 * contact that is not a web site. The same supplier from two sources is one candidate: they share a phone or the domain of
 * the site. The reasons are codes; the service writes them in the language of the request.
 */
public final class CandidateAssembler {

    public static final int MAX_CANDIDATES = 5;
    static final int THRESHOLD = 2;
    private static final int MAX_REASONS = 4;
    private static final int MAX_PAGE_TEXT = 40_000;
    private static final Set<String> SHARED_HOSTS = Set.of("instagram.com", "facebook.com", "vk.com", "t.me", "wa.me", "telegram.me",
            "2gis.kz", "2gis.ru", "olx.kz", "kaspi.kz", "youtube.com", "tiktok.com", "ok.ru", "linktr.ee", "taplink.cc");

    /** What the request is about: the words of the query and the stems of its category (empty if the category is unknown). */
    public record Context(List<String> queryWords, List<String> rubricStems, List<String> foreignStems) {

        public Context {
            queryWords = List.copyOf(queryWords);
            rubricStems = List.copyOf(rubricStems);
            foreignStems = List.copyOf(foreignStems);
        }

        List<String> queryStems() {
            return queryWords.stream().map(QueryNormalizer::stem).toList();
        }
    }

    public enum ReasonKind { RUBRIC, NAME_MATCH, RUBRIC_MATCH, SNIPPET_MATCH, PAGE_MATCH, WHOLESALE, DIRECT, WEB }

    /** Why a candidate fits: a kind and the word or rubric it is about (for kinds that name one). */
    public record Reason(ReasonKind kind, String argument) {
    }

    public record FoundContact(SourcingChannel channel, String value, String display, boolean derived) {
    }

    public record Found(String name, String address, CandidateSource source, String sourceUrl, List<Reason> reasons,
            List<FoundContact> contacts, int score) {
    }

    private CandidateAssembler() {
    }

    /** The best candidates, best first, at most {@code limit}. */
    public static List<Found> assemble(List<RawCandidate> raw, Context context, int limit) {
        List<Found> found = new ArrayList<>();
        for (RawCandidate candidate : merge(raw)) {
            Found scored = score(candidate, context);
            if (scored != null) {
                found.add(scored);
            }
        }
        found.sort(Comparator.comparingInt(Found::score).reversed()
                .thenComparing(Comparator.comparingInt((Found f) -> directContacts(f)).reversed())
                .thenComparing(f -> f.source() == CandidateSource.TWOGIS ? 0 : 1));
        return found.size() > limit ? List.copyOf(found.subList(0, limit)) : List.copyOf(found);
    }

    private static int directContacts(Found found) {
        return (int) found.contacts().stream().filter(c -> !c.derived()
                && (c.channel() == SourcingChannel.WHATSAPP || c.channel() == SourcingChannel.EMAIL)).count();
    }

    // ------------------------------------------------------------------------------------------------- merging

    /** Candidates that share a phone or the domain of a site are one. 2GIS data (name, address, link) wins. */
    static List<RawCandidate> merge(List<RawCandidate> raw) {
        List<RawCandidate> merged = new ArrayList<>();
        List<Set<String>> keys = new ArrayList<>();
        for (RawCandidate candidate : raw) {
            Set<String> own = keysOf(candidate);
            int at = -1;
            for (int i = 0; i < merged.size() && at < 0; i++) {
                if (!java.util.Collections.disjoint(keys.get(i), own)) {
                    at = i;
                }
            }
            if (at < 0) {
                merged.add(candidate);
                keys.add(new LinkedHashSet<>(own));
            } else {
                merged.set(at, combine(merged.get(at), candidate));
                keys.get(at).addAll(own);
            }
        }
        return merged;
    }

    private static RawCandidate combine(RawCandidate first, RawCandidate second) {
        RawCandidate base = first.source() == CandidateSource.TWOGIS || second.source() != CandidateSource.TWOGIS ? first : second;
        RawCandidate other = base == first ? second : first;
        Set<String> rubrics = new LinkedHashSet<>(base.rubrics());
        rubrics.addAll(other.rubrics());
        String address = base.address() != null ? base.address() : other.address();
        String url = base.sourceUrl() != null ? base.sourceUrl() : other.sourceUrl();
        return new RawCandidate(base.name(), address, url, base.source(), new ArrayList<>(rubrics), base.contacts(),
                (base.snippet() + " " + other.snippet()).strip(), limit(base.pageText() + " " + other.pageText())).withContacts(other.contacts());
    }

    private static String limit(String text) {
        String stripped = text.strip();
        return stripped.length() > MAX_PAGE_TEXT ? stripped.substring(0, MAX_PAGE_TEXT) : stripped;
    }

    private static Set<String> keysOf(RawCandidate candidate) {
        Set<String> keys = new LinkedHashSet<>();
        for (RawContact contact : candidate.contacts()) {
            switch (contact.channel()) {
                case PHONE, WHATSAPP -> keys.add("tel:" + contact.value());
                case WEBSITE -> siteKey(contact.value()).ifPresent(keys::add);
                default -> { }
            }
        }
        if (candidate.source() == CandidateSource.WEB && candidate.sourceUrl() != null) {
            siteKey(candidate.sourceUrl()).ifPresent(keys::add);
        }
        return keys;
    }

    /** The domain of the site; for a social network or a directory also the first path segment, which names the page. */
    static java.util.Optional<String> siteKey(String url) {
        try {
            URI uri = new URI(url.strip());
            if (uri.getHost() == null) {
                return java.util.Optional.empty();
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            host = host.startsWith("www.") ? host.substring(4) : host;
            if (SHARED_HOSTS.contains(host)) {
                String[] path = uri.getPath() == null ? new String[0] : uri.getPath().split("/");
                String first = path.length > 1 ? path[1] : "";
                return first.isBlank() ? java.util.Optional.empty() : java.util.Optional.of("site:" + host + "/" + first.toLowerCase(Locale.ROOT));
            }
            return java.util.Optional.of("site:" + host);
        } catch (URISyntaxException e) {
            return java.util.Optional.empty();
        }
    }

    // ------------------------------------------------------------------------------------------------- scoring

    private static Found score(RawCandidate candidate, Context context) {
        int score = 0;
        boolean topical = false;
        List<Reason> reasons = new ArrayList<>();

        String rubricHit = candidate.rubrics().stream().filter(rubric -> matches(rubric, context.rubricStems())).findFirst().orElse(null);
        if (rubricHit != null) {
            score += 3;
            topical = true;
            reasons.add(new Reason(ReasonKind.RUBRIC, rubricHit));
        }
        Reason wordReason = queryWordReason(candidate, context);
        if (wordReason != null) {
            score += 2;
            topical = true;
            reasons.add(wordReason);
        }
        String all = candidate.name() + " " + String.join(" ", candidate.rubrics()) + " " + candidate.snippet() + " " + candidate.pageText();
        if (wholesale(all)) {
            score += 1;
            reasons.add(new Reason(ReasonKind.WHOLESALE, null));
        }
        if (candidate.has(SourcingChannel.WHATSAPP) || candidate.has(SourcingChannel.EMAIL)) {
            score += 1;
            reasons.add(new Reason(ReasonKind.DIRECT, null));
        }
        if (candidate.rubrics().stream().anyMatch(rubric -> matches(rubric, context.foreignStems()))) {
            score -= 5;
        }
        if (candidate.source() == CandidateSource.WEB) {
            reasons.add(new Reason(ReasonKind.WEB, null));
        }
        List<FoundContact> contacts = contactsOf(candidate);
        boolean reachable = contacts.stream().anyMatch(contact -> contact.channel() != SourcingChannel.WEBSITE);
        if (score < THRESHOLD || !topical || !reachable) {
            return null;
        }
        return new Found(candidate.name(), candidate.address(), candidate.source(), candidate.sourceUrl(),
                List.copyOf(reasons.size() > MAX_REASONS ? reasons.subList(0, MAX_REASONS) : reasons), contacts, score);
    }

    /** The strongest place of the first query word that is found: name, rubric, snippet, page. */
    private static Reason queryWordReason(RawCandidate candidate, Context context) {
        List<String> queryStems = context.queryStems();
        if (queryStems.isEmpty()) {
            return null;
        }
        String[][] places = {
            {candidate.name()}, candidate.rubrics().toArray(new String[0]), {candidate.snippet()}, {candidate.pageText()}};
        ReasonKind[] kinds = {ReasonKind.NAME_MATCH, ReasonKind.RUBRIC_MATCH, ReasonKind.SNIPPET_MATCH, ReasonKind.PAGE_MATCH};
        for (int i = 0; i < places.length; i++) {
            for (String text : places[i]) {
                List<String> stems = QueryNormalizer.stems(text);
                for (int w = 0; w < queryStems.size(); w++) {
                    String queryStem = queryStems.get(w);
                    if (stems.stream().anyMatch(stem -> QueryNormalizer.sameStem(stem, queryStem))) {
                        return new Reason(kinds[i], context.queryWords().get(w));
                    }
                }
            }
        }
        return null;
    }

    private static boolean matches(String text, List<String> stems) {
        if (stems.isEmpty()) {
            return false;
        }
        for (String stem : QueryNormalizer.stems(text)) {
            for (String wanted : stems) {
                if (QueryNormalizer.sameStem(stem, wanted)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean wholesale(String text) {
        for (String word : QueryNormalizer.normalize(text).split(" ")) {
            if (word.equals("опт") || word.equals("оптом") || word.startsWith("оптов") || word.startsWith("дистрибьют")
                    || word.startsWith("поставк") || word.startsWith("поставщик") || word.startsWith("склад") || word.startsWith("көтерме")) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------------- contacts

    /** In the order WHATSAPP, EMAIL, TELEGRAM, PHONE, WEBSITE; WhatsApp is derived from a mobile number if none is given. */
    static List<FoundContact> contactsOf(RawCandidate candidate) {
        List<FoundContact> contacts = new ArrayList<>();
        List<String> phones = values(candidate, SourcingChannel.PHONE, 3);
        List<String> whatsapp = values(candidate, SourcingChannel.WHATSAPP, 1);
        if (!whatsapp.isEmpty()) {
            contacts.add(new FoundContact(SourcingChannel.WHATSAPP, whatsapp.get(0), Phones.display(whatsapp.get(0)), false));
        } else {
            phones.stream().filter(Phones::isMobile).findFirst()
                    .ifPresent(phone -> contacts.add(new FoundContact(SourcingChannel.WHATSAPP, phone, Phones.display(phone), true)));
        }
        values(candidate, SourcingChannel.EMAIL, ContactExtractor.MAX_EMAILS)
                .forEach(email -> contacts.add(new FoundContact(SourcingChannel.EMAIL, email, email, false)));
        values(candidate, SourcingChannel.TELEGRAM, 1)
                .forEach(handle -> contacts.add(new FoundContact(SourcingChannel.TELEGRAM, handle, "@" + handle, false)));
        phones.forEach(phone -> contacts.add(new FoundContact(SourcingChannel.PHONE, phone, Phones.display(phone), false)));
        values(candidate, SourcingChannel.WEBSITE, 1).forEach(url -> contacts.add(new FoundContact(SourcingChannel.WEBSITE,
                httpsUrl(url), displayUrl(url), false)));
        return List.copyOf(contacts);
    }

    private static List<String> values(RawCandidate candidate, SourcingChannel channel, int max) {
        return candidate.contacts().stream().filter(contact -> contact.channel() == channel).map(RawContact::value).distinct()
                .limit(max).toList();
    }

    /** The contract says "https-URL". */
    static String httpsUrl(String url) {
        return url.regionMatches(true, 0, "http://", 0, 7) ? "https://" + url.substring(7) : url;
    }

    static String displayUrl(String url) {
        String shown = url.replaceFirst("(?i)^https?://", "").replaceFirst("^www\\.", "");
        shown = shown.endsWith("/") ? shown.substring(0, shown.length() - 1) : shown;
        return shown.length() > 60 ? shown.substring(0, 60) : shown;
    }
}
