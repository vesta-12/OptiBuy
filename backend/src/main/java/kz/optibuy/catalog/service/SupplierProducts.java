package kz.optibuy.catalog.service;

import static kz.optibuy.identity.Permission.CATALOG_MANAGE;
import static kz.optibuy.identity.Permission.SUPPLIER_DATA_READ;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.ProductNames;
import kz.optibuy.catalog.persistence.Product.ReviewStatus;
import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.catalog.persistence.SupplierProductStore;
import kz.optibuy.catalog.persistence.SupplierProductStore.NewProduct;
import kz.optibuy.catalog.persistence.SupplierProductStore.Pick;
import kz.optibuy.catalog.service.CatalogProducts.Offers;
import kz.optibuy.catalog.service.CatalogProducts.ProductDetail;
import kz.optibuy.catalog.service.SupplierOffers.AttributeInput;
import kz.optibuy.files.ProductImages;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.reference.CategoryRef.AttributeDef;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.supplier.OwnSupplier;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * The products in the supplier's cabinet (D-32, F-SUP-04): the search that comes before adding an offer, and the making of
 * a new product when the search finds nothing. A new product is {@code UNREVIEWED}: nobody but its supplier sees it, and no café
 * sees it or the offers on it until an operator verifies or merges it.
 */
@Service
public class SupplierProducts {

    static final int MIN_QUERY = 2;
    static final int MAX_QUERY = 200;
    static final int MAX_PICKS = 20;
    static final int DEFAULT_PICKS = 10;
    static final int MAX_NAME = 300;
    static final int MAX_BRAND = 200;
    static final int MAX_DESCRIPTION = 4000;
    static final String PRODUCT_ALREADY_EXISTS = "PRODUCT_ALREADY_EXISTS";

    /** The product of the search: the name is in the language of the request. */
    public record ProductPick(UUID id, String name, String displayName, String brand, UUID categoryId, MeasureUnit baseUnit, String imageUrl,
            ReviewStatus reviewStatus) {
    }

    /**
     * {@code SupplierProductInput}; {@code attributes} and the descriptions may be {@code null}. D-34: {@code brand} is
     * required unless {@code unbranded} is {@code true}, and the two are never sent together.
     */
    public record ProductInput(UUID categoryId, LocalizedText name, String brand, Boolean unbranded, List<AttributeInput> attributes,
            MeasureUnit baseUnit, LocalizedText description, UUID imageFileId) {
    }

    private final SupplierDirectory suppliers;
    private final CategoryDirectory categories;
    private final SupplierProductStore store;
    private final ProductImages images;
    private final AttributeLabels attributeLabels;
    private final Clock clock;

    SupplierProducts(SupplierDirectory suppliers, CategoryDirectory categories, SupplierProductStore store,
            ProductImages images, AttributeLabels attributeLabels, ObjectProvider<Clock> clock) {
        this.suppliers = suppliers;
        this.categories = categories;
        this.store = store;
        this.images = images;
        this.attributeLabels = attributeLabels;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * @param size how many to return, at most {@value #MAX_PICKS}; {@code null} for the default
     * @throws ApiException 404 for an organization that is not the user's or not a supplier; 403
     * @throws FieldValidationException 400 {@code q} shorter than two characters
     */
    @Transactional
    public List<ProductPick> search(UUID organizationId, UUID userId, String q, UUID categoryId, Integer size, Locale language) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, SUPPLIER_DATA_READ);
        String text = q == null ? "" : q.strip().toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ");
        if (text.length() < MIN_QUERY) {
            throw new FieldValidationException("q", "VALIDATION.tooShort");
        }
        if (text.length() > MAX_QUERY) {
            throw new FieldValidationException("q", "VALIDATION.tooLong");
        }
        int limit = size == null ? DEFAULT_PICKS : Math.min(Math.max(size, 1), MAX_PICKS);
        return store.search(own.id(), text, categoryId, limit).stream().map(pick -> toPick(pick, language)).toList();
    }

    /**
     * @return the new product as the card of the catalog shows it ({@code reviewStatus UNREVIEWED}, no offers)
     * @throws ApiException 403 without {@code CATALOG_MANAGE}; 404 for a category that does not exist; 409
     *         {@code ARCHIVED_REFERENCE} for an archived one
     * @throws FieldValidationException 400 for a text that is missing or too long, a characteristic the category does
     *         not know, and a picture that is not this organization's ready {@code PRODUCT_IMAGE}
     */
    @Transactional
    public ProductDetail create(UUID organizationId, UUID userId, ProductInput input, Locale language) {
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, CATALOG_MANAGE);
        if (input.categoryId() == null) {
            throw new FieldValidationException("categoryId", "VALIDATION.required");
        }
        CategoryRef category = categories.find(input.categoryId())
                .orElseThrow(() -> ApiException.notFound("Category not found").withMessage("NOT_FOUND.category"));
        if (!categories.selectableIds(Set.of(category.id())).contains(category.id())) {
            throw AdminProducts.archivedReference("CATEGORY");
        }
        if (input.name() == null) {
            throw new FieldValidationException("name", "VALIDATION.required");
        }
        String nameRu = checkedText("name.ru", input.name().ru(), MAX_NAME, true);
        String nameKk = checkedText("name.kk", input.name().kk(), MAX_NAME, false);
        String brand = checkedBrand(input.brand(), Boolean.TRUE.equals(input.unbranded()));
        if (input.baseUnit() == null) {
            throw new FieldValidationException("baseUnit", "VALIDATION.required");
        }
        String descriptionRu = input.description() == null ? null : checkedText("description.ru", input.description().ru(), MAX_DESCRIPTION, false);
        String descriptionKk = input.description() == null ? null : checkedText("description.kk", input.description().kk(), MAX_DESCRIPTION, false);
        List<StoredAttribute> attributes = checkedAttributes(input.attributes(), category);
        if (input.imageFileId() == null) {
            throw new FieldValidationException("imageFileId", "VALIDATION.required");
        }
        String imageUrl = images.requireOwnReadyImage(organizationId, input.imageFileId(), "imageFileId");

        // D-34: the same name and the same brand in the category is the same product; the supplier adds an offer to it
        store.findDuplicate(own.id(), category.id(), ProductNames.key(nameRu), ProductNames.key(brand)).ifPresent(existing -> {
            throw ApiException.conflict(PRODUCT_ALREADY_EXISTS, "The product already exists").withProperty("productId", existing);
        });

        Instant now = clock.instant();
        UUID id = UUID.randomUUID();
        store.insert(new NewProduct(id, category.id(), nameRu, nameKk, brand, input.baseUnit(), descriptionRu, descriptionKk,
                imageUrl, attributes, own.id(), userId, now));

        LocalizedText name = new LocalizedText(nameRu, nameKk);
        LocalizedText description = descriptionRu == null ? null : new LocalizedText(descriptionRu, descriptionKk);
        return new ProductDetail(id, name.in(language), ProductNames.display(name.in(language), brand), category.id(), category.name(language), brand,
                attributeLabels.of(attributes, category, language), input.baseUnit(), imageUrl, ReviewStatus.UNREVIEWED, false,
                new Offers(0, null, null, false), description == null ? null : description.in(language),
                CatalogProducts.definitions(category, language));
    }

    private static ProductPick toPick(Pick pick, Locale language) {
        String name = pick.nameKk() != null && !pick.nameKk().isBlank() ? new LocalizedText(pick.nameRu(), pick.nameKk()).in(language)
                : pick.nameRu();
        return new ProductPick(pick.id(), name, ProductNames.display(name, pick.brand()), pick.brand(), pick.categoryId(), pick.baseUnit(), pick.imageUrl(),
                ReviewStatus.valueOf(pick.reviewStatus()));
    }

    /**
     * D-34: the brand is part of the product. It is cleaned (spaces collapsed, quotes around it removed); it is required unless
     * the product is marked unbranded, and "unbranded" with a brand is a contradiction.
     */
    private static String checkedBrand(String value, boolean unbranded) {
        String brand = ProductNames.cleanBrand(value);
        if (unbranded) {
            if (brand != null) {
                throw new FieldValidationException("brand", "VALIDATION.brandWithUnbranded");
            }
            return null;
        }
        if (brand == null) {
            throw new FieldValidationException("brand", "VALIDATION.required");
        }
        if (brand.length() > MAX_BRAND) {
            throw new FieldValidationException("brand", "VALIDATION.tooLong");
        }
        return brand;
    }

    /** A text that is stripped, not blank when required, and at most {@code max} long; a blank optional text is nothing. */
    private static String checkedText(String field, String value, int max, boolean required) {
        String stripped = value == null ? "" : value.strip();
        if (stripped.isEmpty()) {
            if (required) {
                throw new FieldValidationException(field, "VALIDATION.required");
            }
            return null;
        }
        if (stripped.length() > max) {
            throw new FieldValidationException(field, "VALIDATION.tooLong");
        }
        return stripped;
    }

    /** Characteristics in the right form and known to the category: a number is a number, an option is one of its options. */
    private static List<StoredAttribute> checkedAttributes(List<AttributeInput> attributes, CategoryRef category) {
        List<StoredAttribute> checked = SupplierOffers.checkedAttributes(attributes);
        for (int i = 0; i < checked.size(); i++) {
            StoredAttribute attribute = checked.get(i);
            AttributeDef def = category.attributeDef(attribute.key());
            if (def == null) {
                throw new FieldValidationException("attributes[" + i + "].key", "VALIDATION.invalid");
            }
            boolean valid = switch (def.type()) {
                case NUMBER -> isNumber(attribute.value());
                case ENUM -> def.option(attribute.value()) != null;
                case BOOLEAN -> "true".equalsIgnoreCase(attribute.value()) || "false".equalsIgnoreCase(attribute.value());
                case TEXT -> true;
            };
            if (!valid) {
                throw new FieldValidationException("attributes[" + i + "].value", "VALIDATION.invalid");
            }
        }
        return checked;
    }

    private static boolean isNumber(String value) {
        try {
            new BigDecimal(value);
            return true;
        } catch (NumberFormatException notANumber) {
            return false;
        }
    }
}
