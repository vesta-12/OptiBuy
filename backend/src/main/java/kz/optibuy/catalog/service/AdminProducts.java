package kz.optibuy.catalog.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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
import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.catalog.persistence.ProductModeration.Edit;
import kz.optibuy.catalog.persistence.ProductModeration.NewProduct;
import kz.optibuy.catalog.service.SupplierOffers.AttributeInput;
import kz.optibuy.files.ProductImages;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.staff.StaffJournal;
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
 * D-42 ({@code docs/api/12-platform-admin.md}): the operator also reads, makes, edits, archives and restores products and puts
 * a picture on them. Every change writes the journal of service actions ({@link StaffJournal}) in the same transaction; who
 * verified a product and when is also on the product itself ({@code reviewedBy}, {@code reviewedAt}, {@code updatedBy}).
 */
@Service
public class AdminProducts {

    /** The code of a choice that points at an archived entity ({@code docs/api/08-admin.md}); {@code entity} says which. */
    static final String ARCHIVED_REFERENCE = "ARCHIVED_REFERENCE";
    static final String BRAND_MISMATCH = "BRAND_MISMATCH";
    static final String UNIT_MISMATCH = "UNIT_MISMATCH";
    static final String PRODUCT_IN_USE = "PRODUCT_IN_USE";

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

    /** What a new product is made of; {@code brand} {@code null} is "without a brand" (D-34). */
    public record ProductInput(LocalizedText name, UUID categoryId, String brand, boolean brandGiven, MeasureUnit baseUnit,
            List<AttributeInput> attributes, Synonyms synonyms, LocalizedText description, boolean demo) {
    }

    /**
     * What a PATCH changes: {@code null} is "not sent"; for the brand and the description an empty {@code Optional} is "sent as
     * null" (no brand, no description).
     */
    public record ProductChanges(LocalizedText name, UUID categoryId, Optional<String> brand, MeasureUnit baseUnit,
            List<AttributeInput> attributes, Synonyms synonyms, Optional<LocalizedText> description) {
    }

    private final StaffAccess staff;
    private final StaffJournal journal;
    private final ProductModeration products;
    private final CategoryDirectory categories;
    private final ProductImages images;
    private final UserNames userNames;
    private final JsonMapper json;
    private final Clock clock;

    AdminProducts(StaffAccess staff, StaffJournal journal, ProductModeration products, CategoryDirectory categories,
            ProductImages images, UserNames userNames, JsonMapper json, ObjectProvider<Clock> clock) {
        this.staff = staff;
        this.journal = journal;
        this.products = products;
        this.categories = categories;
        this.images = images;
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
        journal.record(userId, "PRODUCT_VERIFIED", "PRODUCT", productId, row.nameRu(), Map.of("from", row.reviewStatus()));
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
    public ProductMergeResult merge(UUID userId, UUID sourceId, UUID intoProductId, Long version, boolean allowBrandMismatch) {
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
        // D-34: another brand is another product; the operator verifies it instead, or says so (D-42, allowBrandMismatch)
        boolean brandsDiffer = !ProductNames.key(source.brand()).equals(ProductNames.key(target.brand()));
        if (brandsDiffer && !allowBrandMismatch) {
            throw ApiException.conflict(BRAND_MISMATCH, "The products have different brands");
        }
        // an offer in pieces cannot be moved to a product in litres, whatever the operator says
        if (source.baseUnit() != target.baseUnit()) {
            throw ApiException.conflict(UNIT_MISMATCH, "The products have different base units");
        }

        Instant now = clock.instant();
        int moved = products.moveOffers(sourceId, intoProductId, target.brand(), now);
        products.archiveMerged(sourceId, intoProductId, userId, now);
        // a real product is not a test one because it was merged with one
        boolean targetStopsBeingDemo = target.demo() && !source.demo();
        if (targetStopsBeingDemo) {
            products.clearDemo(intoProductId);
        }
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("intoProductId", intoProductId);
        details.put("movedOffers", moved);
        details.put("origin", source.createdBySupplierId() == null ? "OPERATOR" : "SUPPLIER");
        details.put("brandMismatchAllowed", brandsDiffer);
        details.put("targetStoppedBeingDemo", targetStopsBeingDemo);
        journal.record(userId, "PRODUCT_MERGED", "PRODUCT", sourceId, source.nameRu(), details);
        return new ProductMergeResult(view(sourceId), view(intoProductId), moved);
    }


    /** @throws ApiException 404 for a user who is not an operator and for a product that does not exist */
    @Transactional(readOnly = true)
    public AdminProduct get(UUID userId, UUID productId) {
        staff.requireOperator(userId);
        return view(productId);
    }

    /**
     * A product of the operator: {@code VERIFIED} at once, with no supplier behind it.
     *
     * @throws ApiException 404 category; 409 {@code ARCHIVED_REFERENCE} (category), {@code PRODUCT_ALREADY_EXISTS}
     * @throws FieldValidationException 400
     */
    @Transactional
    public AdminProduct create(UUID userId, ProductInput input) {
        staff.requireOperator(userId);
        if (input.categoryId() == null) {
            throw new FieldValidationException("categoryId", "VALIDATION.required");
        }
        CategoryRef category = category(input.categoryId());
        if (input.name() == null) {
            throw new FieldValidationException("name", "VALIDATION.required");
        }
        String nameRu = SupplierProducts.checkedText("name.ru", input.name().ru(), SupplierProducts.MAX_NAME, true);
        String nameKk = SupplierProducts.checkedText("name.kk", input.name().kk(), SupplierProducts.MAX_NAME, false);
        if (!input.brandGiven()) {
            throw new FieldValidationException("brand", "VALIDATION.required");
        }
        String brand = SupplierProducts.checkedBrand(input.brand(), input.brand() == null || input.brand().isBlank());
        if (input.baseUnit() == null) {
            throw new FieldValidationException("baseUnit", "VALIDATION.required");
        }
        String descriptionRu = input.description() == null ? null
                : SupplierProducts.checkedText("description.ru", input.description().ru(), SupplierProducts.MAX_DESCRIPTION, false);
        String descriptionKk = input.description() == null ? null
                : SupplierProducts.checkedText("description.kk", input.description().kk(), SupplierProducts.MAX_DESCRIPTION, false);
        List<StoredAttribute> attributes = SupplierProducts.checkedAttributes(input.attributes(), category);
        String synonyms = storedSynonyms(input.synonyms());
        products.findDuplicate(category.id(), ProductNames.key(nameRu), ProductNames.key(brand), null).ifPresent(existing -> {
            throw ApiException.conflict(SupplierProducts.PRODUCT_ALREADY_EXISTS, "The product already exists")
                    .withProperty("productId", existing);
        });
        UUID id = UUID.randomUUID();
        products.insert(new NewProduct(id, category.id(), nameRu, nameKk, brand, input.baseUnit(), synonyms, descriptionRu,
                descriptionKk, json.writeValueAsString(attributes), input.demo(), userId, clock.instant()));
        journal.record(userId, "PRODUCT_CREATED", "PRODUCT", id, nameRu,
                Map.of("categoryId", category.id(), "baseUnit", input.baseUnit().name(), "branded", brand != null));
        return view(id);
    }

    /**
     * Changes what is sent. The brand of the offers bound to the product follows (D-34); the base unit of a product with
     * offers does not change.
     *
     * @throws ApiException 404; 409 {@code ARCHIVED_REFERENCE}, {@code CONCURRENT_MODIFICATION}, {@code PRODUCT_IN_USE},
     *         {@code PRODUCT_ALREADY_EXISTS}
     * @throws FieldValidationException 400
     */
    @Transactional
    public AdminProduct update(UUID userId, UUID productId, ProductChanges changes, Long version) {
        staff.requireOperator(userId);
        if (version == null) {
            throw new FieldValidationException("version", "VALIDATION.required");
        }
        Row row = products.lock(List.of(productId)).stream().findFirst().orElseThrow(AdminProducts::notFound);
        if (row.archived()) {
            throw archivedReference("PRODUCT");
        }
        VersionCheck.require(version, row.version());

        List<String> fields = new ArrayList<>();
        UUID categoryId = row.categoryId();
        if (changes.categoryId() != null && !changes.categoryId().equals(row.categoryId())) {
            categoryId = changes.categoryId();
            fields.add("categoryId");
        }
        CategoryRef category = category(categoryId);
        String nameRu = row.nameRu();
        String nameKk = row.nameKk();
        if (changes.name() != null) {
            nameRu = SupplierProducts.checkedText("name.ru", changes.name().ru(), SupplierProducts.MAX_NAME, true);
            nameKk = SupplierProducts.checkedText("name.kk", changes.name().kk(), SupplierProducts.MAX_NAME, false);
            if (!nameRu.equals(row.nameRu()) || !java.util.Objects.equals(nameKk, row.nameKk())) {
                fields.add("name");
            }
        }
        String brand = row.brand();
        if (changes.brand() != null) {
            String given = changes.brand().orElse(null);
            brand = SupplierProducts.checkedBrand(given, given == null || given.isBlank());
            if (!java.util.Objects.equals(brand, row.brand())) {
                fields.add("brand");
            }
        }
        MeasureUnit unit = row.baseUnit();
        if (changes.baseUnit() != null && changes.baseUnit() != row.baseUnit()) {
            if (products.hasOffers(productId)) {
                throw ApiException.conflict(PRODUCT_IN_USE, "The product has offers: its base unit cannot change");
            }
            unit = changes.baseUnit();
            fields.add("baseUnit");
        }
        List<StoredAttribute> attributes;
        if (changes.attributes() != null) {
            attributes = SupplierProducts.checkedAttributes(changes.attributes(), category);
        } else {
            // the stored ones must still fit the category when it changed
            attributes = SupplierProducts.checkedAttributes(attributes(row.attributesJson()).stream()
                    .map(attribute -> new AttributeInput(attribute.key(), attribute.value())).toList(), category);
        }
        String attributesJson = json.writeValueAsString(attributes);
        if (changes.attributes() != null && !attributes(row.attributesJson()).equals(
                attributes.stream().map(attribute -> new Attribute(attribute.key(), attribute.value())).toList())) {
            fields.add("attributes");
        }
        String synonyms = row.synonyms();
        if (changes.synonyms() != null) {
            synonyms = storedSynonyms(changes.synonyms());
            if (!java.util.Objects.equals(synonyms, row.synonyms())) {
                fields.add("synonyms");
            }
        }
        String descriptionRu = row.descriptionRu();
        String descriptionKk = row.descriptionKk();
        if (changes.description() != null) {
            LocalizedText text = changes.description().orElse(null);
            descriptionRu = text == null ? null
                    : SupplierProducts.checkedText("description.ru", text.ru(), SupplierProducts.MAX_DESCRIPTION, false);
            descriptionKk = descriptionRu == null ? null
                    : SupplierProducts.checkedText("description.kk", text.kk(), SupplierProducts.MAX_DESCRIPTION, false);
            if (!java.util.Objects.equals(descriptionRu, row.descriptionRu()) || !java.util.Objects.equals(descriptionKk, row.descriptionKk())) {
                fields.add("description");
            }
        }
        boolean identityChanged = fields.contains("categoryId") || fields.contains("name") || fields.contains("brand");
        if (identityChanged) {
            String key = ProductNames.key(brand);
            String name = ProductNames.key(nameRu);
            UUID cat = category.id();
            products.findDuplicate(cat, name, key, productId).ifPresent(existing -> {
                throw ApiException.conflict(SupplierProducts.PRODUCT_ALREADY_EXISTS, "The product already exists")
                        .withProperty("productId", existing);
            });
        }
        Instant now = clock.instant();
        products.update(productId, new Edit(category.id(), nameRu, nameKk, brand, unit, synonyms, descriptionRu, descriptionKk,
                attributesJson), userId, now);
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("fields", fields);
        if (fields.contains("brand")) {
            details.put("offersFollowedBrand", products.followBrand(productId, brand, now));
        }
        journal.record(userId, "PRODUCT_UPDATED", "PRODUCT", productId, nameRu, details);
        return view(productId);
    }

    /**
     * The picture of the product: stored like a supplier's, readable by any signed-in user (a café too).
     *
     * @throws ApiException 404; 409 {@code ARCHIVED_REFERENCE}; 413; 415
     */
    @Transactional
    public AdminProduct setImage(UUID userId, UUID productId, String fileName, byte[] bytes) {
        staff.requireOperator(userId);
        Row row = products.lock(List.of(productId)).stream().findFirst().orElseThrow(AdminProducts::notFound);
        if (row.archived()) {
            throw archivedReference("PRODUCT");
        }
        String url = images.storeStaffImage(userId, fileName, bytes);
        products.setImage(productId, url, userId, clock.instant());
        journal.record(userId, "PRODUCT_UPDATED", "PRODUCT", productId, row.nameRu(), Map.of("fields", List.of("image")));
        return view(productId);
    }

    /** An archived product answers as it is. */
    @Transactional
    public AdminProduct archive(UUID userId, UUID productId) {
        staff.requireOperator(userId);
        Row row = products.lock(List.of(productId)).stream().findFirst().orElseThrow(AdminProducts::notFound);
        if (!row.archived()) {
            products.setArchived(productId, true, userId, clock.instant());
            journal.record(userId, "PRODUCT_ARCHIVED", "PRODUCT", productId, row.nameRu(), Map.of("offers", row.offersCount()));
        }
        return view(productId);
    }

    /**
     * A product that is not archived answers as it is.
     *
     * @throws ApiException 409 {@code ARCHIVED_REFERENCE} for a product that was merged into another one
     */
    @Transactional
    public AdminProduct restore(UUID userId, UUID productId) {
        staff.requireOperator(userId);
        Row row = products.lock(List.of(productId)).stream().findFirst().orElseThrow(AdminProducts::notFound);
        if (row.archived()) {
            if (row.mergedIntoProductId() != null) {
                throw archivedReference("PRODUCT");
            }
            products.setArchived(productId, false, userId, clock.instant());
            journal.record(userId, "PRODUCT_RESTORED", "PRODUCT", productId, row.nameRu(), Map.of());
        }
        return view(productId);
    }

    private CategoryRef category(UUID categoryId) {
        CategoryRef category = categories.find(categoryId)
                .orElseThrow(() -> ApiException.notFound("Category not found").withMessage("NOT_FOUND.category"));
        if (!categories.selectableIds(Set.of(category.id())).contains(category.id())) {
            throw archivedReference("CATEGORY");
        }
        return category;
    }

    /** TEMPORARY: the products have one free text of synonyms, so both languages go into it, between semicolons. */
    private static String storedSynonyms(Synonyms synonyms) {
        if (synonyms == null) {
            return null;
        }
        List<String> words = new ArrayList<>();
        for (List<String> list : java.util.Arrays.asList(synonyms.ru(), synonyms.kk())) {
            if (list != null) {
                for (String word : list) {
                    String clean = word == null ? "" : word.strip().replace(';', ',').replaceAll("\\s+", " ");
                    if (!clean.isEmpty() && !words.contains(clean)) {
                        words.add(clean);
                    }
                }
            }
        }
        String text = String.join("; ", words);
        if (text.length() > 1000) {
            throw new FieldValidationException("synonyms", "VALIDATION.tooLong");
        }
        return text.isEmpty() ? null : text;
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
