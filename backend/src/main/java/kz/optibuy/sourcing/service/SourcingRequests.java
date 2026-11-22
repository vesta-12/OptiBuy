package kz.optibuy.sourcing.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;
import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.i18n.ApiLanguages;
import kz.optibuy.shared.ratelimit.RateLimiter;
import kz.optibuy.sourcing.persistence.SourcingStore;
import kz.optibuy.sourcing.persistence.SourcingStore.CandidateRow;
import kz.optibuy.sourcing.persistence.SourcingStore.RequestRow;
import kz.optibuy.sourcing.service.match.CategoryClassifier;
import kz.optibuy.sourcing.service.match.CategoryModel.Prediction;
import kz.optibuy.sourcing.service.match.Lexicon;
import kz.optibuy.sourcing.service.match.QueryNormalizer;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Context;
import kz.optibuy.sourcing.service.source.CandidateAssembler.Found;
import kz.optibuy.sourcing.service.source.CandidateAssembler.FoundContact;
import kz.optibuy.sourcing.service.source.CandidateSource;
import kz.optibuy.sourcing.service.source.SourcingChannel;
import kz.optibuy.sourcing.service.source.SupplierSearch;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The search for a supplier outside the platform (D-36, {@code docs/api/10-sourcing.md}): the request of a cafe, its
 * candidates, the mark "the cafe pressed write" and, on the first mark of a candidate, the plan of one anonymous invitation.
 * <p>
 * The request belongs to the organization of the path and to nobody else: every read names the organization, so another
 * cafe's request is "not found". The search runs outside any transaction (it waits for other servers up to the budget), the
 * result is saved in a short one.
 */
@Service
public class SourcingRequests {

    /** {@code SourcingContact} of the contract. */
    public record Contact(SourcingChannel channel, String value, String display, boolean derived) {
    }

    /** {@code SourcingCandidate} of the contract. */
    public record Candidate(UUID id, String name, String address, CandidateSource source, String sourceUrl,
            List<String> reasons, List<Contact> contacts, List<SourcingChannel> contactedChannels) {
    }

    public record Category(UUID id, String name) {
    }

    /** {@code SourcingRequest} of the contract. */
    public record Request(UUID id, String query, String quantity, String note, Category category, String message,
            List<Candidate> candidates, Instant createdAt) {
    }

    static final String POLICY = "sourcing-search-org";
    private static final Logger log = LoggerFactory.getLogger(SourcingRequests.class);

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final CategoryDirectory categories;
    private final CategoryClassifier classifier;
    private final SupplierSearch search;
    private final SourcingStore store;
    private final SourcingMessages texts;
    private final InviteScheduler invitations;
    private final RateLimiter.Policy limit;
    private final RateLimiter limiter;
    private final TransactionTemplate transaction;
    private final JsonMapper json;
    private final Clock clock = Clock.systemUTC();

    SourcingRequests(OrganizationAccess access, CafeBranches cafes, CategoryDirectory categories, CategoryClassifier classifier,
            SupplierSearch search, SourcingStore store, SourcingMessages texts, InviteScheduler invitations, RateLimiter limiter,
            PlatformTransactionManager transactionManager, JsonMapper json) {
        this.access = access;
        this.cafes = cafes;
        this.categories = categories;
        this.classifier = classifier;
        this.search = search;
        this.store = store;
        this.texts = texts;
        this.invitations = invitations;
        this.limiter = limiter;
        this.limit = limiter.policy(POLICY);
        this.transaction = new TransactionTemplate(transactionManager);
        this.json = json;
    }

    /**
     * @param quantity {@code null} if not given
     * @param note {@code null} if not given
     * @throws ApiException 404 for an organization that is not the user's or not a cafe, 403 without the right,
     *         503 {@code SOURCING_UNAVAILABLE} when no source is configured, 429 when the cafe has used up its requests
     */
    public Request create(UUID organizationId, UUID userId, String query, String quantity, String note, Locale requested) {
        access.require(organizationId, userId, PURCHASES_EDIT);
        cafes.requireCafe(organizationId);
        if (!search.available()) {
            throw SourcingErrors.unavailable();
        }
        // after the access check, so that nobody can use up the requests of an organization that is not theirs; before the work
        limiter.acquire(limit.subject(organizationId.toString()));

        Locale language = language(requested);
        Optional<Prediction> prediction = classifier.classify(query);
        Optional<Lexicon.Entry> entry = prediction.flatMap(found -> classifier.entry(found.slug()));
        UUID categoryId = prediction.map(found -> categories.selectableIdsBySlug().get(found.slug())).orElse(null);
        Context context = new Context(new ArrayList<>(new LinkedHashSet<>(QueryNormalizer.words(query))),
                entry.map(Lexicon.Entry::rubricStems).orElse(List.of()), entry.map(Lexicon.Entry::foreignStems).orElse(List.of()));
        List<Found> found = search.search(query, entry.map(Lexicon.Entry::twoGisQueries).orElse(List.of()), context);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS); // what the database keeps
        RequestRow request = new RequestRow(UUID.randomUUID(), organizationId, query, quantity, note, language.getLanguage(), categoryId,
                texts.requestMessage(query, quantity, note, language), now);
        List<CandidateRow> rows = new ArrayList<>();
        for (int i = 0; i < found.size(); i++) {
            rows.add(candidateRow(request.id(), i, found.get(i), language));
        }
        transaction.executeWithoutResult(status -> {
            store.insertRequest(request, userId);
            rows.forEach(store::insertCandidate);
        });
        log.debug("A sourcing request was made: candidates={}", rows.size());
        return view(request, rows, requested);
    }

    /** @throws ApiException 404 for a request of another organization or a deleted one */
    @Transactional(readOnly = true)
    public Request get(UUID organizationId, UUID userId, UUID requestId, Locale requested) {
        access.require(organizationId, userId, PURCHASES_READ);
        cafes.requireCafe(organizationId);
        RequestRow request = store.findRequest(organizationId, requestId).orElseThrow(SourcingErrors::requestNotFound);
        return view(request, store.candidates(requestId), requested);
    }

    /**
     * The cafe pressed "write" in a channel of the candidate. Repeating it changes nothing. The first mark of a candidate plans
     * the invitation, if no contact of the candidate was invited before; the answer does not say whether it did.
     *
     * @param channelText the channel as the client wrote it; one that is not a channel of the candidate, or is a call or a
     *        web page, is {@code 400 VALIDATION_FAILED}
     */
    @Transactional
    public Candidate markContacted(UUID organizationId, UUID userId, UUID requestId, UUID candidateId, String channelText) {
        access.require(organizationId, userId, PURCHASES_EDIT);
        cafes.requireCafe(organizationId);
        RequestRow request = store.findRequest(organizationId, requestId).orElseThrow(SourcingErrors::requestNotFound);
        CandidateRow row = store.lockCandidate(organizationId, requestId, candidateId).orElseThrow(SourcingErrors::candidateNotFound);

        List<Contact> contacts = readContacts(row.contacts());
        SourcingChannel channel = channel(channelText, contacts);
        Set<SourcingChannel> contacted = new LinkedHashSet<>(readChannels(row.contactedChannels()));
        if (!contacted.contains(channel)) {
            contacted.add(channel);
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS); // what the database keeps
            boolean first = row.firstContactedAt() == null;
            List<SourcingChannel> ordered = contacted.stream().sorted(Comparator.naturalOrder()).toList();
            store.markContacted(row.id(), json.writeValueAsString(ordered), first ? now : row.firstContactedAt());
            row = new CandidateRow(row.id(), row.requestId(), row.position(), row.name(), row.address(), row.source(), row.sourceUrl(),
                    row.reasons(), row.contacts(), json.writeValueAsString(ordered), first ? now : row.firstContactedAt());
            if (first) {
                invitations.planFor(row.id(), contacts, request.query(), request.language(), now);
            }
        }
        return candidateView(row);
    }

    // ------------------------------------------------------------------------------------------ views and rows

    private Request view(RequestRow request, List<CandidateRow> rows, Locale requested) {
        Category category = request.categoryId() == null ? null
                : categories.find(request.categoryId()).map(ref -> new Category(ref.id(), ref.name(requested))).orElse(null);
        return new Request(request.id(), request.query(), request.quantity(), request.note(), category, request.message(),
                rows.stream().map(this::candidateView).toList(), request.createdAt());
    }

    private Candidate candidateView(CandidateRow row) {
        return new Candidate(row.id(), row.name(), row.address(), CandidateSource.valueOf(row.source()), row.sourceUrl(),
                readReasons(row.reasons()), readContacts(row.contacts()), readChannels(row.contactedChannels()));
    }

    private CandidateRow candidateRow(UUID requestId, int position, Found found, Locale language) {
        List<String> reasons = found.reasons().stream().map(reason -> texts.reason(reason, language)).toList();
        List<Contact> contacts = found.contacts().stream().map(SourcingRequests::contact).toList();
        return new CandidateRow(UUID.randomUUID(), requestId, position, found.name(), found.address(), found.source().name(),
                found.sourceUrl(), json.writeValueAsString(reasons), json.writeValueAsString(contacts), "[]", null);
    }

    private static Contact contact(FoundContact found) {
        return new Contact(found.channel(), found.value(), found.display(), found.derived());
    }

    private List<String> readReasons(String text) {
        List<String> reasons = new ArrayList<>();
        json.readTree(text).forEach(node -> reasons.add(node.asString()));
        return reasons;
    }

    private List<Contact> readContacts(String text) {
        List<Contact> contacts = new ArrayList<>();
        for (JsonNode node : json.readTree(text)) {
            contacts.add(new Contact(SourcingChannel.valueOf(node.path("channel").asString()), node.path("value").asString(),
                    node.path("display").asString(), node.path("derived").asBoolean(false)));
        }
        return contacts;
    }

    private List<SourcingChannel> readChannels(String text) {
        List<SourcingChannel> channels = new ArrayList<>();
        json.readTree(text).forEach(node -> channels.add(SourcingChannel.valueOf(node.asString())));
        return channels;
    }

    /** The channel of the body must be one the candidate has and one that a person writes in. */
    private static SourcingChannel channel(String text, List<Contact> contacts) {
        SourcingChannel channel;
        try {
            channel = SourcingChannel.valueOf(text == null ? "" : text.strip());
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException("channel", "VALIDATION.sourcingChannel");
        }
        if (!channel.writable() || contacts.stream().noneMatch(contact -> contact.channel() == channel)) {
            throw new FieldValidationException("channel", "VALIDATION.sourcingChannel");
        }
        return channel;
    }

    private static Locale language(Locale requested) {
        return ApiLanguages.KK.getLanguage().equals(requested.getLanguage()) ? ApiLanguages.KK : ApiLanguages.RU;
    }
}
