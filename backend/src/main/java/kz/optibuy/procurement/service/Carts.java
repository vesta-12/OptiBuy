package kz.optibuy.procurement.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;
import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.catalog.CatalogProductLookup;
import kz.optibuy.catalog.ProductRef;
import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.identity.UserDirectory;
import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.Cart.Status;
import kz.optibuy.procurement.persistence.Cart.SupplierMode;
import kz.optibuy.procurement.persistence.CartItem;
import kz.optibuy.procurement.persistence.CartItem.Kind;
import kz.optibuy.procurement.persistence.CartItem.RequiredAttribute;
import kz.optibuy.procurement.persistence.CartRepository;
import kz.optibuy.procurement.persistence.CartRepository.ItemsCount;
import kz.optibuy.procurement.persistence.CartSpecifications;
import kz.optibuy.procurement.service.CartInput.CartChanges;
import kz.optibuy.procurement.service.CartInput.Constraints;
import kz.optibuy.procurement.service.CartInput.ItemChanges;
import kz.optibuy.procurement.service.CartInput.NewCart;
import kz.optibuy.procurement.service.CartInput.NewItem;
import kz.optibuy.procurement.service.CartView.AttributeView;
import kz.optibuy.procurement.service.CartView.BranchView;
import kz.optibuy.procurement.service.CartView.ConstraintsView;
import kz.optibuy.procurement.service.CartView.Coverage;
import kz.optibuy.procurement.service.CartView.ItemView;
import kz.optibuy.procurement.service.CartView.Missing;
import kz.optibuy.procurement.service.CartView.Summary;
import kz.optibuy.procurement.service.CartView.UserView;
import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * The need (cart) of a café: drafts, items and limits (M-05; F-PRC-01..04, 06, 07; C-01, C-03, C-06, C-08).
 * <p>
 * Every method starts with the access check, and a need is found by its id <em>and</em> the organization: the id in
 * the path is not proof of access. A need is not a purchase: nothing here calculates, prices or sends anything.
 * <ul>
 *   <li>Every change returns the whole need with its new {@code version}; the client sends the version it saw
 *       ({@code version}, {@code cartVersion}) and a stale one is {@code 409 CONCURRENT_MODIFICATION}.</li>
 *   <li>A checked-out need is read-only: {@code 409 CART_CHECKED_OUT}.</li>
 *   <li>Any change of items, branch or limits of a {@code CALCULATED} need makes it {@code RECALCULATION_REQUIRED}.</li>
 *   <li>Substitutes and extra volume are off by default; a limit of extra volume exists only with that consent.</li>
 *   <li>{@code latestCalculation} and the {@code coverage} of the items come from the newest calculation (M-08);
 *       {@code openItemsCount} of the list is still 0.</li>
 * </ul>
 * <b>Branch scope (G-4).</b> Every role has {@code branchScope.all = true} in the MVP week, so a need without a branch
 * can be made and seen by every member, and any branch of the café may be chosen. A role limited to branches (not
 * reachable yet, {@code B1-09}) would have to choose one of its own branches on creation ({@code 400} on
 * {@code branchId} without one), get {@code 404} for a branch out of its scope in {@code POST} and {@code PATCH}, be
 * refused to clear the branch, and never see a need without a branch. That belongs here, in this service, when the
 * scope exists; the checks below are the ones that hold for {@code all = true}.
 */
@Service
public class Carts {

    public static final String ITEM_ALREADY_IN_CART = "ITEM_ALREADY_IN_CART";
    public static final String CART_CHECKED_OUT = "CART_CHECKED_OUT";
    public static final String BRANCH_ARCHIVED = "BRANCH_ARCHIVED";

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private static final Map<String, String> SORTABLE = Map.of("updatedAt", "updatedAt", "createdAt", "createdAt");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "updatedAt");
    private static final Pattern ATTRIBUTE_KEY = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final int MAX_TITLE = 200;
    private static final int MAX_NAME = 300;
    private static final int MAX_NOTE = 1000;
    private static final int MAX_TEXT = 200;
    private static final int MAX_LIST = 20;
    private static final int MAX_SUPPLIER_IDS = 100;
    private static final int MAX_SUPPLIERS_LIMIT = 50;

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final UserDirectory users;
    private final CatalogProductLookup products;
    private final CategoryDirectory categories;
    private final SupplierDirectory suppliers;
    private final CartRepository carts;
    private final CalculationReader calculations; // M-08
    private final Clock clock;

    Carts(OrganizationAccess access, CafeBranches cafes, UserDirectory users, CatalogProductLookup products,
            CategoryDirectory categories, SupplierDirectory suppliers, CartRepository carts, CalculationReader calculations,
            ObjectProvider<Clock> clock) {
        this.access = access;
        this.cafes = cafes;
        this.users = users;
        this.products = products;
        this.categories = categories;
        this.suppliers = suppliers;
        this.carts = carts;
        this.calculations = calculations;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    // ------------------------------------------------------------------------------------------------- the need

    /**
     * @throws ApiException 404 for an organization that is not the user's or not a café, and for a branch that is not
     *         the café's; 403 without the permission; 409 {@code BRANCH_ARCHIVED}
     */
    @Transactional
    public CartView create(UUID organizationId, UUID userId, NewCart draft, Locale language) {
        enter(organizationId, userId, PURCHASES_EDIT);
        if (draft.branchId() != null) {
            requireActiveBranch(organizationId, draft.branchId());
        }
        Cart cart = new Cart(organizationId, draft.branchId(), blankToNull(draft.title()), userId, clock.instant());
        return view(carts.saveAndFlush(cart), language);
    }

    /** Needs of the café, newest change first by default. {@code openItemsCount} is 0 until {@code M-08}. */
    @Transactional(readOnly = true)
    public Page<Summary> list(UUID organizationId, UUID userId, List<Status> statuses, UUID branchId, Pageable pageable) {
        enter(organizationId, userId, PURCHASES_READ);
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, DEFAULT_SORT);
        Page<Cart> found = carts.findAll(CartSpecifications.of(
                new CartSpecifications.Filter(organizationId, statuses == null ? List.of() : statuses, branchId)), page);

        List<UUID> ids = found.getContent().stream().map(Cart::getId).toList();
        Map<UUID, Long> counts = new HashMap<>();
        if (!ids.isEmpty()) {
            for (ItemsCount count : carts.countItems(ids)) {
                counts.put(count.getCartId(), count.getItemsCount());
            }
        }
        Map<UUID, BranchRef> branches = cafes.branches(organizationId,
                found.getContent().stream().map(Cart::getBranchId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet()));
        Map<UUID, String> names = users.displayNames(
                found.getContent().stream().map(Cart::getCreatedBy).collect(java.util.stream.Collectors.toSet()));
        return found.map(cart -> new Summary(cart.getId(), cart.getTitle(), branchView(branches.get(cart.getBranchId())),
                cart.getStatus(), cart.getUpdatedAt(), new UserView(cart.getCreatedBy(), names.getOrDefault(cart.getCreatedBy(), "")),
                counts.getOrDefault(cart.getId(), 0L), openItems(cart), cart.getVersion()));
    }

    /** M-09: the items the newest calculation left open; a stale calculation says nothing about the need as it is now. */
    private long openItems(Cart cart) {
        CalculationReader.Shown shown = calculations.of(cart);
        if (shown.latest() == null || shown.latest().stale()) {
            return 0L;
        }
        return shown.items().values().stream().filter(state -> state.coverage() == Coverage.OPEN).count();
    }

    @Transactional(readOnly = true)
    public CartView get(UUID organizationId, UUID userId, UUID cartId, Locale language) {
        enter(organizationId, userId, PURCHASES_READ);
        return view(ownCart(organizationId, cartId), language);
    }

    /** The title and the branch. {@code clientVersion} is the version the user saw. */
    @Transactional
    public CartView update(UUID organizationId, UUID userId, UUID cartId, CartChanges changes, long clientVersion,
            Locale language) {
        enter(organizationId, userId, PURCHASES_EDIT);
        Cart cart = ownCart(organizationId, cartId);
        requireEditable(cart, clientVersion);
        if (changes.title() != null) {
            cart.retitle(blankToNull(changes.title().orElse(null)));
        }
        boolean branchChanged = false;
        if (changes.branchId() != null) {
            UUID branchId = changes.branchId().orElse(null);
            branchChanged = !java.util.Objects.equals(branchId, cart.getBranchId());
            if (branchChanged && branchId != null) {
                requireActiveBranch(organizationId, branchId);
            }
            cart.moveToBranch(branchId);
        }
        // a new title does not change what is calculated; a new branch does
        return branchChanged ? saved(cart, language) : view(carts.saveAndFlush(touched(cart)), language);
    }

    /** The limits of the purchase, replaced as a whole. */
    @Transactional
    public CartView setConstraints(UUID organizationId, UUID userId, UUID cartId, Constraints limits, long clientVersion,
            Locale language) {
        enter(organizationId, userId, PURCHASES_EDIT);
        Cart cart = ownCart(organizationId, cartId);
        requireEditable(cart, clientVersion);
        List<UUID> selected = limits.selectedSupplierIds() == null ? List.of() : limits.selectedSupplierIds();
        List<UUID> excluded = limits.excludedSupplierIds() == null ? List.of() : limits.excludedSupplierIds();
        checkConstraints(limits, selected, excluded);
        cart.limit(limits.desiredDeliveryDate(), limits.supplierMode(), selected, excluded, limits.maxSuppliers());
        return saved(cart, language);
    }

    /** A need that is not checked out; its calculations go with it. */
    @Transactional
    public void delete(UUID organizationId, UUID userId, UUID cartId) {
        enter(organizationId, userId, PURCHASES_EDIT);
        Cart cart = ownCart(organizationId, cartId);
        if (cart.isCheckedOut()) {
            throw checkedOut(cart);
        }
        carts.deleteCalculations(cart.getId());
        carts.delete(cart);
        carts.flush();
    }

    // ------------------------------------------------------------------------------------------------- the items

    @Transactional
    public CartView addItem(UUID organizationId, UUID userId, UUID cartId, NewItem draft, long cartVersion, Locale language) {
        enter(organizationId, userId, PURCHASES_EDIT);
        Cart cart = ownCart(organizationId, cartId);
        requireEditable(cart, cartVersion);

        Quantity quantity = draft.quantity();
        requirePositive(quantity, "quantity");
        Instant now = clock.instant();
        int position = cart.getItems().stream().mapToInt(CartItem::getPosition).max().orElse(0) + 1;
        CartItem item;
        if (draft.kind() == Kind.CATALOG) {
            if (draft.productId() == null) {
                throw new FieldValidationException("productId", "VALIDATION.required");
            }
            ProductRef product = products.findVisible(organizationId, draft.productId()).orElseThrow(Carts::productNotFound);
            requireUnitOf(quantity, product);
            requireNotInCart(cart, product.id(), null);
            item = new CartItem(cart, position, Kind.CATALOG, product.id(), product.name().ru(), product.categoryId(), quantity, now);
        } else {
            if (draft.productId() != null) {
                throw new FieldValidationException("productId", "VALIDATION.invalid");
            }
            UUID categoryId = draft.categoryId();
            requireSelectableCategory(categoryId);
            item = new CartItem(cart, position, Kind.CUSTOM, null, customName(draft.name()), categoryId, quantity, now);
        }
        item.requireBrandsAndAttributes(brands(draft.requiredBrands()), attributes(draft.requiredAttributes()));
        item.allowAnalogs(draft.allowAnalogs());
        checkOverbuy(draft.allowOverbuy(), draft.maxOverbuy(), quantity);
        item.allowOverbuy(draft.allowOverbuy(), draft.maxOverbuy());
        item.annotate(note(draft.note()));
        cart.addItem(item);
        return saved(cart, language);
    }

    @Transactional
    public CartView updateItem(UUID organizationId, UUID userId, UUID cartId, UUID itemId, ItemChanges changes,
            long cartVersion, Locale language) {
        enter(organizationId, userId, PURCHASES_EDIT);
        Cart cart = ownCart(organizationId, cartId);
        CartItem item = ownItem(cart, itemId);
        requireEditable(cart, cartVersion);

        Quantity quantity = changes.quantity() == null ? item.quantity() : changes.quantity();
        if (changes.quantity() != null) {
            requirePositive(quantity, "quantity");
        }
        Kind target = changes.kind() != null ? changes.kind()
                : changes.productId() != null ? Kind.CATALOG : item.getKind();
        if (item.getKind() == Kind.CATALOG && target == Kind.CUSTOM) {
            throw new FieldValidationException("kind", "VALIDATION.kindCannotChange");
        }
        ProductRef linkedTo = null;
        if (target == Kind.CATALOG) {
            UUID productId = changes.productId() != null ? changes.productId() : item.getProductId();
            if (productId == null) {
                throw new FieldValidationException("productId", "VALIDATION.required");
            }
            if (item.getKind() == Kind.CATALOG) {
                if (!productId.equals(item.getProductId())) {
                    throw new FieldValidationException("productId", "VALIDATION.productCannotChange");
                }
                if (changes.quantity() != null) {
                    ProductRef product = products.findAll(Set.of(productId)).get(productId);
                    if (product != null) {
                        requireUnitOf(quantity, product);
                    }
                }
            } else {
                linkedTo = products.findVisible(organizationId, productId).orElseThrow(Carts::productNotFound);
                requireNotInCart(cart, productId, item);
                requireUnitOf(quantity, linkedTo);
            }
        } else if (changes.productId() != null) {
            throw new FieldValidationException("productId", "VALIDATION.invalid");
        }
        boolean catalogAfter = target == Kind.CATALOG;
        if (changes.name() != null) {
            if (catalogAfter) {
                throw new FieldValidationException("name", "VALIDATION.invalid");
            }
            item.rename(customName(changes.name()));
        }
        if (changes.categoryId() != null) {
            if (catalogAfter) {
                throw new FieldValidationException("categoryId", "VALIDATION.invalid");
            }
            UUID categoryId = changes.categoryId().orElse(null);
            requireSelectableCategory(categoryId);
            item.recategorize(categoryId);
        }
        if (linkedTo != null) {
            item.linkTo(linkedTo.id(), linkedTo.name().ru(), linkedTo.categoryId());
        }

        boolean allowOverbuy = changes.allowOverbuy() != null ? changes.allowOverbuy() : item.isAllowOverbuy();
        Quantity limit = changes.maxOverbuy() != null ? changes.maxOverbuy().orElse(null) : item.maxOverbuy();
        if (Boolean.FALSE.equals(changes.allowOverbuy()) && changes.maxOverbuy() == null) {
            limit = null; // taking the consent back takes the limit with it
        }
        checkOverbuy(allowOverbuy, limit, quantity);
        item.changeQuantity(quantity);
        item.allowOverbuy(allowOverbuy, limit);
        if (changes.allowAnalogs() != null) {
            item.allowAnalogs(changes.allowAnalogs());
        }
        if (changes.requiredBrands() != null || changes.requiredAttributes() != null) {
            item.requireBrandsAndAttributes(
                    changes.requiredBrands() == null ? item.getRequiredBrands() : brands(changes.requiredBrands()),
                    changes.requiredAttributes() == null ? item.getRequiredAttributes() : attributes(changes.requiredAttributes()));
        }
        if (changes.note() != null) {
            item.annotate(note(changes.note().orElse(null)));
        }
        item.touch(clock.instant());
        return saved(cart, language);
    }

    /** Returns the whole need, as every change of items does. */
    @Transactional
    public CartView removeItem(UUID organizationId, UUID userId, UUID cartId, UUID itemId, long cartVersion,
            Locale language) {
        enter(organizationId, userId, PURCHASES_EDIT);
        Cart cart = ownCart(organizationId, cartId);
        CartItem item = ownItem(cart, itemId);
        requireEditable(cart, cartVersion);
        cart.removeItem(item);
        return saved(cart, language);
    }

    // ----------------------------------------------------------------------------------------------- the checks

    /** Access to the organization and "this is a café". */
    private void enter(UUID organizationId, UUID userId, Permission permission) {
        access.require(organizationId, userId, permission);
        cafes.requireCafe(organizationId);
    }

    private Cart ownCart(UUID organizationId, UUID cartId) {
        return carts.findByIdAndOrganizationId(cartId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Need not found").withMessage("NOT_FOUND.cart"));
    }

    private static CartItem ownItem(Cart cart, UUID itemId) {
        return cart.getItems().stream().filter(item -> item.getId().equals(itemId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Need item not found").withMessage("NOT_FOUND.cartItem"));
    }

    /** A checked-out need is read-only; a stale version is a conflict. */
    private void requireEditable(Cart cart, long clientVersion) {
        if (cart.isCheckedOut()) {
            throw checkedOut(cart);
        }
        VersionCheck.require(clientVersion, cart.getVersion());
    }

    private ApiException checkedOut(Cart cart) {
        ApiException conflict = ApiException.conflict(CART_CHECKED_OUT, "The need is checked out and read-only");
        return carts.findPurchaseId(cart.getId()).map(purchase -> conflict.withProperty("purchaseId", purchase))
                .orElse(conflict);
    }

    /** A branch of this café that is not archived: an archived one cannot be chosen for a need. */
    private void requireActiveBranch(UUID organizationId, UUID branchId) {
        BranchRef branch = cafes.requireBranch(organizationId, branchId);
        if (branch.archived()) {
            throw ApiException.conflict(BRANCH_ARCHIVED, "The branch is archived");
        }
    }

    private void requireNotInCart(Cart cart, UUID productId, CartItem except) {
        cart.getItems().stream().filter(other -> other != except && productId.equals(other.getProductId())).findFirst()
                .ifPresent(existing -> {
                    throw ApiException.conflict(ITEM_ALREADY_IN_CART, "The product is already in the need")
                            .withProperty("itemId", existing.getId());
                });
    }

    private static ApiException productNotFound() {
        return ApiException.notFound("Product not found").withMessage("NOT_FOUND.product");
    }

    private static void requirePositive(Quantity quantity, String field) {
        if (!quantity.isPositive()) {
            throw new FieldValidationException(field + ".value", "VALIDATION.quantityNotPositive");
        }
    }

    /** The unit must measure the same thing as the product: litres and millilitres, kilograms and grams, the same count unit. */
    private static void requireUnitOf(Quantity quantity, ProductRef product) {
        if (!quantity.unit().isConvertibleTo(product.baseUnit())) {
            throw new FieldValidationException("quantity.unit", "VALIDATION.unitNotAllowed");
        }
    }

    /** A limit of extra volume needs the consent, a positive value and a unit that measures the same thing as the need. */
    private static void checkOverbuy(boolean allowOverbuy, Quantity limit, Quantity quantity) {
        if (limit == null) {
            return;
        }
        if (!allowOverbuy) {
            throw new FieldValidationException("maxOverbuy", "VALIDATION.overbuyNotAllowed");
        }
        requirePositive(limit, "maxOverbuy");
        if (!limit.unit().isConvertibleTo(quantity.unit())) {
            throw new FieldValidationException("maxOverbuy.unit", "VALIDATION.unitNotAllowed");
        }
    }

    private void requireSelectableCategory(UUID categoryId) {
        if (categoryId != null && categories.selectableIds(Set.of(categoryId)).isEmpty()) {
            throw new FieldValidationException("categoryId", "VALIDATION.categoryNotAvailable");
        }
    }

    private static String customName(String name) {
        String text = blankToNull(name);
        if (text == null) {
            throw new FieldValidationException("name", "VALIDATION.required");
        }
        if (text.length() > MAX_NAME) {
            throw new FieldValidationException("name", "VALIDATION.tooLong");
        }
        return text;
    }

    private static String note(String note) {
        String text = blankToNull(note);
        if (text != null && text.length() > MAX_NOTE) {
            throw new FieldValidationException("note", "VALIDATION.tooLong");
        }
        return text;
    }

    private static List<String> brands(List<String> brands) {
        if (brands == null) {
            return List.of();
        }
        if (brands.size() > MAX_LIST) {
            throw new FieldValidationException("requiredBrands", "VALIDATION.tooMany");
        }
        List<String> clean = new ArrayList<>();
        for (int i = 0; i < brands.size(); i++) {
            String brand = blankToNull(brands.get(i));
            if (brand == null || brand.length() > MAX_TEXT) {
                throw new FieldValidationException("requiredBrands[" + i + "]", "VALIDATION.invalid");
            }
            clean.add(brand);
        }
        return clean;
    }

    private static List<RequiredAttribute> attributes(List<RequiredAttribute> attributes) {
        if (attributes == null) {
            return List.of();
        }
        if (attributes.size() > MAX_LIST) {
            throw new FieldValidationException("requiredAttributes", "VALIDATION.tooMany");
        }
        List<RequiredAttribute> clean = new ArrayList<>();
        for (int i = 0; i < attributes.size(); i++) {
            RequiredAttribute attribute = attributes.get(i);
            String value = attribute == null ? null : blankToNull(attribute.value());
            if (attribute == null || attribute.key() == null || !ATTRIBUTE_KEY.matcher(attribute.key()).matches()) {
                throw new FieldValidationException("requiredAttributes[" + i + "].key", "VALIDATION.invalid");
            }
            if (value == null || value.length() > MAX_TEXT) {
                throw new FieldValidationException("requiredAttributes[" + i + "].value", "VALIDATION.invalid");
            }
            clean.add(new RequiredAttribute(attribute.key(), value));
        }
        return clean;
    }

    /**
     * The date is not in the past in Almaty, where the pilot works; the suppliers are published ones (a café sees no
     * others); the list of chosen suppliers goes with the mode that uses it.
     */
    private void checkConstraints(Constraints limits, List<UUID> selected, List<UUID> excluded) {
        LocalDate today = LocalDate.now(clock.withZone(ALMATY));
        if (limits.desiredDeliveryDate() != null && limits.desiredDeliveryDate().isBefore(today)) {
            throw new FieldValidationException("desiredDeliveryDate", "VALIDATION.dateInPast");
        }
        Integer maxSuppliers = limits.maxSuppliers();
        if (maxSuppliers != null && (maxSuppliers < 1 || maxSuppliers > MAX_SUPPLIERS_LIMIT)) {
            throw new FieldValidationException("maxSuppliers", "VALIDATION.maxSuppliersRange");
        }
        if (limits.supplierMode() == SupplierMode.SELECTED_ONLY && selected.isEmpty()) {
            throw new FieldValidationException("selectedSupplierIds", "VALIDATION.required");
        }
        if (limits.supplierMode() != SupplierMode.SELECTED_ONLY && !selected.isEmpty()) {
            throw new FieldValidationException("selectedSupplierIds", "VALIDATION.supplierModeMismatch");
        }
        Set<UUID> published = selected.isEmpty() && excluded.isEmpty() ? Set.of() : suppliers.publishedIds();
        checkSuppliers("selectedSupplierIds", selected, published);
        checkSuppliers("excludedSupplierIds", excluded, published);
        if (excluded.stream().anyMatch(new HashSet<>(selected)::contains)) {
            throw new FieldValidationException("excludedSupplierIds", "VALIDATION.supplierSelectedAndExcluded");
        }
    }

    private static void checkSuppliers(String field, List<UUID> ids, Set<UUID> published) {
        if (ids.size() > MAX_SUPPLIER_IDS) {
            throw new FieldValidationException(field, "VALIDATION.tooMany");
        }
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            if (id == null || !published.contains(id)) {
                throw new FieldValidationException(field + "[" + i + "]", "VALIDATION.supplierNotAvailable");
            }
            if (!seen.add(id)) {
                throw new FieldValidationException(field + "[" + i + "]", "VALIDATION.duplicate");
            }
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    // ----------------------------------------------------------------------------------------------- the answer

    /** A change that a calculation depends on: the need is saved, its version grows, a calculation made before is stale. */
    private CartView saved(Cart cart, Locale language) {
        cart.markChanged(clock.instant());
        return view(carts.saveAndFlush(cart), language);
    }

    private Cart touched(Cart cart) {
        cart.touch(clock.instant());
        return cart;
    }

    private CartView view(Cart cart, Locale language) {
        BranchRef branch = cart.getBranchId() == null ? null
                : cafes.branches(cart.getOrganizationId(), Set.of(cart.getBranchId())).get(cart.getBranchId());
        Set<UUID> productIds = new HashSet<>();
        cart.getItems().forEach(item -> {
            if (item.getProductId() != null) {
                productIds.add(item.getProductId());
            }
        });
        Map<UUID, ProductRef> productById = productIds.isEmpty() ? Map.of() : products.findAll(productIds);
        CalculationReader.Shown calculated = calculations.of(cart); // M-08
        List<ItemView> items = cart.getItems().stream().map(item -> itemView(item, productById, language, calculated)).toList();
        String author = users.displayNames(Set.of(cart.getCreatedBy())).getOrDefault(cart.getCreatedBy(), "");
        UUID purchaseId = cart.isCheckedOut() ? carts.findPurchaseId(cart.getId()).orElse(null) : null;
        return new CartView(cart.getId(), cart.getTitle(), branchView(branch), cart.getStatus(), items,
                new ConstraintsView(cart.getDesiredDeliveryDate(), cart.getSupplierMode(), cart.getSelectedSupplierIds(),
                        cart.getExcludedSupplierIds(), cart.getMaxSuppliers()),
                missing(cart, branch), calculated.latest(), cart.getRepeatedFromPurchaseId(), purchaseId,
                new UserView(cart.getCreatedBy(), author), cart.getCreatedAt(), cart.getUpdatedAt(), cart.getVersion());
    }

    private static ItemView itemView(CartItem item, Map<UUID, ProductRef> productById, Locale language,
            CalculationReader.Shown calculated) {
        ProductRef product = item.getProductId() == null ? null : productById.get(item.getProductId());
        String name = product == null ? item.getName() : product.name().in(language);
        List<AttributeView> attributes = item.getRequiredAttributes().stream()
                .map(attribute -> new AttributeView(attribute.key(), attribute.value())).toList();
        CalculationReader.ItemState state = calculated.items().get(item.getId());
        Coverage coverage = state == null || state.version() != item.getVersion() ? Coverage.NOT_CALCULATED : state.coverage();
        return new ItemView(item.getId(), item.getKind(), item.getProductId(), name, item.getCategoryId(), item.quantity(),
                List.copyOf(item.getRequiredBrands()), attributes, item.isAllowAnalogs(), item.isAllowOverbuy(),
                item.maxOverbuy(), item.getNote(), coverage, item.getVersion());
    }

    private static BranchView branchView(BranchRef branch) {
        return branch == null ? null : new BranchView(branch.id(), branch.name(), branch.deliveryZoneId());
    }

    /** What is missing before a calculation: a branch (none, or archived), its zone, the date, the items. */
    static List<Missing> missing(Cart cart, BranchRef branch) {
        List<Missing> missing = new ArrayList<>();
        if (branch == null || branch.archived()) {
            missing.add(Missing.BRANCH);
        }
        if (branch != null && branch.deliveryZoneId() == null) {
            missing.add(Missing.DELIVERY_ZONE);
        }
        if (cart.getDesiredDeliveryDate() == null) {
            missing.add(Missing.DELIVERY_DATE);
        }
        if (cart.getItems().isEmpty()) {
            missing.add(Missing.ITEMS);
        }
        return missing;
    }
}
