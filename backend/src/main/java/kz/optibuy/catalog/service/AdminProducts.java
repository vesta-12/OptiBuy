package kz.optibuy.catalog.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.annotation.JsonInclude;

import kz.optibuy.catalog.ProductNames;
import kz.optibuy.catalog.persistence.ProductModeration;
import kz.optibuy.catalog.persistence.ProductModeration.Filter;
import kz.optibuy.catalog.persistence.ProductModeration.Found;
import kz.optibuy.catalog.persistence.ProductModeration.Row;
import kz.optibuy.identity.UserNames;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.staff.StaffAccess;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The moderation of products that suppliers made (D-32, F-OPS-01, F-OPS-04; {@code docs/api/08-admin.md}, "Товары"): the
 * queue, "this is a product of its own" ({@code verify}) and "this is that product" ({@code merge}). Every method starts with
 * {@link StaffAccess#requireOperator}: anybody else gets the {@code 404} of a path that is not there.
 * <p>
 * There is no journal of service actions yet ({@code D-26}, {@code D-27}), so none is written; who verified a product and when is
 * on the product itself ({@code reviewedBy}, {@code reviewedAt}, {@code updatedBy}).
 */
@Service
public class AdminProducts {

    /** The code of a choice that points at an archived entity ({@code docs/api/08-admin.md}); {@code entity} says which. */
    static final String ARCHIVED_REFERENCE = "ARCHIVED_REFERENCE";
    static final String BRAND_MISMATCH = "BRAND_MISMATCH";

    static final int MAX_QUERY = 200;

    private static final Set<String> REVIEW_STATUSES = Set.of("VERIFIED", "UNREVIEWED");
    private static final Set<String> ORIGINS = Set.of("OPERATOR", "SUPPLIER");
    private static final Map<String, String> SORTABLE = Map.of("name", "name", "createdAt", "createdAt",
            "updatedAt", "updatedAt", "offersCount", "offersCount");

    public record UserRef(UUID id, String displayName) {
    }

    /** Who made the product: an operator, or the organization of a supplier. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Origin(String kind, UUID supplierOrganizationId) {
    }

    public record Synonyms(List<String> ru, List<String> kk) {
    }

    public record Attribute(String key, String value) {
    }

    /** {@code AdminProduct} of {@code docs/api/08-admin.md}. */
    public record AdminProduct(UUID id, LocalizedText name, UUID categoryId, String brand, List<Attribute> attributes,
            MeasureUnit baseUnit, Synonyms synonyms, LocalizedText description, String imageUrl, boolean isDemo,
            String reviewStatus, Origin origin, Instant reviewedAt, UserRef reviewedBy, UUID mergedIntoProductId,
            long offersCount, long version, boolean archived, Instant createdAt, Instant updatedAt, UserRef createdBy,
            UserRef updatedBy) {
    }

    public record ProductMergeResult(AdminProduct source, AdminProduct target, int movedOffers) {
    }

    /** What the list asks for; {@code archived} is {@code false} unless the client says otherwise. */
    public record ProductQuery(String text, UUID categoryId, String reviewStatus, String originKind, boolean archived) {
    }

    private final StaffAccess staff;
    private final ProductModeration products;
    private final UserNames userNames;
    private final JsonMapper json;
    private final Clock clock;

    AdminProducts(StaffAccess staff, ProductModeration products, UserNames userNames, JsonMapper json,
            ObjectProvider<Clock> clock) {
        this.staff = staff;
        this.products = products;
        this.userNames = userNames;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /** An archived entity cannot be chosen anew ({@code 409 ARCHIVED_REFERENCE}, with the entity named). */
    static ApiException archivedReference(String entity) {
        return ApiException.conflict(ARCHIVED_REFERENCE, "The " + entity + " is archived").withProperty("entity", entity);
    }

    /** @throws ApiException 404 for a user who is not an operator; 400 {@code INVALID_SORT} */
    @Transactional(readOnly = true)
    public Page<AdminProduct> list(UUID userId, ProductQuery query, Pageable pageable) {
        staff.requireOperator(userId);
        if (query.reviewStatus() != null && !REVIEW_STATUSES.contains(query.reviewStatus())) {
            throw new FieldValidationException("reviewStatus", "VALIDATION.invalid");
        }
        if (query.originKind() != null && !ORIGINS.contains(query.originKind())) {
            throw new FieldValidationException("originKind", "VALIDATION.invalid");
        }
        String text = normalized(query.text());
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by("name"));
        Found found = products.find(new Filter(text, query.categoryId(), query.reviewStatus(), query.originKind(),
                query.archived()), page.getSort(), page.getPageSize(), page.getOffset());
        List<AdminProduct> items = views(found.rows());
        return new PageImpl<>(items, page, found.total());
    }

    /**
     * "A product of its own": {@code VERIFIED}, with who and when. A product that is verified already answers as it is and
     * changes nothing.
     *
     * @throws ApiException 404 for a product that does not exist; 409 {@code ARCHIVED_REFERENCE} for an archived one
     */
    @Transactional
    public AdminProduct verify(UUID userId, UUID productId) {
        staff.requireOperator(userId);
        Row row = products.lock(List.of(productId)).stream().findFirst().orElseThrow(AdminProducts::notFound);
        if (row.archived()) {
            throw archivedReference("PRODUCT");
        }
        if ("VERIFIED".equals(row.reviewStatus())) {
            return views(List.of(row)).getFirst();
        }
        products.verify(productId, userId, clock.instant());
        return view(productId);
    }

    /**
     * "This is that product": the offers of the source move to the target and the source is archived, pointing at it. Not
     * idempotent: a second call is {@code ARCHIVED_REFERENCE}. The checks are in the order of the contract, and nothing is
     * written when one of them fails.
     *
     * @param version the version of the source the operator saw
     * @throws ApiException 404 (source, then target); 409 {@code ARCHIVED_REFERENCE} (source, then target); 409
     *         {@code CONCURRENT_MODIFICATION}
     * @throws FieldValidationException 400 for the same product on both sides and for a missing field
     */
    @Transactional
    public ProductMergeResult merge(UUID userId, UUID sourceId, UUID intoProductId, Long version) {
        staff.requireOperator(userId);
        if (intoProductId == null) {
            throw new FieldValidationException("intoProductId", "VALIDATION.required");
        }
        if (version == null) {
            throw new FieldValidationException("version", "VALIDATION.required");
        }
        // both rows, locked in the order of their ids
        Map<UUID, Row> locked = new java.util.HashMap<>();
        products.lock(sourceId.equals(intoProductId) ? List.of(sourceId) : List.of(sourceId, intoProductId))
                .forEach(row -> locked.put(row.id(), row));
        Row source = locked.get(sourceId);
        if (source == null) {
            throw notFound();
        }
        if (source.archived()) {
            throw archivedReference("PRODUCT");
        }
        if (sourceId.equals(intoProductId)) {
            throw new FieldValidationException("intoProductId", "VALIDATION.mergeIntoSelf");
        }
        Row target = locked.get(intoProductId);
        if (target == null) {
            throw notFound();
        }
        if (target.archived()) {
            throw archivedReference("PRODUCT");
        }
        VersionCheck.require(version, source.version());
        // D-34: another brand is another product; the operator verifies it instead
        if (!ProductNames.key(source.brand()).equals(ProductNames.key(target.brand()))) {
            throw ApiException.conflict(BRAND_MISMATCH, "The products have different brands");
        }

        Instant now = clock.instant();
        int moved = products.moveOffers(sourceId, intoProductId, target.brand(), now);
        products.archiveMerged(sourceId, intoProductId, userId, now);
        return new ProductMergeResult(view(sourceId), view(intoProductId), moved);
    }

    private AdminProduct view(UUID productId) {
        return views(List.of(products.find(productId).orElseThrow(AdminProducts::notFound))).getFirst();
    }

    private List<AdminProduct> views(List<Row> rows) {
        Set<UUID> users = new HashSet<>();
        for (Row row : rows) {
            for (UUID user : new UUID[] {row.reviewedBy(), row.createdBy(), row.updatedBy()}) {
                if (user != null) {
                    users.add(user);
                }
            }
        }
        Map<UUID, String> names = userNames.displayNames(users);
        List<AdminProduct> views = new ArrayList<>();
        for (Row row : rows) {
            views.add(view(row, names));
        }
        return views;
    }

    private AdminProduct view(Row row, Map<UUID, String> names) {
        LocalizedText description = row.descriptionRu() == null || row.descriptionRu().isBlank() ? null
                : new LocalizedText(row.descriptionRu(), blankToNull(row.descriptionKk()));
        Origin origin = row.createdBySupplierId() == null ? new Origin("OPERATOR", null)
                : new Origin("SUPPLIER", row.supplierOrganizationId());
        return new AdminProduct(row.id(), new LocalizedText(row.nameRu(), blankToNull(row.nameKk())), row.categoryId(),
                row.brand(), attributes(row.attributesJson()), row.baseUnit(), new Synonyms(synonyms(row.synonyms()), List.of()),
                description, row.imageUrl(), row.demo(), row.reviewStatus(), origin, row.reviewedAt(),
                user(row.reviewedBy(), names), row.mergedIntoProductId(), row.offersCount(), row.version(), row.archived(),
                row.createdAt(), row.updatedAt(), user(row.createdBy(), names), user(row.updatedBy(), names));
    }

    private static UserRef user(UUID id, Map<UUID, String> names) {
        return id == null ? null : new UserRef(id, names.getOrDefault(id, ""));
    }

    private List<Attribute> attributes(String text) {
        List<Attribute> attributes = new ArrayList<>();
        JsonNode array = json.readTree(text);
        for (JsonNode item : array) {
            JsonNode key = item.get("key");
            JsonNode value = item.get("value");
            if (key != null && value != null && !key.isNull() && !value.isNull()) {
                attributes.add(new Attribute(key.asString(), value.asString()));
            }
        }
        return attributes;
    }

    /** TEMPORARY: the products have one free text of synonyms; it is read as Russian ones, one per line or between semicolons. */
    private static List<String> synonyms(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(text.split("[;\\n]")).map(String::strip).filter(word -> !word.isEmpty()).toList();
    }

    private static String normalized(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String value = text.strip().toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ");
        if (value.length() > MAX_QUERY) {
            throw new FieldValidationException("q", "VALIDATION.tooLong");
        }
        return value;
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }

    private static ApiException notFound() {
        return ApiException.notFound("Product not found").withMessage("NOT_FOUND.product");
    }
}
