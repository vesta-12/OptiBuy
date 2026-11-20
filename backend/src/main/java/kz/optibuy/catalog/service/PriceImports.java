package kz.optibuy.catalog.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.imports.ColumnInfo;
import kz.optibuy.catalog.imports.ColumnMapping;
import kz.optibuy.catalog.imports.ColumnMapping.AttributeColumn;
import kz.optibuy.catalog.imports.ColumnMapping.PricePer;
import kz.optibuy.catalog.imports.CellParsers;
import kz.optibuy.catalog.imports.ImportFileException;
import kz.optibuy.catalog.imports.ImportParser;
import kz.optibuy.catalog.imports.ImportStats;
import kz.optibuy.catalog.imports.MatchInfo;
import kz.optibuy.catalog.imports.ParsedRow;
import kz.optibuy.catalog.imports.RowEvaluator;
import kz.optibuy.catalog.imports.RowEvaluator.Verdict;
import kz.optibuy.catalog.imports.RowIssue;
import kz.optibuy.catalog.imports.TableReader;
import kz.optibuy.catalog.ProductNames;
import kz.optibuy.catalog.persistence.Offer;
import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.persistence.OfferProducts;
import kz.optibuy.catalog.persistence.OfferRepository;
import kz.optibuy.catalog.persistence.PriceImport;
import kz.optibuy.catalog.persistence.PriceImportFiles;
import kz.optibuy.catalog.persistence.PriceImportRepository;
import kz.optibuy.catalog.persistence.PriceImportRow;
import kz.optibuy.catalog.persistence.PriceImportRowRepository;
import kz.optibuy.catalog.persistence.ProductMatches;
import kz.optibuy.catalog.persistence.ProductMatches.Hit;
import kz.optibuy.catalog.persistence.ProductMatches.Known;
import kz.optibuy.identity.UserNames;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.staff.StaffAccess;
import kz.optibuy.supplier.SupplierCard;
import kz.optibuy.supplier.SupplierDirectory;
import org.springframework.http.HttpStatus;

/**
 * Price list import by an operator, on behalf of a supplier that nobody manages yet (M-04; F-OPS-05, S-02,
 * {@code docs/api/06-supplier.md} "Импорт", {@code 08-admin.md}). Every method starts with
 * {@link StaffAccess#requireOperator}: anybody who is not an operator gets {@code 404}, and so does a supplier that does
 * not exist or has an organization of its own (then it manages itself).
 * <p>
 * The file is data. It is read, never run; what is read is judged row by row, and a row that is not understood is an issue
 * for a person, never a guess. A missing price stays unknown ({@code null}, never 0) and a price per box stays a price per
 * box. Parsing is synchronous: an upload ends in {@code NEEDS_MAPPING}, {@code READY_FOR_REVIEW} or {@code FAILED}.
 * <p>
 * Publishing writes the offers of the rows that are {@code VALID}, or {@code WARNING} and acknowledged, in one
 * transaction. Nothing in the file reaches a café before that, and a published import cannot be changed or cancelled.
 */
@Service
public class PriceImports {

    /** A publication with no row that can be published. */
    static final String NOTHING_TO_PUBLISH = "NOTHING_TO_PUBLISH";

    /** The file may be at most this large ({@code docs/api/07-files.md}: a price list is up to 5 MB). */
    public static final long MAX_FILE_BYTES = 5L * 1024 * 1024;
    public static final int MAX_BULK = 500;

    private static final int SIMILAR_CANDIDATES = 3;
    /** A candidate this close is proposed as the product of the row (still uncertain until a person says so). */
    private static final double PROPOSE_FROM = 0.5;
    private static final Pattern ATTRIBUTE_KEY = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final Set<String> ROW_STATUSES = Set.of(RowEvaluator.STATUS_VALID, RowEvaluator.STATUS_WARNING, RowEvaluator.STATUS_ERROR,
            RowEvaluator.STATUS_EXCLUDED);
    private static final Set<String> ACTIONS = Set.of(RowEvaluator.ACTION_CREATE, RowEvaluator.ACTION_UPDATE, RowEvaluator.ACTION_SKIP);
    private static final Map<String, String> SORTABLE = Map.of("createdAt", "createdAt");

    // ---- what comes in --------------------------------------------------------------------------------------------

    /** The fields of {@code parsed} that a person changes; {@code null} means "not sent, leave as it is". */
    public record ParsedChanges(String title, Optional<String> brand, Optional<UUID> categoryId, PackSpec pack, Price price,
            Availability availability) {
    }

    /** {@code PATCH} of a row; {@code productId}: empty = "no product", {@code null} = not sent. */
    public record RowChanges(ParsedChanges parsed, Optional<UUID> productId, String action, Boolean acknowledged) {
    }

    // ---- the answer, as in the contract ({@code PriceImport}, {@code ImportRow}) ----------------------------------

    public record FileView(UUID id, String name, String contentType, long size, String purpose, String status,
            Instant uploadedAt) {
    }

    public record UserView(UUID id, String displayName) {
    }

    public record FailureView(String code, String message) {
    }

    public record PriceImportView(UUID id, String target, String status, FileView file, List<String> sheets, String sheet,
            Integer headerRow, List<ColumnInfo> columns, ColumnMapping mapping, ImportStats stats, FailureView failure,
            UserView createdBy, Instant createdAt, Instant publishedAt, long version) {
    }

    public record ParsedView(String title, String brand, UUID categoryId, PackSpec pack, Price price,
            Availability availability) {
    }

    public record IssueView(String code, String field, String message) {
    }

    public record CandidateView(UUID productId, String name) {
    }

    public record MatchView(UUID productId, String productName, String status, List<CandidateView> candidates) {
    }

    public record ImportRowView(UUID id, int rowNumber, Map<String, String> raw, ParsedView parsed, String status,
            List<IssueView> issues, MatchView match, String action, UUID existingOfferId, boolean acknowledged,
            long version) {
    }

    public record BulkResult(int updated) {
    }

    private final StaffAccess staff;
    private final SupplierDirectory suppliers;
    private final PriceImportRepository imports;
    private final PriceImportRowRepository rows;
    private final PriceImportFiles files;
    private final ProductMatches matches;
    private final OfferRepository offers;
    private final SupplierOffers offerRules;
    private final CategoryDirectory categories;
    private final UserNames userNames;
    private final ApiMessages messages;
    private final Clock clock;

    PriceImports(StaffAccess staff, SupplierDirectory suppliers, PriceImportRepository imports, PriceImportRowRepository rows,
            PriceImportFiles files, ProductMatches matches, OfferRepository offers, SupplierOffers offerRules,
            CategoryDirectory categories, UserNames userNames, ApiMessages messages, ObjectProvider<Clock> clock) {
        this.staff = staff;
        this.suppliers = suppliers;
        this.imports = imports;
        this.rows = rows;
        this.files = files;
        this.matches = matches;
        this.offers = offers;
        this.offerRules = offerRules;
        this.categories = categories;
        this.userNames = userNames;
        this.messages = messages;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    // ------------------------------------------------------------------------------------------------- reading

    /** @throws ApiException 404 for anybody who is not an operator, and for a supplier that is missing or manages itself */
    @Transactional(readOnly = true)
    public Page<PriceImportView> list(UUID userId, UUID supplierId, Pageable pageable) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<PriceImport> found = imports.findBySupplierIdAndTarget(supplierId, PriceImport.TARGET_SUPPLIER_PUBLIC, page);
        Map<UUID, String> names = userNames.displayNames(found.getContent().stream().map(PriceImport::getCreatedBy).toList());
        return found.map(imported -> view(imported, names));
    }

    @Transactional(readOnly = true)
    public PriceImportView get(UUID userId, UUID supplierId, UUID importId) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        return view(requireImport(importId, supplierId));
    }

    /** @throws FieldValidationException 400 for a status or an issue code that does not exist */
    @Transactional(readOnly = true)
    public Page<ImportRowView> rows(UUID userId, UUID supplierId, UUID importId, List<String> statuses, String issue,
            Pageable pageable, Locale language) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        PriceImport imported = requireImport(importId, supplierId);
        Set<String> wanted = new LinkedHashSet<>(statuses == null ? List.of() : statuses);
        if (!ROW_STATUSES.containsAll(wanted)) {
            throw new FieldValidationException("status", "VALIDATION.invalid");
        }
        String filter = "[]";
        if (issue != null && !issue.isBlank()) {
            try {
                filter = "[{\"code\":\"" + RowIssue.Code.valueOf(issue.strip()).name() + "\"}]";
            } catch (IllegalArgumentException unknown) {
                throw new FieldValidationException("issue", "VALIDATION.invalid");
            }
        }
        Pageable page = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        Page<PriceImportRow> found = rows.search(imported.getId(), wanted.isEmpty() ? ROW_STATUSES : wanted, filter, page);
        return found.map(row -> rowView(row, language));
    }

    // ------------------------------------------------------------------------------------------------- upload and mapping

    /**
     * Stores the file and reads it at once.
     *
     * @throws ApiException 415 {@code UNSUPPORTED_MEDIA_TYPE} for a file that is neither an {@code .xlsx} nor a
     *         {@code .csv} by its content; 413 {@code PAYLOAD_TOO_LARGE}
     */
    @Transactional
    public PriceImportView upload(UUID userId, UUID supplierId, String fileName, byte[] content, Locale language) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        if (content.length == 0) {
            throw new FieldValidationException("file", "VALIDATION.required");
        }
        if (content.length > MAX_FILE_BYTES) {
            throw ApiException.of(HttpStatus.CONTENT_TOO_LARGE, ErrorCodes.PAYLOAD_TOO_LARGE, "The price list is over the limit");
        }
        String name = cleanFileName(fileName);
        TableReader.Kind kind = TableReader.detect(name, content);
        if (kind == null) {
            throw ApiException.of(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCodes.UNSUPPORTED_MEDIA_TYPE,
                    "A price list is an .xlsx or a .csv file");
        }
        Instant now = clock.instant();
        UUID id = files.insert(supplierId, userId, name, kind.contentType(), content, now);
        PriceImport imported = imports.findById(id).orElseThrow();
        parseInto(imported, kind, content, null, null, null, now);
        return view(imports.saveAndFlush(imported));
    }

    /**
     * Replaces the sheet, the header row and the mapping, and reads the file again; the rows and what was decided about
     * them are replaced.
     *
     * @throws ApiException 404; 409 {@code CONCURRENT_MODIFICATION} for a stale version; 409 {@code CONFLICT} for an import
     *         that is no longer open
     */
    @Transactional
    public PriceImportView changeMapping(UUID userId, UUID supplierId, UUID importId, String sheet, Integer headerRow,
            ColumnMapping mapping, long clientVersion) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        PriceImport imported = requireImport(importId, supplierId);
        VersionCheck.require(clientVersion, imported.getVersion());
        requireOpen(imported);
        checkedMapping(mapping, imported.getColumns().size(), imported);
        if (sheet != null && !imported.getSheets().isEmpty() && !imported.getSheets().contains(sheet)) {
            throw new FieldValidationException("sheet", "VALIDATION.invalid");
        }
        if (headerRow != null && headerRow < 1) {
            throw new FieldValidationException("headerRow", "VALIDATION.invalid");
        }
        byte[] content = files.content(imported.getId()).orElseThrow();
        TableReader.Kind kind = TableReader.detect(imported.getFileName(), content);
        parseInto(imported, kind, content, sheet != null ? sheet : imported.getSheet(),
                headerRow != null ? headerRow : imported.getHeaderRow(), mapping, clock.instant());
        return view(imports.saveAndFlush(imported));
    }

    // ------------------------------------------------------------------------------------------------- the rows

    @Transactional
    public ImportRowView changeRow(UUID userId, UUID supplierId, UUID importId, UUID rowId, RowChanges changes,
            long clientVersion, Locale language) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        PriceImport imported = requireImport(importId, supplierId);
        PriceImportRow row = rows.findByIdAndPriceImportId(rowId, imported.getId())
                .orElseThrow(() -> ApiException.notFound("Row not found").withMessage("NOT_FOUND.importRow"));
        VersionCheck.require(clientVersion, row.getVersion());
        requireOpen(imported);
        if (changes.action() != null && !ACTIONS.contains(changes.action())) {
            throw new FieldValidationException("action", "VALIDATION.invalid");
        }

        ParsedRow parsed = row.getParsed();
        MatchInfo match = row.getMatch();
        boolean excluded = row.isExcluded();
        boolean touched = false;
        if (changes.parsed() != null) {
            parsed = applyParsed(parsed, changes.parsed());
            touched = true;
        }
        if (changes.productId() != null) {
            UUID productId = changes.productId().orElse(null);
            if (productId == null) {
                match = match.cleared();
            } else {
                offerRules.requireBindable(productId, supplierId);
                Known known = matches.known(productId)
                        .orElseThrow(() -> new FieldValidationException("productId", "VALIDATION.productNotAvailable"));
                match = match.confirmed(known.id(), known.name());
                if (parsed.categoryId() == null) {
                    parsed = parsed.withCategory(known.categoryId()).withoutNotesAbout("categoryId");
                }
            }
            touched = true;
        }
        if (changes.action() != null) {
            switch (changes.action()) {
                case RowEvaluator.ACTION_SKIP -> excluded = true;
                case RowEvaluator.ACTION_CREATE -> {
                    excluded = false;
                    parsed = parsed.withPreferCreate(true);
                }
                default -> {
                    excluded = false;
                    parsed = parsed.withPreferCreate(false);
                }
            }
        }
        boolean acknowledged = changes.acknowledged() != null ? changes.acknowledged() : touched ? false : row.isAcknowledged();

        Verdict verdict = RowEvaluator.evaluate(parsed, match, excluded, acknowledged, existingOffer(supplierId, parsed, null));
        row.changeParsed(parsed);
        row.changeMatch(match);
        row.acknowledge(acknowledged);
        row.apply(verdict);
        PriceImportRow saved = rows.saveAndFlush(row);
        recount(imported);
        return rowView(saved, language);
    }

    /**
     * {@code EXCLUDE}, {@code INCLUDE} (the row is judged again) or {@code ACKNOWLEDGE} (only for a row that has nothing but
     * warnings, or a missing price that is accepted as «цена по запросу»). Ids of rows of another import are not touched.
     */
    @Transactional
    public BulkResult changeRows(UUID userId, UUID supplierId, UUID importId, List<UUID> rowIds, String operation) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        PriceImport imported = requireImport(importId, supplierId);
        requireOpen(imported);
        if (rowIds == null || rowIds.isEmpty()) {
            throw new FieldValidationException("rowIds", "VALIDATION.required");
        }
        if (rowIds.size() > MAX_BULK) {
            throw new FieldValidationException("rowIds", "VALIDATION.tooMany");
        }
        if (rowIds.contains(null)) {
            throw new FieldValidationException("rowIds", "VALIDATION.invalid");
        }
        if (!Set.of("EXCLUDE", "INCLUDE", "ACKNOWLEDGE").contains(operation)) {
            throw new FieldValidationException("operation", "VALIDATION.invalid");
        }
        Set<UUID> ids = new LinkedHashSet<>(rowIds);
        Existing existing = existingOffers(supplierId);
        int updated = 0;
        for (PriceImportRow row : rows.findByPriceImportIdAndIdIn(imported.getId(), ids)) {
            boolean excluded = row.isExcluded();
            boolean acknowledged = row.isAcknowledged();
            switch (operation) {
                case "EXCLUDE" -> excluded = true;
                case "INCLUDE" -> excluded = false;
                default -> acknowledged = true;
            }
            Verdict verdict = RowEvaluator.evaluate(row.getParsed(), row.getMatch(), excluded, acknowledged,
                    existing.find(row.getParsed()));
            if ("ACKNOWLEDGE".equals(operation) && !(RowEvaluator.STATUS_WARNING.equals(verdict.status()))) {
                continue;
            }
            boolean changed = !verdict.status().equals(row.getStatus()) || acknowledged != row.isAcknowledged()
                    || !verdict.action().equals(row.getAction());
            if (changed) {
                row.acknowledge(acknowledged);
                row.apply(verdict);
                updated++;
            }
        }
        rows.flush();
        recount(imported);
        return new BulkResult(updated);
    }

    // ------------------------------------------------------------------------------------------------- publishing

    /**
     * Writes the offers of the rows that may be published, as {@code PUBLISHED}; the rest stay in the import. The source
     * of an offer is the source of the supplier's profile ({@code DEMO} only for a demo supplier). A price or a pack
     * moves its date only when its value changed; a row with {@code MATCH_UNCERTAIN} becomes an offer whose match
     * waits for a review ({@code PENDING_REVIEW}).
     *
     * @throws ApiException 404; 409 {@code CONCURRENT_MODIFICATION}; 409 {@code CONFLICT} for an import that is not open for
     *         review; 409 {@code NOTHING_TO_PUBLISH}; 409 {@code PRODUCT_NOT_REVIEWED}
     */
    @Transactional
    public PriceImportView publish(UUID userId, UUID supplierId, UUID importId, long clientVersion) {
        staff.requireOperator(userId);
        SupplierCard supplier = requireUnmanaged(supplierId);
        PriceImport imported = requireImport(importId, supplierId);
        VersionCheck.require(clientVersion, imported.getVersion());
        if (!PriceImport.STATUS_READY_FOR_REVIEW.equals(imported.getStatus())) {
            throw ApiException.conflict(ErrorCodes.CONFLICT, "The import is not waiting for review").withMessage("CONFLICT.importState");
        }
        List<PriceImportRow> publishable = rows.findByPriceImportIdOrderByRowNumber(imported.getId()).stream()
                .filter(row -> !RowEvaluator.ACTION_SKIP.equals(row.getAction()) && new Verdict(row.getStatus(), row.getIssues(),
                        row.getAction(), row.getExistingOfferId()).publishable(row.isAcknowledged()))
                .toList();
        if (publishable.isEmpty()) {
            throw ApiException.conflict(NOTHING_TO_PUBLISH, "No row can be published");
        }

        Instant now = clock.instant();
        DataSource source = sourceOf(supplier);
        Map<UUID, Offer> live = new HashMap<>();
        offers.findLive(supplierId).forEach(offer -> live.put(offer.getId(), offer));
        for (PriceImportRow row : publishable) {
            publishRow(imported, row, supplier, source, live, now);
        }
        offers.flush();
        ImportStats counts = stats(imported.getId(), publishable.size());
        imported.publish(counts, now);
        return view(imports.saveAndFlush(imported));
    }

    private void publishRow(PriceImport imported, PriceImportRow row, SupplierCard supplier, DataSource source,
            Map<UUID, Offer> live, Instant now) {
        ParsedRow parsed = row.getParsed();
        String title = offerRules.checkedTitle(parsed.title());
        PackSpec pack = SupplierOffers.checkedPack(parsed.pack());
        Price price = SupplierOffers.checkedPrice(parsed.price(), pack);
        String sku = SupplierOffers.blankToNull(parsed.sku(), "sku", SupplierOffers.MAX_SKU);
        String brand = SupplierOffers.cleanBrand(parsed.brand());
        offerRules.requireSelectable(parsed.categoryId());
        UUID productId = row.getMatch().productId();
        if (productId != null) {
            offerRules.requireBindable(productId, supplier.id());
        }
        Offer offer = row.getExistingOfferId() == null ? null : live.get(row.getExistingOfferId());
        // D-34: an offer on a product has the brand of the product, whatever the price list says
        UUID boundProduct = productId != null ? productId : offer == null ? null : offer.getProductId();
        if (boundProduct != null) {
            Optional<OfferProducts.Bound> bound = offerRules.boundProduct(boundProduct);
            if (bound.isPresent()) {
                brand = bound.get().brand();
            }
        }
        if (offer == null) {
            offer = Offer.draft(supplier.id(), title, pack, price, parsed.availability(), now);
            offer.describe(title, sku, brand, parsed.categoryId(), parsed.attributes(), now);
        } else {
            offer.describe(title, sku, brand, parsed.categoryId(),
                    parsed.attributes().isEmpty() ? offer.getAttributes() : parsed.attributes(), now);
            offer.changePack(pack, now);
            offer.changePrice(price, now);
            if (parsed.availability() != Availability.UNKNOWN) {
                offer.changeAvailability(parsed.availability(), now);
            }
        }
        if (productId != null && !productId.equals(offer.getProductId())) {
            if (row.getMatch().uncertain()) {
                offer.matchUncertain(productId, now);
            } else {
                offer.matchTo(productId, now);
            }
        }
        offer.importedFrom(imported.getId(), source, supplier.isDemo(), now);
        if (!Offer.STATUS_PUBLISHED.equals(offer.getStatus())) {
            offer.publish(now);
        }
        offers.save(offer);
        live.put(offer.getId(), offer);
    }

    /** The source of the profile; {@code DEMO} is only for a demo supplier, any other profile that says it is an import. */
    private static DataSource sourceOf(SupplierCard supplier) {
        DataSource profile = supplier.source();
        if (supplier.isDemo()) {
            return new DataSource(DataSource.Kind.DEMO, profile.label(), null);
        }
        DataSource.Kind kind = profile.kind() == DataSource.Kind.DEMO ? DataSource.Kind.IMPORT : profile.kind();
        return new DataSource(kind, profile.label(), profile.url());
    }

    /** @throws ApiException 409 {@code CONFLICT} for an import that is published; cancelling twice is not an error */
    @Transactional
    public void cancel(UUID userId, UUID supplierId, UUID importId) {
        staff.requireOperator(userId);
        requireUnmanaged(supplierId);
        PriceImport imported = requireImport(importId, supplierId);
        if (PriceImport.STATUS_PUBLISHED.equals(imported.getStatus())) {
            throw ApiException.conflict(ErrorCodes.CONFLICT, "A published import cannot be cancelled")
                    .withMessage("CONFLICT.importPublished");
        }
        if (!PriceImport.STATUS_CANCELLED.equals(imported.getStatus())) {
            imported.cancel(clock.instant());
            imports.saveAndFlush(imported);
        }
    }

    // ------------------------------------------------------------------------------------------------- parsing

    /** Reads the file, replaces the rows and sets the import to what was found, or to {@code FAILED}. */
    private void parseInto(PriceImport imported, TableReader.Kind kind, byte[] content, String sheet, Integer headerRow,
            ColumnMapping mapping, Instant now) {
        rows.deleteAllOf(imported.getId());
        rows.flush();
        try {
            TableReader.Table table = TableReader.read(kind, content, sheet);
            ImportParser.Outcome outcome = ImportParser.parse(table, headerRow, mapping, categories.selectableByLabel());
            List<PriceImportRow> built = new ArrayList<>();
            Existing existing = existingOffers(imported.getSupplierId());
            boolean demo = suppliers.find(imported.getSupplierId()).map(SupplierCard::isDemo).orElse(false);
            for (ImportParser.Line line : outcome.lines()) {
                built.add(buildRow(imported, line, existing, demo));
            }
            rows.saveAll(built);
            rows.flush();
            imported.parsed(outcome.sheets(), outcome.sheet(), outcome.headerRow(), outcome.columns(), outcome.mapping(),
                    stats(imported.getId(), 0), now);
        } catch (ImportFileException unreadable) {
            imported.failed(unreadable.code(), unreadable.getMessage(), now);
        }
    }

    private PriceImportRow buildRow(PriceImport imported, ImportParser.Line line, Existing existing, boolean demo) {
        Matched matched = match(line.parsed(), imported.getSupplierId(), demo);
        boolean excluded = matched.parsed().duplicateOf() != null;
        Verdict verdict = RowEvaluator.evaluate(matched.parsed(), matched.match(), excluded, false,
                existing.find(matched.parsed()));
        return PriceImportRow.of(imported.getId(), line.rowNumber(), line.raw(), matched.parsed(), matched.match(), excluded,
                verdict);
    }

    private record Matched(ParsedRow parsed, MatchInfo match) {
    }

    /**
     * The product of the common catalog the row is about. The same name (case, {@code ё} and spaces ignored) in the same
     * category is {@code EXACT}. Otherwise the three most similar names are candidates and the row is uncertain; the best one
     * is proposed when it is close enough. Nothing similar: the offer is made without a product.
     */
    private Matched match(ParsedRow parsed, UUID supplierId, boolean demo) {
        if (parsed.title() == null) {
            return new Matched(parsed, MatchInfo.none());
        }
        String name = CellParsers.normalizeName(parsed.title());
        List<Hit> same = matches.sameName(name, supplierId, demo).stream()
                .filter(hit -> parsed.categoryId() == null || parsed.categoryId().equals(hit.categoryId())).toList();
        if (same.size() > 1 && parsed.brand() != null && !parsed.brand().isBlank()) {
            // D-34: the same name of several brands is several products; the brand of the row picks one
            String brandKey = ProductNames.key(parsed.brand());
            List<Hit> ofBrand = same.stream().filter(hit -> ProductNames.key(hit.brand()).equals(brandKey)).toList();
            same = ofBrand.isEmpty() ? same : ofBrand;
        }
        if (same.size() == 1) {
            Hit hit = same.getFirst();
            return new Matched(withCategoryOf(parsed, hit), MatchInfo.exact(hit.id(), hit.name()));
        }
        List<Hit> candidates = new ArrayList<>(same);
        for (Hit hit : matches.similar(name, supplierId, parsed.categoryId(), SIMILAR_CANDIDATES, demo)) {
            if (candidates.stream().noneMatch(known -> known.id().equals(hit.id()))) {
                candidates.add(hit);
            }
        }
        if (candidates.size() > SIMILAR_CANDIDATES) {
            candidates = candidates.subList(0, SIMILAR_CANDIDATES);
        }
        if (candidates.isEmpty()) {
            return new Matched(parsed, MatchInfo.none());
        }
        Hit best = candidates.getFirst();
        boolean propose = best.score() >= PROPOSE_FROM;
        List<MatchInfo.Candidate> shown = candidates.stream().map(hit -> new MatchInfo.Candidate(hit.id(), hit.name())).toList();
        MatchInfo info = new MatchInfo(propose ? best.id() : null, propose ? best.name() : null, MatchInfo.STATUS_NEEDS_CONFIRMATION,
                shown, true);
        return new Matched(propose ? withCategoryOf(parsed, best) : parsed, info);
    }

    /** A row without a category takes the category of the product it is matched to. */
    private static ParsedRow withCategoryOf(ParsedRow parsed, Hit hit) {
        return parsed.categoryId() == null ? parsed.withCategory(hit.categoryId()).withoutNotesAbout("categoryId") : parsed;
    }

    // ------------------------------------------------------------------------------------------------- existing offers

    /** The live offers of the supplier, to tell a row that updates from one that creates. */
    private final class Existing {

        private final Map<String, Offer> bySku = new HashMap<>();
        private final Map<String, Offer> byTitleAndPack = new HashMap<>();

        Existing(List<Offer> live) {
            for (Offer offer : live) {
                if (offer.getSku() != null) {
                    bySku.putIfAbsent(offer.getSku().toLowerCase(Locale.ROOT), offer);
                }
                byTitleAndPack.putIfAbsent(titleKey(offer.getTitle(), offer.pack()), offer);
            }
        }

        /** The same article, else the same name and the same pack. */
        UUID find(ParsedRow parsed) {
            Offer offer = parsed.sku() == null ? null : bySku.get(parsed.sku().toLowerCase(Locale.ROOT));
            if (offer == null && parsed.title() != null && parsed.pack() != null) {
                offer = byTitleAndPack.get(titleKey(parsed.title(), parsed.pack()));
            }
            return offer == null ? null : offer.getId();
        }
    }

    private static String titleKey(String title, PackSpec pack) {
        return CellParsers.normalizeName(title) + "|" + pack.kind() + "/" + pack.innerCount() + "/" + pack.content();
    }

    private Existing existingOffers(UUID supplierId) {
        return new Existing(offers.findLive(supplierId));
    }

    private UUID existingOffer(UUID supplierId, ParsedRow parsed, Existing known) {
        return (known != null ? known : existingOffers(supplierId)).find(parsed);
    }

    // ------------------------------------------------------------------------------------------------- editing a row

    private ParsedRow applyParsed(ParsedRow parsed, ParsedChanges changes) {
        ParsedRow result = parsed;
        if (changes.title() != null) {
            result = result.withTitle(offerRules.checkedTitle(changes.title())).withoutNotesAbout("title");
        }
        if (changes.brand() != null) {
            result = result.withBrand(changes.brand().map(value -> SupplierOffers.blankToNull(value, "brand",
                    SupplierOffers.MAX_BRAND)).orElse(null)).withoutNotesAbout("brand");
        }
        if (changes.categoryId() != null) {
            UUID categoryId = changes.categoryId().orElse(null);
            if (categoryId != null) {
                offerRules.requireSelectable(categoryId);
            }
            result = result.withCategory(categoryId).withoutNotesAbout("categoryId");
        }
        if (changes.pack() != null) {
            result = result.withPack(SupplierOffers.checkedPack(changes.pack())).withoutNotesAbout("pack");
        }
        if (changes.price() != null) {
            if (changes.price().isKnown() && !changes.price().amount().isPositive()) {
                throw new FieldValidationException("parsed.price.amount", "VALIDATION.amountNotPositive");
            }
            result = result.withPrice(changes.price()).withoutNotesAbout("price");
        }
        if (changes.availability() != null) {
            result = result.withAvailability(changes.availability());
        }
        return result;
    }

    // ------------------------------------------------------------------------------------------------- checks

    private SupplierCard requireUnmanaged(UUID supplierId) {
        return suppliers.find(supplierId).filter(card -> !card.managed())
                .orElseThrow(() -> ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier"));
    }

    private PriceImport requireImport(UUID importId, UUID supplierId) {
        return imports.findByIdAndSupplierIdAndTarget(importId, supplierId, PriceImport.TARGET_SUPPLIER_PUBLIC)
                .orElseThrow(() -> ApiException.notFound("Price import not found").withMessage("NOT_FOUND.priceImport"));
    }

    private static void requireOpen(PriceImport imported) {
        if (!imported.isOpen()) {
            throw ApiException.conflict(ErrorCodes.CONFLICT, "The import is closed").withMessage("CONFLICT.importState");
        }
    }

    /** Every column is a column of the file, and the values are the ones the contract names. */
    private static void checkedMapping(ColumnMapping mapping, int columnCount, PriceImport imported) {
        if (imported.getColumns().isEmpty()) {
            throw new FieldValidationException("mapping", "VALIDATION.invalid");
        }
        Map<String, Integer> columns = new HashMap<>();
        columns.put("mapping.title", mapping.title());
        columns.put("mapping.price", mapping.price());
        columns.put("mapping.sku", mapping.sku());
        columns.put("mapping.brand", mapping.brand());
        columns.put("mapping.category", mapping.category());
        columns.put("mapping.packText", mapping.packText());
        columns.put("mapping.packKind", mapping.packKind());
        columns.put("mapping.innerCount", mapping.innerCount());
        columns.put("mapping.contentValue", mapping.contentValue());
        columns.put("mapping.contentUnit", mapping.contentUnit());
        columns.put("mapping.availability", mapping.availability());
        columns.forEach((field, column) -> {
            if (column != null && column >= columnCount) {
                throw new FieldValidationException(field, "VALIDATION.invalid");
            }
        });
        PricePer per = mapping.pricePer();
        if (per != null && (per.column() != null && per.column() >= columnCount || per.fixed() != null && !validBasis(per.fixed()))) {
            throw new FieldValidationException("mapping.pricePer", "VALIDATION.invalid");
        }
        if (mapping.attributes() != null) {
            if (mapping.attributes().size() > SupplierOffers.MAX_ATTRIBUTES) {
                throw new FieldValidationException("mapping.attributes", "VALIDATION.tooMany");
            }
            Set<String> keys = new HashSet<>();
            for (AttributeColumn attribute : mapping.attributes()) {
                if (!ATTRIBUTE_KEY.matcher(attribute.key()).matches() || attribute.column() >= columnCount
                        || !keys.add(attribute.key())) {
                    throw new FieldValidationException("mapping.attributes", "VALIDATION.invalid");
                }
            }
        }
    }

    private static boolean validBasis(String fixed) {
        if ("PACK".equals(fixed)) {
            return true;
        }
        try {
            MeasureUnit.valueOf(fixed);
            return true;
        } catch (IllegalArgumentException unknown) {
            return false;
        }
    }

    private static String cleanFileName(String fileName) {
        String name = fileName == null ? "" : fileName.strip();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = (slash >= 0 ? name.substring(slash + 1) : name).replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty()) {
            throw new FieldValidationException("file", "VALIDATION.required");
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    // ------------------------------------------------------------------------------------------------- counts

    private void recount(PriceImport imported) {
        imported.recount(stats(imported.getId(), imported.getStats().published()), clock.instant());
        imports.saveAndFlush(imported);
    }

    private ImportStats stats(UUID importId, int published) {
        Map<String, Integer> byStatus = new HashMap<>();
        for (Object[] count : rows.countByStatus(importId)) {
            byStatus.put((String) count[0], ((Number) count[1]).intValue());
        }
        int valid = byStatus.getOrDefault(RowEvaluator.STATUS_VALID, 0);
        int warnings = byStatus.getOrDefault(RowEvaluator.STATUS_WARNING, 0);
        int errors = byStatus.getOrDefault(RowEvaluator.STATUS_ERROR, 0);
        int excluded = byStatus.getOrDefault(RowEvaluator.STATUS_EXCLUDED, 0);
        return new ImportStats(valid + warnings + errors + excluded, valid, warnings, errors, excluded, published);
    }

    // ------------------------------------------------------------------------------------------------- the answer

    private PriceImportView view(PriceImport imported) {
        return view(imported, userNames.displayNames(List.of(imported.getCreatedBy())));
    }

    private PriceImportView view(PriceImport imported, Map<UUID, String> names) {
        FileView file = new FileView(imported.getId(), imported.getFileName(), imported.getContentType(),
                imported.getFileSize(), "PRICE_LIST", "READY", imported.getCreatedAt());
        FailureView failure = imported.getFailureCode() == null ? null
                : new FailureView(imported.getFailureCode(), imported.getFailureMessage());
        return new PriceImportView(imported.getId(), imported.getTarget(), imported.getStatus(), file, imported.getSheets(),
                imported.getSheet(), imported.getHeaderRow(), imported.getColumns(), imported.getMapping(), imported.getStats(),
                failure, new UserView(imported.getCreatedBy(), names.getOrDefault(imported.getCreatedBy(), "")),
                imported.getCreatedAt(), imported.getPublishedAt(), imported.getVersion());
    }

    private ImportRowView rowView(PriceImportRow row, Locale language) {
        ParsedRow parsed = row.getParsed();
        ParsedView parsedView = new ParsedView(parsed.title(), parsed.brand(), parsed.categoryId(), parsed.pack(),
                parsed.price(), parsed.availability());
        List<IssueView> issues = row.getIssues().stream()
                .map(issue -> new IssueView(issue.code().name(), issue.field(), issueText(issue, language))).toList();
        MatchInfo match = row.getMatch();
        MatchView matchView = new MatchView(match.productId(), match.productName(), match.status(),
                match.candidates().stream().map(candidate -> new CandidateView(candidate.productId(), candidate.name())).toList());
        return new ImportRowView(row.getId(), row.getRowNumber(), row.getRaw(), parsedView, row.getStatus(), issues, matchView,
                row.getAction(), row.getExistingOfferId(), row.isAcknowledged(), row.getVersion());
    }

    /**
     * The text of an issue, in the language of the request. The keys are chosen here, so {@code MessageBundleTests} does not
     * see them; {@code PriceImportEngineTests} checks that every one is in both bundles.
     */
    private String issueText(RowIssue issue, Locale language) {
        Object[] args = new Object[] {issue.argument() == null ? "" : issue.argument()};
        String key = switch (issue.code()) {
            case PRICE_MISSING -> "IMPORT.priceMissing";
            case PRICE_NOT_NUMBER -> "IMPORT.priceNotNumber";
            case PRICE_BASIS_AMBIGUOUS -> issue.argument() == null ? "IMPORT.priceBasisAmbiguous" : "IMPORT.priceBasisMismatch";
            case PACK_UNPARSED -> "IMPORT.packUnparsed";
            case UNIT_UNKNOWN -> "IMPORT.unitUnknown";
            case CATEGORY_UNKNOWN -> issue.argument() == null ? "IMPORT.categoryUnknown" : "IMPORT.categoryNotFound";
            case DUPLICATE_ROW -> "IMPORT.duplicateRow";
            case MATCH_UNCERTAIN -> "IMPORT.matchUncertain";
            case VALUE_SUSPICIOUS -> "price".equals(issue.field()) ? "IMPORT.suspiciousPrice"
                    : "title".equals(issue.field()) ? "IMPORT.suspiciousTitle" : "IMPORT.suspiciousValue";
        };
        return messages.text(key, args, language).text();
    }
}
